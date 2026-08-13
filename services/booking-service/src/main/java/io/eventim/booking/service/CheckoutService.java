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
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@Slf4j
@RequiredArgsConstructor
public class CheckoutService {

    private static final String LOST_SEATS = "Hold expired before the seats could be booked";

    private final ReservationService reservationService;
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
            log.info("Reservation {} declined ({}), seats released",
                    reservationId, outcome.failureReason());
            throw new PaymentDeclinedException(reservationId, outcome.failureReason());
        }

        String paymentId = outcome.paymentId().toString();
        boolean booked = Boolean.TRUE.equals(tx.execute(status -> {
            if (seats.bookSeats(reservationId) != charge.seatCount()
                    || reservations.confirm(reservationId, paymentId) != 1) {
                status.setRollbackOnly();
                return false;
            }
            return true;
        }));
        if (booked) {
            log.info("Reservation {} confirmed with payment {}", reservationId, paymentId);
            return view(reservationId);
        }

        boolean ours = Boolean.TRUE.equals(tx.execute(status ->
                reservations.beginRefund(reservationId, paymentId) == 1));
        if (!ours) {
            return view(reservationId);
        }

        log.warn("Reservation {} lost its seats after payment {} succeeded, refunding",
                reservationId, paymentId);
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
        return new Charge(reservationId,
                reservationSeats.totalMinor(reservationId),
                covered.getFirst().getCurrency(),
                covered.size());
    }

    private ReservationSnapshot view(UUID reservationId) {
        return reservationService.find(reservationId);
    }

    private record Charge(UUID reservationId, long amountMinor, String currency, int seatCount) {
    }
}
