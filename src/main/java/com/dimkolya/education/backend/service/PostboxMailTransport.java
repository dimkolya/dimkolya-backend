package com.dimkolya.education.backend.service;

import org.springframework.mail.MailSendException;
import org.springframework.mail.MailSender;
import org.springframework.mail.SimpleMailMessage;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.retries.StandardRetryStrategy;
import software.amazon.awssdk.services.sesv2.SesV2Client;
import software.amazon.awssdk.services.sesv2.SesV2ClientBuilder;

import java.net.URI;
import java.time.Duration;

public class PostboxMailTransport implements MailSender, AutoCloseable {
    private final SesV2Client client;

    public PostboxMailTransport(String keyId, String secretKey) {
        this(clientBuilder(keyId, secretKey).build());
    }

    PostboxMailTransport(SesV2Client client) {
        this.client = client;
    }

    static SesV2ClientBuilder clientBuilder(String keyId, String secretKey) {
        if (keyId.isBlank() || secretKey.isBlank()) {
            throw new IllegalArgumentException("Postbox HTTPS requires ACCOUNT_POSTBOX_KEY_ID and ACCOUNT_POSTBOX_SECRET_KEY");
        }
        return SesV2Client.builder()
                .endpointOverride(URI.create("https://postbox.cloud.yandex.net"))
                .region(Region.of("ru-central1"))
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(keyId, secretKey)))
                .overrideConfiguration(config -> config.apiCallAttemptTimeout(Duration.ofSeconds(5))
                        .apiCallTimeout(Duration.ofSeconds(8))
                        // SendEmail has no idempotency key. A lost response does not imply a failed delivery.
                        .retryStrategy(StandardRetryStrategy.builder().maxAttempts(1).build()));
    }

    @Override
    public void send(SimpleMailMessage message) {
        try {
            client.sendEmail(request -> request.fromEmailAddress(message.getFrom())
                    .destination(destination -> destination.toAddresses(message.getTo()))
                    .content(content -> content.simple(simple -> simple
                            .subject(subject -> subject.charset("UTF-8").data(message.getSubject()))
                            .body(body -> body.text(text -> text.charset("UTF-8").data(message.getText()))))));
        } catch (SdkException exception) {
            throw new MailSendException("Postbox delivery failed");
        }
    }

    @Override
    public void send(SimpleMailMessage... messages) {
        for (SimpleMailMessage message : messages) {
            send(message);
        }
    }

    @Override
    public void close() {
        client.close();
    }
}
