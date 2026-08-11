package io.eventim.booking.service;

import io.eventim.booking.api.ReservationView;
import io.eventim.booking.api.SeatView;
import io.eventim.booking.domain.Reservation;
import io.eventim.booking.domain.ReservationSeat;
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
    public List<SeatView> availability(UUID eventId) {
        List<Seat> inventory = seats.findByEventIdOrderBySectionAscRowLabelAscNumberAsc(eventId);
        // Seats prove the event exists, so the extra lookup only runs for the empty
        // case — an event genuinely without seats still answers with an empty list.
        if (inventory.isEmpty() && !events.existsById(eventId)) {
            throw new EventNotFoundException(eventId);
        }
        Instant now = seats.databaseNow();
        return inventory.stream().map(seat -> SeatView.of(seat, now)).toList();
    }

    @Transactional
    public ReservationView hold(UUID eventId, List<UUID> seatIds, String customerRef) {
        if (!events.existsById(eventId)) {
            throw new EventNotFoundException(eventId);
        }
        List<UUID> distinctSeatIds = seatIds.stream().distinct().toList();

        Instant now = seats.databaseNow();
        Instant heldUntil = now.plus(holdTtl);

        // Flushed, not just saved: seat.held_by references this row, so the insert
        // has to reach the database before the claim below runs.
        Reservation reservation = reservations.saveAndFlush(
                new Reservation(UUID.randomUUID(), eventId, customerRef, heldUntil));

        int claimed = seats.claimSeats(eventId, distinctSeatIds, reservation.getId(), heldUntil);
        if (claimed != distinctSeatIds.size()) {
            throw new SeatsUnavailableException(distinctSeatIds,
                    seats.findUnavailableIds(eventId, distinctSeatIds, reservation.getId()));
        }

        List<Seat> held = seats.findByHeldBy(reservation.getId());
        reservationSeats.saveAll(held.stream()
                .map(seat -> new ReservationSeat(
                        reservation.getId(), seat.getId(), seat.getPriceMinor()))
                .toList());

        return ReservationView.of(reservation, held, now);
    }

    @Transactional(readOnly = true)
    public ReservationView find(UUID reservationId) {
        Reservation reservation = reservations.findById(reservationId)
                .orElseThrow(() -> new ReservationNotFoundException(reservationId));
        return ReservationView.of(reservation,
                seats.findByReservationId(reservationId), seats.databaseNow());
    }
}
