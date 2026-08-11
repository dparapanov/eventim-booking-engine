package io.eventim.payment.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import io.eventim.payment.TestcontainersConfiguration;
import io.eventim.payment.domain.Payment;
import io.eventim.payment.domain.PaymentStatus;
import io.eventim.payment.domain.Refund;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Charging twice for one reservation is the failure this service exists to
 * prevent, so these tests drive the service directly rather than through HTTP.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class PaymentServiceTest {

    @Autowired
    private PaymentService payments;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID reservationId;

    @BeforeEach
    void reset() {
        jdbc.update("DELETE FROM refund");
        jdbc.update("DELETE FROM payment");
        reservationId = UUID.randomUUID();
    }

    @Test
    @DisplayName("records a charge and reports that it created it")
    void recordsCharge() {
        Recorded<Payment> outcome = payments.charge(reservationId, 24000, "EUR", false);

        assertThat(outcome.created()).isTrue();
        assertThat(outcome.value().getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(outcome.value().getAmountMinor()).isEqualTo(24000);
    }

    @Test
    @DisplayName("a replay returns the original charge and stores nothing new")
    void replayReturnsOriginal() {
        Recorded<Payment> first = payments.charge(reservationId, 24000, "EUR", false);

        // Same reservation, different amount: the stored outcome must win, so a
        // retry cannot quietly change what the customer was charged.
        Recorded<Payment> replay = payments.charge(reservationId, 99999, "EUR", false);

        assertThat(replay.created()).isFalse();
        assertThat(replay.value().getId()).isEqualTo(first.value().getId());
        assertThat(replay.value().getAmountMinor()).isEqualTo(24000);
        assertThat(countPayments()).isEqualTo(1);
    }

    @Test
    @DisplayName("a declined charge is recorded, not thrown away")
    void recordsDecline() {
        Recorded<Payment> outcome = payments.charge(reservationId, 24000, "EUR", true);

        assertThat(outcome.value().getStatus()).isEqualTo(PaymentStatus.DECLINED);
        assertThat(outcome.value().getFailureReason()).isNotBlank();
        assertThat(countPayments()).isEqualTo(1);
    }

    @Test
    @DisplayName("32 concurrent charges for one reservation store exactly one payment")
    void concurrentChargesChargeOnce() throws Exception {
        int threads = 32;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch startGun = new CountDownLatch(1);
        List<Future<Recorded<Payment>>> attempts = new ArrayList<>();

        try {
            for (int i = 0; i < threads; i++) {
                attempts.add(pool.submit(() -> {
                    startGun.await();
                    return payments.charge(reservationId, 24000, "EUR", false);
                }));
            }
            startGun.countDown();

            List<Recorded<Payment>> outcomes = new ArrayList<>();
            for (Future<Recorded<Payment>> attempt : attempts) {
                outcomes.add(attempt.get(60, TimeUnit.SECONDS));
            }

            assertThat(outcomes).filteredOn(Recorded::created).hasSize(1);
            assertThat(outcomes).extracting(outcome -> outcome.value().getId())
                    .containsOnly(outcomes.getFirst().value().getId());
            assertThat(countPayments()).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("refunds the full amount once, however many times it is asked")
    void refundIsIdempotent() {
        payments.charge(reservationId, 24000, "EUR", false);

        Recorded<Refund> first = payments.refund(reservationId, "seats lost");
        Recorded<Refund> replay = payments.refund(reservationId, "asked again");

        assertThat(first.created()).isTrue();
        assertThat(first.value().getAmountMinor()).isEqualTo(24000);
        assertThat(replay.created()).isFalse();
        assertThat(replay.value().getId()).isEqualTo(first.value().getId());
        assertThat(countRefunds()).isEqualTo(1);
    }

    @Test
    @DisplayName("refunding an unknown reservation fails rather than inventing a payment")
    void refundUnknownReservation() {
        assertThatExceptionOfType(PaymentNotFoundException.class)
                .isThrownBy(() -> payments.refund(UUID.randomUUID(), "no such thing"));
    }

    @Test
    @DisplayName("a declined charge cannot be refunded")
    void refundDeclinedPayment() {
        payments.charge(reservationId, 24000, "EUR", true);

        assertThatExceptionOfType(NotRefundableException.class)
                .isThrownBy(() -> payments.refund(reservationId, "nothing was taken"));
        assertThat(countRefunds()).isZero();
    }

    private Integer countPayments() {
        return jdbc.queryForObject("SELECT count(*) FROM payment WHERE reservation_id = ?",
                Integer.class, reservationId);
    }

    private Integer countRefunds() {
        return jdbc.queryForObject("SELECT count(*) FROM refund", Integer.class);
    }
}
