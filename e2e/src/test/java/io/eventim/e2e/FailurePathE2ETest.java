package io.eventim.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.eventim.e2e.BookingApi.Response;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class FailurePathE2ETest extends EnvironmentUp {

    @Test
    @DisplayName("a declined card releases the seats instead of stranding them")
    void declinedCardReleasesSeats() {
        String seat = BookingApi.availableSeatIds(1).getFirst();
        String reservationId = BookingApi.hold(java.util.List.of(seat), "e2e")
                .text("reservationId");

        Response declined = BookingApi.checkout(reservationId,
                Map.of("X-Simulate-Failure", "decline"));

        assertThat(declined.status()).isEqualTo(402);
        assertThat(BookingApi.reservation(reservationId).text("status")).isEqualTo("FAILED");
        assertThat(BookingApi.seats().stream()
                .filter(s -> seat.equals(s.get("id").asString()))
                .map(s -> s.get("status").asString()))
                .containsExactly("AVAILABLE");
    }

    @Test
    @DisplayName("a provider outage leaves the booking to the reconciler, which finishes it")
    void outageIsFinishedByTheReconciler() {
        String reservationId = BookingApi.hold(BookingApi.availableSeatIds(1), "e2e")
                .text("reservationId");

        Response outage = BookingApi.checkout(reservationId,
                Map.of("X-Simulate-Failure", "error"));

        assertThat(outage.status()).isEqualTo(503);
        assertThat(BookingApi.reservation(reservationId).text("status")).isEqualTo("PAYMENT_PENDING");

        // Nobody intervenes. The reconciler replays the idempotent charge and
        // finishes the booking on its own.
        await().atMost(Duration.ofMinutes(2)).pollInterval(Duration.ofSeconds(5))
                .untilAsserted(() -> assertThat(
                        BookingApi.reservation(reservationId).text("status")).isEqualTo("CONFIRMED"));
    }

    @Test
    @DisplayName("a slow provider still succeeds")
    void slowProviderStillSucceeds() {
        String reservationId = BookingApi.hold(BookingApi.availableSeatIds(1), "e2e")
                .text("reservationId");

        Response confirmed = BookingApi.checkout(reservationId,
                Map.of("X-Simulate-Delay-Ms", "3000"));

        assertThat(confirmed.status()).isEqualTo(200);
        assertThat(confirmed.text("status")).isEqualTo("CONFIRMED");
    }
}
