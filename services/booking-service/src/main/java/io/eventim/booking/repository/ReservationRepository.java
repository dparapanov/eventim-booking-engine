package io.eventim.booking.repository;

import io.eventim.booking.domain.Reservation;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ReservationRepository extends JpaRepository<Reservation, UUID> {

    @Modifying(clearAutomatically = true)
    @Query(value = """
            UPDATE reservation
               SET status           = 'PAYMENT_PENDING',
                   payment_attempts = payment_attempts + 1,
                   last_attempt_at  = now(),
                   updated_at       = now()
             WHERE id = :reservationId
               AND status = 'HELD'
               AND expires_at >= now()
            """, nativeQuery = true)
    int claimForCheckout(@Param("reservationId") UUID reservationId);

    @Modifying(clearAutomatically = true)
    @Query(value = """
            UPDATE reservation
               SET payment_attempts = payment_attempts + 1,
                   last_attempt_at  = now(),
                   updated_at       = now()
             WHERE id = :reservationId
               AND status IN ('PAYMENT_PENDING', 'REFUND_PENDING')
               AND last_attempt_at < now() - make_interval(secs => :graceSeconds)
            """, nativeQuery = true)
    int claimForReconcile(@Param("reservationId") UUID reservationId,
                          @Param("graceSeconds") long graceSeconds);

    @Modifying(clearAutomatically = true)
    @Query(value = """
            UPDATE reservation
               SET status = 'CONFIRMED', payment_id = :paymentId, updated_at = now()
             WHERE id = :reservationId
               AND status = 'PAYMENT_PENDING'
            """, nativeQuery = true)
    int confirm(@Param("reservationId") UUID reservationId,
                @Param("paymentId") String paymentId);

    @Modifying(clearAutomatically = true)
    @Query(value = """
            UPDATE reservation
               SET status = 'FAILED', failure_reason = :reason, updated_at = now()
             WHERE id = :reservationId
               AND status = 'PAYMENT_PENDING'
            """, nativeQuery = true)
    int markFailed(@Param("reservationId") UUID reservationId,
                   @Param("reason") String reason);

    @Modifying(clearAutomatically = true)
    @Query(value = """
            UPDATE reservation
               SET status = 'REFUND_PENDING', payment_id = :paymentId, updated_at = now()
             WHERE id = :reservationId
               AND status = 'PAYMENT_PENDING'
            """, nativeQuery = true)
    int beginRefund(@Param("reservationId") UUID reservationId,
                    @Param("paymentId") String paymentId);

    @Modifying(clearAutomatically = true)
    @Query(value = """
            UPDATE reservation
               SET status = 'REFUNDED', failure_reason = :reason, updated_at = now()
             WHERE id = :reservationId
               AND status = 'REFUND_PENDING'
            """, nativeQuery = true)
    int markRefunded(@Param("reservationId") UUID reservationId,
                     @Param("reason") String reason);

    @Modifying(clearAutomatically = true)
    @Query(value = """
            UPDATE reservation
               SET status = 'NEEDS_ATTENTION', failure_reason = :reason, updated_at = now()
             WHERE id = :reservationId
               AND status IN ('PAYMENT_PENDING', 'REFUND_PENDING')
            """, nativeQuery = true)
    int abandon(@Param("reservationId") UUID reservationId,
                @Param("reason") String reason);

    @Query(value = """
            SELECT id FROM reservation
             WHERE status IN ('PAYMENT_PENDING', 'REFUND_PENDING')
               AND last_attempt_at < now() - make_interval(secs => :graceSeconds)
             ORDER BY last_attempt_at
             LIMIT :limit
            """, nativeQuery = true)
    List<UUID> findStuck(@Param("graceSeconds") long graceSeconds, @Param("limit") int limit);
}
