package io.eventim.booking.service;

import io.eventim.booking.domain.Reservation;
import io.eventim.booking.repository.ReservationRepository;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
public class StuckCheckoutReconciler {

    private static final Logger log = LoggerFactory.getLogger(StuckCheckoutReconciler.class);

    private final ReservationRepository reservations;
    private final CheckoutService checkout;
    private final TransactionTemplate tx;
    private final Duration grace;
    private final int maxAttempts;
    private final int batchSize;

    public StuckCheckoutReconciler(
            ReservationRepository reservations,
            CheckoutService checkout,
            TransactionTemplate tx,
            @Value("${eventim.booking.reconciler.grace}") Duration grace,
            @Value("${eventim.booking.reconciler.max-attempts}") int maxAttempts,
            @Value("${eventim.booking.reconciler.batch-size}") int batchSize) {
        this.reservations = reservations;
        this.checkout = checkout;
        this.tx = tx;
        this.grace = grace;
        this.maxAttempts = maxAttempts;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${eventim.booking.reconciler.interval}")
    public void reconcile() {
        List<UUID> stuck = reservations.findStuck(grace.toSeconds(), batchSize);
        for (UUID reservationId : stuck) {
            drive(reservationId);
        }
    }

    private void drive(UUID reservationId) {
        // Claiming is what makes this safe with several replicas running: only one
        // wins the conditional update, and winning is also what advances the
        // attempt counter, so the ceiling below is reachable at all.
        boolean claimed = Boolean.TRUE.equals(tx.execute(status ->
                reservations.claimForReconcile(reservationId, grace.toSeconds()) == 1));
        if (!claimed) {
            return;
        }
        Reservation reservation = reservations.findById(reservationId).orElse(null);
        if (reservation == null) {
            return;
        }
        if (reservation.getPaymentAttempts() > maxAttempts) {
            log.error("Reservation {} gave up after {} attempts and needs a human",
                    reservationId, reservation.getPaymentAttempts());
            checkout.abandon(reservationId, "Gave up after " + maxAttempts + " attempts");
            return;
        }
        try {
            checkout.resume(reservationId);
            log.info("Reservation {} finished by the reconciler", reservationId);
        } catch (PaymentDeclinedException | SeatsLostException resolved) {
            // Both are terminal outcomes, not failures: the saga reached a decision.
            log.info("Reservation {} resolved as {}", reservationId, resolved.getMessage());
        } catch (RuntimeException retryable) {
            log.warn("Reservation {} still stuck: {}", reservationId, retryable.getMessage());
        }
    }
}
