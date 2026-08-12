package io.eventim.booking.api;

import io.eventim.booking.domain.Reservation;
import io.eventim.booking.service.ReservationSnapshot;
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

    public static ReservationResponseDTO of(ReservationSnapshot snapshot) {
        Reservation reservation = snapshot.reservation();
        List<Seat> covered = snapshot.seats();
        List<SeatResponseDTO> seats = covered.stream()
                .map(seat -> SeatResponseDTO.of(seat, snapshot.asOf()))
                .toList();
        // Expiry is a predicate here too. Reporting the stored status would have
        // one payload claim the reservation is HELD while its seats already read
        // AVAILABLE, which is the same lie the seat projection exists to avoid.
        ReservationStatus status = reservation.getStatus() == ReservationStatus.HELD
                && reservation.getExpiresAt().isBefore(snapshot.asOf())
                        ? ReservationStatus.EXPIRED
                        : reservation.getStatus();
        long total = covered.stream().mapToLong(Seat::getPriceMinor).sum();
        String currency = covered.isEmpty() ? null : covered.getFirst().getCurrency();
        return ReservationResponseDTO.builder()
                .reservationId(reservation.getId())
                .eventId(reservation.getEventId())
                .customerRef(reservation.getCustomerRef())
                .status(status)
                .expiresAt(reservation.getExpiresAt())
                .seats(seats)
                .totalMinor(total)
                .currency(currency)
                .paymentId(reservation.getPaymentId())
                .build();
    }
}
