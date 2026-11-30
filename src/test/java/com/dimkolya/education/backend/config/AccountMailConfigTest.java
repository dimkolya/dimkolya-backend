package com.dimkolya.education.backend.config;

import com.dimkolya.education.backend.service.PostboxMailTransport;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.mail.MailSenderAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mail.MailSender;
import org.springframework.mail.javamail.JavaMailSender;

import static org.assertj.core.api.Assertions.assertThat;

class AccountMailConfigTest {
    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(MailSenderAutoConfiguration.class))
            .withUserConfiguration(AccountMailConfig.class)
            .withPropertyValues("account.mail.public-base-url=https://account.example",
                    "account.mail.from=sender@example.test");

    @Test
    void disabledMailDoesNotRequireProviderCredentials() {
        context.withPropertyValues("account.mail.enabled=false", "account.mail.transport=postbox-https")
                .run(app -> {
                    assertThat(app).hasNotFailed().doesNotHaveBean(PostboxMailTransport.class);
                    assertThat(app.getBean(AccountMailConfig.Settings.class).enabled()).isFalse();
                });
    }

    @Test
    void enabledPostboxRequiresBothStaticKeyParts() {
        context.withPropertyValues("account.mail.enabled=true", "account.mail.transport=postbox-https",
                "account.postbox.secret-key=unused-test-secret").run(app -> {
                    assertThat(app).hasFailed();
                    assertThat(app.getStartupFailure()).rootCause()
                            .hasMessage("Postbox HTTPS requires ACCOUNT_POSTBOX_KEY_ID and ACCOUNT_POSTBOX_SECRET_KEY");
                });
    }

    @Test
    void selectsPostboxEvenWithLegacySmtpSettingsPresent() {
        context.withPropertyValues("account.mail.enabled=true", "account.mail.transport=postbox-https",
                "account.postbox.key-id=test-key", "account.postbox.secret-key=test-secret",
                "spring.mail.host=localhost").run(app -> {
                    assertThat(app).hasNotFailed().hasSingleBean(MailSender.class).hasSingleBean(PostboxMailTransport.class);
                    assertThat(app.getBean(AccountMailConfig.Settings.class).enabled()).isTrue();
                });
    }

    @Test
    void smtpRemainsTheDefault() {
        context.withPropertyValues("account.mail.enabled=true", "spring.mail.host=localhost")
                .run(app -> assertThat(app).hasNotFailed().hasSingleBean(JavaMailSender.class)
                        .doesNotHaveBean(PostboxMailTransport.class));
    }
}
