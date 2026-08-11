package io.eventim.booking.api;

import io.eventim.booking.domain.Reservation;
import io.eventim.booking.domain.ReservationStatus;
import io.eventim.booking.domain.Seat;
import lombok.Builder;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Builder
public record ReservationResponseDTO(
        UUID reservationId,
        UUID eventId,
        String customerRef,
        ReservationStatus status,
        Instant expiresAt,
        List<SeatResponseDTO> seats,
        long totalMinor,
        String currency,
        String paymentId) {

    public static ReservationResponseDTO of(Reservation reservation, List<Seat> covered, Instant now) {
        List<SeatResponseDTO> seats = covered.stream()
                .map(seat -> SeatResponseDTO.of(seat, now))
                .toList();
        long total = covered.stream().mapToLong(Seat::getPriceMinor).sum();
        String currency = covered.isEmpty() ? null : covered.getFirst().getCurrency();
        return ReservationResponseDTO.builder()
                .reservationId(reservation.getId())
                .eventId(reservation.getEventId())
                .customerRef(reservation.getCustomerRef())
                .status(reservation.getStatus())
                .expiresAt(reservation.getExpiresAt())
                .seats(seats)
                .totalMinor(total)
                .currency(currency)
                .paymentId(reservation.getPaymentId())
                .build();
    }
}
