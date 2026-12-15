package com.padle.core.integrations.marketing;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.padle.core.application.marketing.MetaExternalId;
import com.padle.core.application.registration.MarketingEvents.Delivery;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;

final class MetaCapiClient {
    private static final URI GRAPH_BASE_URI = URI.create("https://graph.facebook.com/");

    private final ObjectMapper json;
    private final MetaProperties properties;
    private final HttpClient http;
    private final URI graphBaseUri;

    MetaCapiClient(ObjectMapper json, MetaProperties properties, HttpClient http) {
        this(json, properties, http, GRAPH_BASE_URI);
    }

    MetaCapiClient(ObjectMapper json, MetaProperties properties, HttpClient http, URI graphBaseUri) {
        this.json = json;
        this.properties = properties;
        this.http = http;
        this.graphBaseUri = graphBaseUri;
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Envelope(List<ServerEvent> data, String test_event_code) { }
    record ServerEvent(String event_name, long event_time, String event_id, String action_source,
                       UserData user_data, CustomData custom_data) { }
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record UserData(List<String> external_id, String fbc, String fbp) { }
    record CustomData(BigDecimal value, String currency, List<String> content_ids,
                      String content_type, int num_items, int paid_participants) { }
    record Result(boolean accepted, int httpStatus, int messageCount) { }

    Envelope payload(Delivery delivery) {
        UserData user = new UserData(List.of(MetaExternalId.forVisitor(delivery.visitorId())), delivery.fbc(), delivery.fbp());
        CustomData custom = new CustomData(delivery.amount(), delivery.currency(),
                List.of(Long.toString(delivery.tournamentId())), "product", 1, delivery.paidParticipants());
        ServerEvent event = new ServerEvent("Purchase", delivery.occurredAt().getEpochSecond(),
                delivery.eventId().toString(), delivery.actionSource(), user, custom);
        return new Envelope(List.of(event), properties.testMode() ? properties.testEventCode() : null);
    }

    Result send(Delivery delivery) {
        if (!properties.serverEnabled()) {
            return new Result(false, 0, 0);
        }
        URI endpoint = graphBaseUri.resolve(properties.apiVersion() + "/" + properties.pixelId() + "/events");
        HttpRequest request = HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(5))
                .header("Authorization", "Bearer " + properties.accessToken()).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload(delivery)))).build();
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                return new Result(false, response.statusCode(), 0);
            }
            var body = json.readTree(response.body());
            boolean accepted = body.path("events_received").asInt(0) == 1;
            return new Result(accepted, response.statusCode(), body.path("messages").size());
        } catch (IOException | JacksonException exception) {
            return new Result(false, 0, 0);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return new Result(false, 0, 0);
        }
    }
}
