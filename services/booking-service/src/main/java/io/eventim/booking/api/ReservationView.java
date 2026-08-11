package io.eventim.booking.api;

import io.eventim.booking.domain.Reservation;
import io.eventim.booking.domain.ReservationStatus;
import io.eventim.booking.domain.Seat;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ReservationView(
        UUID reservationId,
        UUID eventId,
        String customerRef,
        ReservationStatus status,
        Instant expiresAt,
        List<SeatView> seats,
        long totalMinor,
        String currency) {

    public static ReservationView of(Reservation reservation, List<Seat> seats, Instant now) {
        List<SeatView> views = seats.stream().map(seat -> SeatView.of(seat, now)).toList();
        long total = seats.stream().mapToLong(Seat::getPriceMinor).sum();
        String currency = seats.isEmpty() ? null : seats.getFirst().getCurrency();
        return new ReservationView(
                reservation.getId(),
                reservation.getEventId(),
                reservation.getCustomerRef(),
                reservation.getStatus(),
                reservation.getExpiresAt(),
                views,
                total,
                currency);
    }
}
