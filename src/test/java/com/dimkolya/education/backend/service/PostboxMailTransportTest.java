package com.dimkolya.education.backend.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.SimpleMailMessage;
import software.amazon.awssdk.http.AbortableInputStream;
import software.amazon.awssdk.http.ExecutableHttpRequest;
import software.amazon.awssdk.http.HttpExecuteRequest;
import software.amazon.awssdk.http.HttpExecuteResponse;
import software.amazon.awssdk.http.SdkHttpClient;
import software.amazon.awssdk.http.SdkHttpMethod;
import software.amazon.awssdk.http.SdkHttpResponse;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PostboxMailTransportTest {
    @Test
    void signsUtf8MailForYandexPostbox() throws Exception {
        SdkHttpClient http = mock(SdkHttpClient.class);
        ExecutableHttpRequest exchange = mock(ExecutableHttpRequest.class);
        when(http.clientName()).thenReturn("TestSync");
        when(http.prepareRequest(any())).thenReturn(exchange);
        var responseBody = new ByteArrayInputStream("{\"MessageId\":\"test-message\"}".getBytes(StandardCharsets.UTF_8));
        when(exchange.call()).thenReturn(HttpExecuteResponse.builder()
                .response(SdkHttpResponse.builder().statusCode(200).putHeader("Content-Type", "application/json").build())
                .responseBody(AbortableInputStream.create(responseBody))
                .build());

        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom("sender@example.invalid");
        message.setTo("reader@example.invalid");
        message.setSubject("Подтверждение почты");
        message.setText("Откройте ссылку из письма.\nСпасибо за регистрацию!");

        try (var client = PostboxMailTransport.clientBuilder("test-key-id", "test-secret").httpClient(http).build()) {
            new PostboxMailTransport(client).send(message);
        }

        var captured = ArgumentCaptor.forClass(HttpExecuteRequest.class);
        verify(http).prepareRequest(captured.capture());
        var request = captured.getValue();
        assertThat(request.httpRequest().method()).isEqualTo(SdkHttpMethod.POST);
        assertThat(request.httpRequest().getUri())
                .isEqualTo(URI.create("https://postbox.cloud.yandex.net/v2/email/outbound-emails"));
        assertThat(request.httpRequest().firstMatchingHeader("Authorization").orElseThrow())
                .matches("AWS4-HMAC-SHA256 Credential=test-key-id/[0-9]{8}/ru-central1/ses/aws4_request, " +
                        "SignedHeaders=[^,]+, Signature=[a-f0-9]{64}");

        try (InputStream content = request.contentStreamProvider().orElseThrow().newStream()) {
            JsonNode json = new ObjectMapper().readTree(content);
            assertThat(json.path("FromEmailAddress").asText()).isEqualTo(message.getFrom());
            assertThat(json.at("/Destination/ToAddresses/0").asText()).isEqualTo("reader@example.invalid");
            JsonNode subject = json.at("/Content/Simple/Subject");
            JsonNode text = json.at("/Content/Simple/Body/Text");
            assertThat(subject.path("Charset").asText()).isEqualToIgnoringCase("UTF-8");
            assertThat(subject.path("Data").asText()).isEqualTo(message.getSubject());
            assertThat(text.path("Charset").asText()).isEqualToIgnoringCase("UTF-8");
            assertThat(text.path("Data").asText()).isEqualTo(message.getText());
        }
    }
}
