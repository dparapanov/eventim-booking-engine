package io.eventim.booking.service;

import io.eventim.booking.domain.Reservation;
import io.eventim.booking.domain.ReservationSeat;
import io.eventim.booking.domain.Seat;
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

/** Places temporary holds on seats. */
@Service
public class ReservationService {

    private final SeatRepository seats;
    private final ReservationRepository reservations;
    private final ReservationSeatRepository reservationSeats;
    private final Duration holdTtl;

    public ReservationService(SeatRepository seats,
                              ReservationRepository reservations,
                              ReservationSeatRepository reservationSeats,
                              @Value("${eventim.booking.hold-ttl}") Duration holdTtl) {
        this.seats = seats;
        this.reservations = reservations;
        this.reservationSeats = reservationSeats;
        this.holdTtl = holdTtl;
    }

    /**
     * Holds every requested seat for the configured TTL, or nothing at all.
     *
     * @throws SeatsUnavailableException if any requested seat could not be claimed,
     *                                   which rolls back the whole transaction
     */
    @Transactional
    public Reservation hold(UUID eventId, List<UUID> seatIds, String customerRef) {
        if (seatIds == null || seatIds.isEmpty()) {
            throw new IllegalArgumentException("at least one seat must be requested");
        }
        List<UUID> distinctSeatIds = seatIds.stream().distinct().toList();

        // One deadline, read from the database clock, shared by the reservation and
        // every seat it holds — so the two can never disagree about when it lapses.
        Instant heldUntil = seats.deadlineFromNow(holdTtl.toSeconds());

        // The reservation row must exist before seats can reference it.
        Reservation reservation = reservations.saveAndFlush(
                new Reservation(UUID.randomUUID(), eventId, customerRef, heldUntil));

        int claimed = seats.claimSeats(eventId, distinctSeatIds, reservation.getId(), heldUntil);
        if (claimed != distinctSeatIds.size()) {
            // All-or-nothing. Rolling back releases the reservation row too, so no
            // partial hold and no orphaned seats are left behind.
            throw new SeatsUnavailableException(distinctSeatIds, claimed);
        }

        List<Seat> held = seats.findByHeldBy(reservation.getId());
        reservationSeats.saveAll(held.stream()
                .map(seat -> new ReservationSeat(
                        reservation.getId(), seat.getId(), seat.getPriceMinor()))
                .toList());

        return reservation;
    }
}
