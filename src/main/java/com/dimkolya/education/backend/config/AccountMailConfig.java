package com.dimkolya.education.backend.config;

import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.net.URI;

@Configuration
public class AccountMailConfig {
    public record Settings(boolean enabled, String origin, String from) {}

    @Bean
    Settings accountMailSettings(@Value("${account.mail.enabled}") boolean enabled,
                                 @Value("${account.mail.public-base-url}") String baseUrl,
                                 @Value("${account.mail.from}") String from,
                                 @Value("${spring.mail.host:}") String host) {
        if (!enabled) {
            return new Settings(false, "", "");
        }
        URI origin = URI.create(baseUrl);
        if (!"https".equalsIgnoreCase(origin.getScheme()) || origin.getHost() == null
                || origin.getRawUserInfo() != null || origin.getRawQuery() != null || origin.getRawFragment() != null
                || !(origin.getRawPath().isEmpty() || origin.getRawPath().equals("/"))) {
            throw new IllegalArgumentException("ACCOUNT_PUBLIC_BASE_URL must be an HTTPS origin");
        }
        if (host.isBlank()) {
            throw new IllegalArgumentException("Account mail requires SPRING_MAIL_HOST");
        }
        try {
            var address = new InternetAddress(from, true);
            address.validate();
            if (address.isGroup() || from.contains("\n") || from.contains("\r")) {
                throw new AddressException();
            }
        } catch (AddressException exception) {
            throw new IllegalArgumentException("ACCOUNT_MAIL_FROM must be a single sender address");
        }
        return new Settings(true, "https://" + origin.getRawAuthority(), from);
    }

    @Bean
    ThreadPoolTaskExecutor accountMailExecutor() {
        var executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(64);
        executor.setThreadNamePrefix("account-mail-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(10);
        return executor;
    }
}
