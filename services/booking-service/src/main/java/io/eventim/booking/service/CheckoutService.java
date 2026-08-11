package io.eventim.booking.service;

import io.eventim.booking.api.ReservationResponseDTO;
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
import lombok.Builder;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@RequiredArgsConstructor
public class CheckoutService {

    private static final String LOST_SEATS =
            "Hold expired before the seats could be booked";

    private final ReservationRepository reservations;
    private final SeatRepository seats;
    private final ReservationSeatRepository reservationSeats;
    private final PaymentClient payments;
    private final TransactionTemplate tx;

    public ReservationResponseDTO checkout(UUID reservationId, PaymentSimulation simulation) {
        Optional<Charge> claimed = claim(reservationId);
        if (claimed.isEmpty()) {
            return view(reservationId);
        }
        Charge charge = claimed.get();

        // Deliberately outside any transaction: a database transaction held across
        // a network call would pin a connection for as long as the provider takes.
        PaymentOutcomeDTO outcome =
                payments.charge(reservationId, charge.amountMinor(), charge.currency(),
                        simulation);

        return settle(charge, outcome);
    }

    private Optional<Charge> claim(UUID reservationId) {
        return tx.execute(status -> {
            Reservation reservation = reservations.findById(reservationId)
                    .orElseThrow(() -> new ReservationNotFoundException(reservationId));

            if (reservation.getStatus() == ReservationStatus.CONFIRMED) {
                return Optional.empty();
            }
            if (reservations.claimForCheckout(reservationId) != 1) {
                throw reservation.getStatus() == ReservationStatus.HELD
                        ? new CheckoutNotPossibleException(reservationId)
                        : new CheckoutNotPossibleException(reservationId, reservation.getStatus());
            }

            List<Seat> covered = seats.findByReservationId(reservationId);
            return Optional.of(Charge.builder()
                    .reservationId(reservationId)
                    .amountMinor(reservationSeats.totalMinor(reservationId))
                    .currency(covered.getFirst().getCurrency())
                    .seatCount(covered.size())
                    .build());
        });
    }

    private ReservationResponseDTO settle(Charge charge, PaymentOutcomeDTO outcome) {
        UUID reservationId = charge.reservationId();

        if (!outcome.succeeded()) {
            tx.executeWithoutResult(status -> {
                seats.releaseSeats(reservationId);
                Reservation reservation = reservations.findById(reservationId).orElseThrow();
                reservation.setStatus(ReservationStatus.FAILED);
                reservation.setFailureReason(outcome.failureReason());
                reservations.save(reservation);
            });
            throw new PaymentDeclinedException(reservationId, outcome.failureReason());
        }

        boolean booked = Boolean.TRUE.equals(tx.execute(status -> {
            // The same predicate that acquired the seats now promotes them, so a
            // hold that lapsed mid-payment simply matches nothing.
            if (seats.bookSeats(reservationId) != charge.seatCount()) {
                status.setRollbackOnly();
                return false;
            }
            Reservation reservation = reservations.findById(reservationId).orElseThrow();
            reservation.setStatus(ReservationStatus.CONFIRMED);
            reservation.setPaymentId(outcome.paymentId().toString());
            reservations.save(reservation);
            return true;
        }));

        if (!booked) {
            refund(reservationId, outcome);
            throw new SeatsLostException(reservationId);
        }
        return view(reservationId);
    }

    private void refund(UUID reservationId, PaymentOutcomeDTO outcome) {
        // Recorded before the call so a crash leaves a row the reconciler can find.
        tx.executeWithoutResult(status -> {
            Reservation reservation = reservations.findById(reservationId).orElseThrow();
            reservation.setStatus(ReservationStatus.REFUND_PENDING);
            reservation.setPaymentId(outcome.paymentId().toString());
            reservations.save(reservation);
        });

        payments.refund(reservationId, LOST_SEATS);

        tx.executeWithoutResult(status -> {
            seats.releaseSeats(reservationId);
            Reservation reservation = reservations.findById(reservationId).orElseThrow();
            reservation.setStatus(ReservationStatus.REFUNDED);
            reservation.setFailureReason(LOST_SEATS);
            reservations.save(reservation);
        });
    }

    /**
     * Finishes a checkout that was interrupted after the charge. Charging again is
     * safe because the payment service is idempotent per reservation: the replay
     * returns the original outcome instead of taking more money.
     */
    public void resume(UUID reservationId) {
        Reservation reservation = tx.execute(status ->
                reservations.findById(reservationId)
                        .orElseThrow(() -> new ReservationNotFoundException(reservationId)));

        if (reservation.getStatus() == ReservationStatus.REFUND_PENDING) {
            payments.refund(reservationId, LOST_SEATS);
            tx.executeWithoutResult(status -> {
                seats.releaseSeats(reservationId);
                Reservation stored = reservations.findById(reservationId).orElseThrow();
                stored.setStatus(ReservationStatus.REFUNDED);
                stored.setFailureReason(LOST_SEATS);
                reservations.save(stored);
            });
            return;
        }

        List<Seat> covered = tx.execute(status -> seats.findByReservationId(reservationId));
        Charge charge = Charge.builder()
                .reservationId(reservationId)
                .amountMinor(reservationSeats.totalMinor(reservationId))
                .currency(covered.getFirst().getCurrency())
                .seatCount(covered.size())
                .build();

        settle(charge, payments.charge(reservationId, charge.amountMinor(), charge.currency(),
                PaymentSimulation.NONE));
    }

    public void abandon(UUID reservationId, String reason) {
        tx.executeWithoutResult(status -> {
            seats.releaseSeats(reservationId);
            Reservation reservation = reservations.findById(reservationId).orElseThrow();
            reservation.setStatus(ReservationStatus.NEEDS_ATTENTION);
            reservation.setFailureReason(reason);
            reservations.save(reservation);
        });
    }

    private ReservationResponseDTO view(UUID reservationId) {
        return tx.execute(status -> {
            Reservation reservation = reservations.findById(reservationId)
                    .orElseThrow(() -> new ReservationNotFoundException(reservationId));
            return ReservationResponseDTO.of(reservation,
                    seats.findByReservationId(reservationId), seats.databaseNow());
        });
    }

    @Builder
    private record Charge(UUID reservationId, long amountMinor, String currency, int seatCount) {
    }
}
