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

/** Seat availability and temporary holds. */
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

    /**
     * Current availability for an event.
     *
     * <p>Statuses are evaluated against the database clock, so a seat whose hold
     * has lapsed is reported AVAILABLE — matching what a reservation request would
     * actually accept.
     */
    @Transactional(readOnly = true)
    public List<SeatView> availability(UUID eventId) {
        if (!events.existsById(eventId)) {
            throw new EventNotFoundException(eventId);
        }
        Instant now = seats.databaseNow();
        return seats.findByEventIdOrderBySectionAscRowLabelAscNumberAsc(eventId).stream()
                .map(seat -> SeatView.of(seat, now))
                .toList();
    }

    /**
     * Holds every requested seat for the configured TTL, or nothing at all.
     *
     * @throws SeatsUnavailableException if any requested seat could not be claimed,
     *                                   which rolls back the whole transaction
     */
    @Transactional
    public ReservationView hold(UUID eventId, List<UUID> seatIds, String customerRef) {
        if (!events.existsById(eventId)) {
            throw new EventNotFoundException(eventId);
        }
        List<UUID> distinctSeatIds = seatIds.stream().distinct().toList();

        // The clock is read from the database, never from the JVM: with several
        // replicas running, clock skew between pods would otherwise let two of them
        // disagree about whether a hold has lapsed. The reservation and every seat
        // it holds then share one deadline derived from that single reading.
        Instant now = seats.databaseNow();
        Instant heldUntil = now.plus(holdTtl);

        // The reservation row must exist before seats can reference it.
        Reservation reservation = reservations.saveAndFlush(
                new Reservation(UUID.randomUUID(), eventId, customerRef, heldUntil));

        int claimed = seats.claimSeats(eventId, distinctSeatIds, reservation.getId(), heldUntil);
        if (claimed != distinctSeatIds.size()) {
            // Name the offenders before rolling back, so the caller learns which
            // seats to avoid rather than just that something failed.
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
