package io.eventim.payment.repository;

import io.eventim.payment.domain.Refund;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RefundRepository extends JpaRepository<Refund, UUID> {

    Optional<Refund> findByPaymentId(UUID paymentId);

    @Modifying(clearAutomatically = true)
    @Query(value = """
            INSERT INTO refund (id, payment_id, amount_minor, reason)
            VALUES (:id, :paymentId, :amountMinor, :reason)
            ON CONFLICT (payment_id) DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(@Param("id") UUID id,
                       @Param("paymentId") UUID paymentId,
                       @Param("amountMinor") long amountMinor,
                       @Param("reason") String reason);
}
