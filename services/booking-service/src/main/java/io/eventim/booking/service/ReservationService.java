package io.eventim.booking.service;

import io.eventim.booking.domain.Reservation;
import io.eventim.booking.domain.ReservationSeat;
import io.eventim.booking.domain.ReservationStatus;
import io.eventim.booking.domain.Seat;
import io.eventim.booking.repository.EventRepository;
import io.eventim.booking.repository.ReservationRepository;
import io.eventim.booking.repository.ReservationSeatRepository;
import io.eventim.booking.repository.SeatRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReservationService {

    private final SeatRepository seats;
    private final ReservationRepository reservations;
    private final ReservationSeatRepository reservationSeats;
    private final EventRepository events;
    private final Duration holdTtl;

    // Written out rather than generated: Spring resolves @Value from constructor
    // parameters, and Lombok would leave the annotation behind on the field.
    public ReservationService(SeatRepository seats,
                              ReservationRepository reservations,
                              ReservationSeatRepository reservationSeats,
                              EventRepository events,
                              @Value("${eventim.booking.hold-ttl}") Duration holdTtl) {
        this.seats = seats;
        this.reservations = reservations;
        this.reservationSeats = reservationSeats;
        this.events = events;
        this.holdTtl = holdTtl;
    }

    @Transactional(readOnly = true)
    public Availability availability(UUID eventId) {
        List<Seat> inventory = seats.findByEventIdOrderBySectionAscRowLabelAscNumberAsc(eventId);
        if (inventory.isEmpty() && !events.existsById(eventId)) {
            throw new EventNotFoundException(eventId);
        }
        return Availability.builder()
                .seats(inventory)
                .asOf(seats.databaseNow())
                .build();
    }

    @Transactional
    public ReservationSnapshot hold(UUID eventId, List<UUID> seatIds, String customerRef) {
        if (!events.existsById(eventId)) {
            throw new EventNotFoundException(eventId);
        }
        List<UUID> distinctSeatIds = seatIds.stream().distinct().toList();

        Instant now = seats.databaseNow();
        Instant heldUntil = now.plus(holdTtl);

        // Flushed, not just saved: seat.held_by references this row, so the insert
        // has to reach the database before the claim below runs.
        Reservation reservation = reservations.saveAndFlush(Reservation.builder()
                .id(UUID.randomUUID())
                .eventId(eventId)
                .customerRef(customerRef)
                .status(ReservationStatus.HELD)
                .expiresAt(heldUntil)
                .build());

        int claimed = seats.claimSeats(eventId, distinctSeatIds, reservation.getId(), heldUntil);
        if (claimed != distinctSeatIds.size()) {
            throw new SeatsUnavailableException(distinctSeatIds,
                    seats.findUnavailableIds(eventId, distinctSeatIds, reservation.getId()));
        }

        List<Seat> held = seats.findByHeldBy(reservation.getId());
        reservationSeats.saveAll(held.stream()
                .map(seat -> ReservationSeat.builder()
                        .id(UUID.randomUUID())
                        .reservationId(reservation.getId())
                        .seatId(seat.getId())
                        .priceMinor(seat.getPriceMinor())
                        .build())
                .toList());

        return ReservationSnapshot.builder()
                .reservation(reservation)
                .seats(held)
                .asOf(now)
                .build();
    }

    @Transactional(readOnly = true)
    public ReservationSnapshot find(UUID reservationId) {
        Reservation reservation = reservations.findById(reservationId)
                .orElseThrow(() -> new ReservationNotFoundException(reservationId));
        return ReservationSnapshot.builder()
                .reservation(reservation)
                .seats(seats.findByReservationId(reservationId))
                .asOf(seats.databaseNow())
                .build();
    }
}
