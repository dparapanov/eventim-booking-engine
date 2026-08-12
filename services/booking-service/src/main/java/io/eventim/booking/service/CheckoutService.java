package io.eventim.booking.service;

import io.eventim.booking.client.PaymentClient;
import io.eventim.booking.client.PaymentOutcomeDTO;
import io.eventim.booking.client.PaymentSimulation;
import io.eventim.booking.domain.Reservation;
import io.eventim.booking.domain.ReservationStatus;
import io.eventim.booking.domain.Seat;
import io.eventim.booking.repository.ReservationRepository;
import io.eventim.booking.repository.ReservationSeatRepository;
import io.eventim.booking.repository.SeatRepository;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.Builder;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@RequiredArgsConstructor
public class CheckoutService {

    private static final String LOST_SEATS = "Hold expired before the seats could be booked";

    private final ReservationRepository reservations;
    private final SeatRepository seats;
    private final ReservationSeatRepository reservationSeats;
    private final PaymentClient payments;
    private final TransactionTemplate tx;

    public ReservationSnapshot checkout(UUID reservationId, PaymentSimulation simulation) {
        Optional<Charge> claimed = claim(reservationId);
        if (claimed.isEmpty()) {
            return view(reservationId);
        }
        Charge charge = claimed.get();

        // Deliberately outside any transaction: a database transaction held across
        // a network call would pin a connection for as long as the provider takes.
        PaymentOutcomeDTO outcome = payments.charge(
                reservationId, charge.amountMinor(), charge.currency(), simulation);

        return settle(charge, outcome);
    }

    public void resume(UUID reservationId) {
        ReservationStatus status = tx.execute(ignored -> reservations.findById(reservationId)
                .orElseThrow(() -> new ReservationNotFoundException(reservationId))
                .getStatus());

        if (status == ReservationStatus.REFUND_PENDING) {
            finishRefund(reservationId);
            return;
        }
        if (status != ReservationStatus.PAYMENT_PENDING) {
            return;
        }

        Charge charge = tx.execute(ignored -> chargeFor(reservationId));
        settle(charge, payments.charge(reservationId, charge.amountMinor(), charge.currency(),
                PaymentSimulation.NONE));
    }

    /**
     * Gives up on a reservation the reconciler cannot finish, and deliberately
     * lets the two invariants diverge: the seats go back on sale even though a
     * charge may have succeeded. Inventory is enforced automatically and cannot
     * be recovered by hand, whereas a stranded payment can — so the seats win,
     * and NEEDS_ATTENTION is the trace a human follows to refund it.
     */
    public void abandon(UUID reservationId, String reason) {
        tx.executeWithoutResult(status -> {
            if (reservations.abandon(reservationId, reason) == 1) {
                seats.releaseSeats(reservationId);
            }
        });
    }

    private Optional<Charge> claim(UUID reservationId) {
        return tx.execute(status -> {
            if (reservations.claimForCheckout(reservationId) == 1) {
                return Optional.of(chargeFor(reservationId));
            }
            // Read after the failed claim, never before: a stale read cannot tell
            // an expired hold apart from a checkout another request just won.
            Reservation current = reservations.findById(reservationId)
                    .orElseThrow(() -> new ReservationNotFoundException(reservationId));
            if (current.getStatus() == ReservationStatus.CONFIRMED) {
                return Optional.empty();
            }
            throw current.getStatus() == ReservationStatus.HELD
                    ? new CheckoutNotPossibleException(reservationId)
                    : new CheckoutNotPossibleException(reservationId, current.getStatus());
        });
    }

    private ReservationSnapshot settle(Charge charge, PaymentOutcomeDTO outcome) {
        UUID reservationId = charge.reservationId();

        if (!outcome.succeeded()) {
            tx.executeWithoutResult(status -> {
                if (reservations.markFailed(reservationId, outcome.failureReason()) == 1) {
                    seats.releaseSeats(reservationId);
                }
            });
            throw new PaymentDeclinedException(reservationId, outcome.failureReason());
        }

        String paymentId = outcome.paymentId().toString();
        boolean booked = Boolean.TRUE.equals(tx.execute(status -> {
            // The same predicate that acquired the seats now promotes them, so a
            // hold that lapsed mid-payment simply matches nothing.
            if (seats.bookSeats(reservationId) != charge.seatCount()
                    || reservations.confirm(reservationId, paymentId) != 1) {
                status.setRollbackOnly();
                return false;
            }
            return true;
        }));
        if (booked) {
            return view(reservationId);
        }

        // Zero rows means another actor already settled this reservation, quite
        // possibly by confirming it. Refunding here would undo their booking and
        // leave the seats BOOKED with the money handed back.
        boolean ours = Boolean.TRUE.equals(tx.execute(status ->
                reservations.beginRefund(reservationId, paymentId) == 1));
        if (!ours) {
            return view(reservationId);
        }

        finishRefund(reservationId);
        throw new SeatsLostException(reservationId);
    }

    private void finishRefund(UUID reservationId) {
        payments.refund(reservationId, LOST_SEATS);
        tx.executeWithoutResult(status -> {
            if (reservations.markRefunded(reservationId, LOST_SEATS) == 1) {
                seats.releaseSeats(reservationId);
            }
        });
    }

    private Charge chargeFor(UUID reservationId) {
        List<Seat> covered = seats.findByReservationId(reservationId);
        if (covered.isEmpty()) {
            throw new ReservationNotChargeableException(
                    "Reservation " + reservationId + " covers no seats");
        }
        Set<String> currencies =
                new LinkedHashSet<>(covered.stream().map(Seat::getCurrency).toList());
        if (currencies.size() > 1) {
            throw new ReservationNotChargeableException("Reservation " + reservationId
                    + " mixes currencies " + currencies + ", so it has no single total");
        }
        return Charge.builder()
                .reservationId(reservationId)
                .amountMinor(reservationSeats.totalMinor(reservationId))
                .currency(currencies.iterator().next())
                .seatCount(covered.size())
                .build();
    }

    private ReservationSnapshot view(UUID reservationId) {
        return tx.execute(status -> {
            Reservation reservation = reservations.findById(reservationId)
                    .orElseThrow(() -> new ReservationNotFoundException(reservationId));
            return ReservationSnapshot.builder()
                    .reservation(reservation)
                    .seats(seats.findByReservationId(reservationId))
                    .asOf(seats.databaseNow())
                    .build();
        });
    }

    @Builder
    private record Charge(UUID reservationId, long amountMinor, String currency, int seatCount) {
    }
}
