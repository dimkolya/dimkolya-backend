package com.dimkolya.education.backend.service;

import com.dimkolya.education.backend.controller.UserController;
import com.dimkolya.education.backend.dto.jwt.JwtRequestDto;
import com.dimkolya.education.backend.dto.user.UserRegistrationRequestDto;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPairGenerator;
import java.sql.DriverManager;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

@SpringBootTest(properties = {
        "account.mail.enabled=true", "account.mail.public-base-url=https://account.example",
        "account.mail.from=sender@example.test", "spring.mail.host=localhost"
})
@EnabledIfEnvironmentVariable(named = "ACCOUNT_TEST_DB_URL", matches = ".+")
class AccountMailFlowTest {
    private static final String SCHEMA = "mail_test_" + UUID.randomUUID().toString().replace("-", "");
    private static final String DB = System.getenv("ACCOUNT_TEST_DB_URL");

    @Autowired UserController users;
    @Autowired AccountMailService mail;
    @Autowired JwtService login;
    @Autowired JwtEncoder encoder;
    @Autowired JwtDecoder decoder;
    @Autowired JdbcClient jdbc;
    @MockitoBean JavaMailSender sender;

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry properties) throws Exception {
        properties.add("spring.datasource.url", () -> DB + (DB.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA);
        // Credentials for this temporary database are supplied in the test JDBC URL.
        properties.add("spring.datasource.username", () -> "");
        properties.add("spring.datasource.password", () -> "");
        properties.add("spring.flyway.default-schema", () -> SCHEMA);
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        var keys = generator.generateKeyPair();
        String privateKey = pem("PRIVATE KEY", keys.getPrivate().getEncoded());
        String publicKey = pem("PUBLIC KEY", keys.getPublic().getEncoded());
        properties.add("jwt.private-key", () -> privateKey);
        properties.add("jwt.public-key", () -> publicKey);
    }

    private static String pem(String type, byte[] bytes) throws Exception {
        Path file = Files.createTempFile("mail-test-", ".pem");
        file.toFile().deleteOnExit();
        Files.writeString(file, "-----BEGIN " + type + "-----\n" + Base64.getMimeEncoder().encodeToString(bytes)
                + "\n-----END " + type + "-----\n");
        return file.toUri().toString();
    }

    @AfterAll
    static void cleanSchema() throws Exception {
        try (var connection = DriverManager.getConnection(DB); var statement = connection.createStatement()) {
            statement.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
        }
    }

    @Test
    void verifiesMailAndResetsPasswordOnceWhileRevokingOldAndLegacySessions() throws Exception {
        var messages = new LinkedBlockingQueue<SimpleMailMessage>();
        doAnswer(call -> messages.add(call.getArgument(0, SimpleMailMessage.class)))
                .when(sender).send(any(SimpleMailMessage.class));

        String email = "owner@example.test";
        users.register(new UserRegistrationRequestDto("owner", email, "Password123"));
        String verification = token(messages, "verify-email", email);
        String originalSession = login.authenticate(new JwtRequestDto("owner", "Password123")).token();
        String legacySession = encoder.encode(JwtEncoderParameters.from(JwtClaimsSet.builder()
                .subject("owner").expiresAt(Instant.now().plusSeconds(600)).build())).getTokenValue();
        assertThat(decoder.decode(legacySession).getSubject()).isEqualTo("owner");

        mail.requestPasswordReset(email);
        mail.requestPasswordReset("missing@example.test");
        assertThat(jdbc.sql("SELECT count(*) FROM account_mail_tokens WHERE purpose='RESET_PASSWORD'")
                .query(Integer.class).single()).isZero();
        mail.requestVerification("owner");
        assertThatThrownBy(() -> mail.reset(verification, "Changed123")).isInstanceOf(AccountMailService.InvalidLinkException.class);
        mail.verify(verification);
        assertThatThrownBy(() -> mail.verify(verification)).isInstanceOf(AccountMailService.InvalidLinkException.class);

        mail.requestPasswordReset(email);
        String expired = token(messages, "reset-password", email);
        jdbc.sql("UPDATE account_mail_tokens SET issued_at=now()-interval '1 hour', expires_at=now()-interval '1 minute'")
                .update();
        assertThatThrownBy(() -> mail.reset(expired, "Changed123")).isInstanceOf(AccountMailService.InvalidLinkException.class);
        mail.requestPasswordReset(email);
        String reset = token(messages, "reset-password", email);
        mail.requestPasswordReset(email);
        assertThatThrownBy(() -> mail.verify(reset)).isInstanceOf(AccountMailService.InvalidLinkException.class);
        mail.reset(reset, "Changed123");
        assertThatThrownBy(() -> mail.reset(reset, "Changed456")).isInstanceOf(AccountMailService.InvalidLinkException.class);
        assertThatThrownBy(() -> decoder.decode(originalSession)).isInstanceOf(JwtValidationException.class);
        assertThatThrownBy(() -> decoder.decode(legacySession)).isInstanceOf(JwtValidationException.class);
        String newSession = login.authenticate(new JwtRequestDto("owner", "Changed123")).token();
        assertThat(decoder.decode(newSession).getSubject()).isEqualTo("owner");
    }

    private String token(LinkedBlockingQueue<SimpleMailMessage> messages, String fragment, String email) throws Exception {
        var message = messages.poll(5, TimeUnit.SECONDS);
        assertThat(message).isNotNull();
        assertThat(message.getTo()).containsExactly(email);
        String prefix = "https://account.example/#" + fragment + "=";
        return message.getText().lines().filter(line -> line.startsWith(prefix)).findFirst().orElseThrow()
                .substring(prefix.length());
    }
}
