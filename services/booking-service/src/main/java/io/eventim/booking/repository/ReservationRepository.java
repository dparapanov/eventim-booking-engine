package io.eventim.booking.repository;

import io.eventim.booking.domain.Reservation;
import java.time.Instant;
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

    @Query(value = """
            SELECT id FROM reservation
             WHERE status IN ('PAYMENT_PENDING', 'REFUND_PENDING')
               AND last_attempt_at < :olderThan
             ORDER BY last_attempt_at
             LIMIT :limit
            """, nativeQuery = true)
    List<UUID> findStuck(@Param("olderThan") Instant olderThan,
                                  @Param("limit") int limit);
}
