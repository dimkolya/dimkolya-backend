package com.dimkolya.education.backend.service;

import com.dimkolya.education.backend.config.AccountMailConfig.Settings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;

@Service
public class AccountMailService {
    private static final Logger log = LoggerFactory.getLogger(AccountMailService.class);
    private static final SecureRandom random = new SecureRandom();

    private enum Purpose {
        VERIFY_EMAIL(1440, "verify-email", "Подтвердите почту в Dimkolya",
                "Откройте ссылку и подтвердите почту. Ссылка действует 24 часа."),
        RESET_PASSWORD(30, "reset-password", "Смена пароля в Dimkolya",
                "Откройте ссылку, чтобы задать новый пароль. Ссылка действует 30 минут.");

        final int minutes;
        final String fragment;
        final String subject;
        final String instructions;

        Purpose(int minutes, String fragment, String subject, String instructions) {
            this.minutes = minutes;
            this.fragment = fragment;
            this.subject = subject;
            this.instructions = instructions;
        }
    }

    public static class InvalidLinkException extends RuntimeException {}

    private record Recipient(long userId, String email) {}

    private final JdbcClient jdbc;
    private final PasswordEncoder passwords;
    private final Settings settings;
    private final ObjectProvider<JavaMailSender> sender;
    private final TaskExecutor executor;

    public AccountMailService(JdbcClient jdbc, PasswordEncoder passwords, Settings settings,
                              ObjectProvider<JavaMailSender> sender, @Qualifier("accountMailExecutor") TaskExecutor executor) {
        this.jdbc = jdbc;
        this.passwords = passwords;
        this.settings = settings;
        this.sender = sender;
        this.executor = executor;
    }

    public boolean enabled() {
        return settings.enabled();
    }

    private void requireEnabled() {
        if (!enabled()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Account mail is disabled");
        }
    }

    public void onRegistration(String username) {
        if (enabled()) {
            try {
                requestVerification(username);
            } catch (DataAccessException exception) {
                // The account is already committed and the owner can request another message.
                log.warn("Could not schedule the initial verification email");
            }
        }
    }

    public void requestVerification(String username) {
        issue(Purpose.VERIFY_EMAIL, username);
    }

    public void requestPasswordReset(String email) {
        issue(Purpose.RESET_PASSWORD, email);
    }

    private void issue(Purpose purpose, String identity) {
        requireEnabled();
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        // The atomic upsert reserves one delivery per user and purpose per minute, including on concurrent nodes.
        var recipient = jdbc.sql("""
                INSERT INTO account_mail_tokens (user_id, purpose, email, token_hash, issued_at, expires_at)
                SELECT id, :purpose, email, :digest, now(), now() + :minutes * interval '1 minute'
                  FROM users
                 WHERE NOT blocked AND (
                        (:purpose = 'VERIFY_EMAIL' AND NOT email_verified AND username = :identity)
                     OR (:purpose = 'RESET_PASSWORD' AND email_verified AND email = :identity))
                ON CONFLICT (user_id, purpose) DO UPDATE SET
                    email = EXCLUDED.email, token_hash = EXCLUDED.token_hash,
                    issued_at = EXCLUDED.issued_at, expires_at = EXCLUDED.expires_at
                WHERE account_mail_tokens.issued_at <= now() - interval '1 minute'
                RETURNING email
                """).param("purpose", purpose.name()).param("digest", digest(token))
                .param("minutes", purpose.minutes).param("identity", identity).query(String.class).optional();
        recipient.ifPresent(email -> {
            try {
                executor.execute(() -> deliver(purpose, email, token));
            } catch (TaskRejectedException exception) {
                log.warn("Account mail queue is full; delivery can be requested again after the cooldown");
            }
        });
    }

    private void deliver(Purpose purpose, String email, String token) {
        var message = new SimpleMailMessage();
        message.setFrom(settings.from());
        message.setTo(email);
        message.setSubject(purpose.subject);
        String link = settings.origin() + "/#" + purpose.fragment + "=" + token;
        message.setText(purpose.instructions + "\n\n" + link + "\n\nЕсли вы не запрашивали это письмо, его можно удалить.");
        try {
            sender.getObject().send(message);
        } catch (MailException exception) {
            // SMTP errors can contain the message body or sensitive server details.
            log.warn("Account email delivery failed; delivery can be requested again after the cooldown");
        }
    }

    private static byte[] digest(String token) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private Recipient consume(Purpose purpose, String token) {
        requireEnabled();
        return jdbc.sql("""
                DELETE FROM account_mail_tokens
                 WHERE purpose = :purpose AND token_hash = :digest AND expires_at > clock_timestamp()
                RETURNING user_id, email
                """).param("purpose", purpose.name()).param("digest", digest(token))
                .query((row, index) -> new Recipient(row.getLong("user_id"), row.getString("email")))
                .optional().orElseThrow(InvalidLinkException::new);
    }

    @Transactional
    public void verify(String token) {
        var recipient = consume(Purpose.VERIFY_EMAIL, token);
        int updated = jdbc.sql("""
                UPDATE users SET email_verified = true
                 WHERE id = :id AND email = :email AND NOT blocked AND NOT email_verified
                """).param("id", recipient.userId()).param("email", recipient.email()).update();
        if (updated != 1) {
            throw new InvalidLinkException();
        }
    }

    @Transactional
    public void reset(String token, String password) {
        var recipient = consume(Purpose.RESET_PASSWORD, token);
        int updated = jdbc.sql("""
                UPDATE users SET password_hash = :hash, session_version = session_version + 1
                 WHERE id = :id AND email = :email AND email_verified AND NOT blocked
                """).param("id", recipient.userId()).param("email", recipient.email())
                .param("hash", passwords.encode(password)).update();
        if (updated != 1) {
            throw new InvalidLinkException();
        }
    }
}
