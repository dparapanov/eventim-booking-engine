package io.eventim.e2e;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Thin client for the deployed stack. Deliberately not Spring: these tests are a
 * customer, and a customer has none of our code.
 */
final class BookingApi {

    static final String DEMO_EVENT = "11111111-1111-1111-1111-111111111111";

    private static final String BOOKING = System.getProperty("booking.url", "http://localhost:18080");
    private static final String PAYMENT = System.getProperty("payment.url", "http://localhost:18081");
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    record Response(int status, JsonNode body) {

        String text(String field) {
            JsonNode value = body.get(field);
            return value == null || value.isNull() ? null : value.asString();
        }
    }

    static boolean isUp() {
        try {
            return get(BOOKING + "/actuator/health").status() == 200
                    && get(PAYMENT + "/actuator/health").status() == 200;
        } catch (RuntimeException unreachable) {
            return false;
        }
    }

    static List<JsonNode> seats() {
        return get(BOOKING + "/v1/events/" + DEMO_EVENT + "/seats").body().valueStream().toList();
    }

    static List<String> availableSeatIds(int count) {
        List<String> free = seats().stream()
                .filter(seat -> "AVAILABLE".equals(seat.get("status").asString()))
                .map(seat -> seat.get("id").asString())
                .limit(count)
                .toList();
        if (free.size() < count) {
            throw new IllegalStateException("only " + free.size() + " seats free, needed " + count
                    + " — reset the seat table to AVAILABLE");
        }
        return free;
    }

    static Response hold(List<String> seatIds, String customerRef) {
        return post(BOOKING + "/v1/reservations", Map.of(
                "eventId", DEMO_EVENT, "seatIds", seatIds, "customerRef", customerRef), Map.of());
    }

    static Response checkout(String reservationId) {
        return checkout(reservationId, Map.of());
    }

    static Response checkout(String reservationId, Map<String, String> headers) {
        return post(BOOKING + "/v1/checkout",
                Map.of("reservationId", reservationId, "paymentMethod", "e2e-card"), headers);
    }

    static Response reservation(String reservationId) {
        return get(BOOKING + "/v1/reservations/" + reservationId);
    }

    static Response charge(String reservationId, long amountMinor, String currency) {
        return post(PAYMENT + "/v1/payments", Map.of(
                "reservationId", reservationId,
                "amountMinor", amountMinor,
                "currency", currency), Map.of());
    }

    static Response get(String url) {
        return send(HttpRequest.newBuilder(URI.create(url)).GET());
    }

    private static Response post(String url, Object body, Map<String, String> headers) {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)));
        headers.forEach(request::header);
        return send(request);
    }

    private static Response send(HttpRequest.Builder request) {
        try {
            HttpResponse<String> response =
                    HTTP.send(request.timeout(Duration.ofSeconds(60)).build(),
                            HttpResponse.BodyHandlers.ofString());
            String body = response.body();
            return new Response(response.statusCode(),
                    body == null || body.isBlank() ? JSON.createObjectNode() : JSON.readTree(body));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        } catch (Exception failed) {
            throw new IllegalStateException(failed);
        }
    }

    private BookingApi() {
    }
}
