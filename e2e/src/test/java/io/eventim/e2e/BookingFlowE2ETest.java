package io.eventim.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import io.eventim.e2e.BookingApi.Response;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class BookingFlowE2ETest extends EnvironmentUp {

    @Test
    @DisplayName("hold two seats, pay, and the seats become BOOKED")
    void holdThenCheckout() {
        List<String> seats = BookingApi.availableSeatIds(2);

        Response held = BookingApi.hold(seats, "e2e");
        assertThat(held.status()).isEqualTo(201);
        assertThat(held.text("status")).isEqualTo("HELD");
        assertThat(held.text("expiresAt")).isNotNull();

        Response confirmed = BookingApi.checkout(held.text("reservationId"));
        assertThat(confirmed.status()).isEqualTo(200);
        assertThat(confirmed.text("status")).isEqualTo("CONFIRMED");
        assertThat(confirmed.body().get("seats").valueStream()
                .map(seat -> seat.get("status").asString()))
                .containsOnly("BOOKED");
    }

    @Test
    @DisplayName("the amount charged is the reservation total, not anything the caller sent")
    void chargesTheReservationTotal() {
        Response held = BookingApi.hold(BookingApi.availableSeatIds(2), "e2e");
        long total = held.body().get("totalMinor").asLong();

        Response confirmed = BookingApi.checkout(held.text("reservationId"));

        assertThat(confirmed.body().get("totalMinor").asLong()).isEqualTo(total);
        assertThat(total).isPositive();
    }

    @Test
    @DisplayName("checking out twice returns the first charge, never a second one")
    void checkoutIsIdempotent() {
        String reservationId = BookingApi.hold(BookingApi.availableSeatIds(1), "e2e")
                .text("reservationId");

        Response first = BookingApi.checkout(reservationId);
        Response replay = BookingApi.checkout(reservationId);

        assertThat(first.text("paymentId")).isNotNull();
        assertThat(replay.text("paymentId")).isEqualTo(first.text("paymentId"));
        assertThat(replay.text("status")).isEqualTo("CONFIRMED");
    }

    @Test
    @DisplayName("a seat someone already holds is refused, and nothing partial is held")
    void takenSeatsAreRefused() {
        List<String> seats = BookingApi.availableSeatIds(3);
        assertThat(BookingApi.hold(List.of(seats.getFirst()), "first").status()).isEqualTo(201);

        assertThat(BookingApi.hold(seats, "second").status()).isEqualTo(409);

        assertThat(BookingApi.seats().stream()
                .filter(seat -> seats.subList(1, 3).contains(seat.get("id").asString()))
                .map(seat -> seat.get("status").asString()))
                .containsOnly("AVAILABLE");
    }
}
