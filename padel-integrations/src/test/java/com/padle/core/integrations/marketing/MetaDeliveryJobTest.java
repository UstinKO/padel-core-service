package com.padle.core.integrations.marketing;

import com.padle.core.application.registration.MarketingEvents;
import com.padle.core.application.registration.MarketingEvents.Delivery;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class MetaDeliveryJobTest {
    private static final String PIXEL_ID = "1234567890";
    private static final String BATCH_PATH = "/v26.0/" + PIXEL_ID + "/events";

    @Test
    void retriesTemporaryFailureAfterRestartWithTheSamePayload() throws IOException {
        var requests = new CopyOnWriteArrayList<Received>();
        HttpServer stub = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        stub.createContext(BATCH_PATH, exchange -> {
            try (exchange) {
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                requests.add(new Received(exchange.getRequestMethod(), exchange.getRequestURI(),
                        exchange.getRequestHeaders().getFirst("Authorization"), body));
                boolean retry = requests.size() > 1;
                byte[] response = (retry ? """
                        {"events_received":1,"messages":["один результат диагностики"]}
                        """ : "temporarily unavailable").getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(retry ? 200 : 503, response.length);
                exchange.getResponseBody().write(response);
            }
        });
        stub.start();
        try {
            var json = JsonMapper.builder().build();
            var properties = new MetaProperties(true, PIXEL_ID, "fixture-secret", "v26.0", true, "TEST123");
            URI base = URI.create("http://127.0.0.1:" + stub.getAddress().getPort() + "/");
            MarketingEvents events = mock(MarketingEvents.class);
            UUID eventId = UUID.fromString("6b99782b-3ca2-4c94-99fb-41019ba89933");
            UUID visitorId = UUID.fromString("12345678-9abc-4def-8123-456789abcdef");
            Instant time = Instant.parse("2026-10-30T12:00:00Z");
            Delivery first = purchase(eventId, visitorId, time, 1);
            Delivery retry = purchase(eventId, visitorId, time, 2);
            when(events.claim(true)).thenReturn(Optional.of(first), Optional.empty(),
                    Optional.of(retry), Optional.empty());

            new MetaDeliveryJob(properties, events, new MetaCapiClient(json, properties, HttpClient.newHttpClient(), base)).deliver();
            new MetaDeliveryJob(properties, events, new MetaCapiClient(json, properties, HttpClient.newHttpClient(), base)).deliver();

            var calls = inOrder(events);
            calls.verify(events).claim(true);
            calls.verify(events).finish(first, false, 503);
            calls.verify(events, times(2)).claim(true);
            calls.verify(events).finish(retry, true, 200);
            calls.verify(events).claim(true);
            calls.verifyNoMoreInteractions();
            assertThat(requests).hasSize(2).allSatisfy(request -> {
                assertThat(request.method()).isEqualTo("POST");
                assertThat(request.uri()).isEqualTo(URI.create(BATCH_PATH));
                assertThat(request.authorization()).isEqualTo("Bearer fixture-secret");
                assertThat(request.body()).doesNotContain("fixture-secret", visitorId.toString());
            });

            var payloads = requests.stream().map(Received::body).map(json::readTree).toList();
            assertThat(payloads.get(0)).isEqualTo(payloads.get(1));
            var event = payloads.get(0).path("data").get(0);
            assertThat(event.path("event_id").asText()).isEqualTo(eventId.toString());
            assertThat(event.path("event_time").asLong()).isEqualTo(time.getEpochSecond());
            assertThat(event.path("action_source").asText()).isEqualTo("physical_store");
            assertThat(event.path("custom_data").path("value").decimalValue()).isEqualByComparingTo("400.00");
            assertThat(payloads.get(0).path("test_event_code").asText()).isEqualTo("TEST123");
        } finally {
            stub.stop(0);
        }
    }

    @Test
    void missingDeliveryConfigurationDoesNotClaimOrSend() {
        var properties = new MetaProperties(true, PIXEL_ID, "", "v26.0", true, "");
        MarketingEvents events = mock(MarketingEvents.class);
        MetaCapiClient transport = mock(MetaCapiClient.class);

        new MetaDeliveryJob(properties, events, transport).deliver();

        verifyNoInteractions(events, transport);
    }

    private Delivery purchase(UUID eventId, UUID visitorId, Instant time, int attempt) {
        return new Delivery(eventId, 123, visitorId, time, new BigDecimal("400.00"), "ARS", 1, attempt,
                "fb.1.1700000000000.click", "fb.1.1700000000000.123", "physical_store");
    }

    private record Received(String method, URI uri, String authorization, String body) {
    }
}
