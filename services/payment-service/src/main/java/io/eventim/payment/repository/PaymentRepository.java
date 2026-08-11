package io.eventim.payment.repository;

import io.eventim.payment.domain.Payment;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PaymentRepository extends JpaRepository<Payment, UUID> {

    Optional<Payment> findByReservationId(UUID reservationId);

    @Modifying(clearAutomatically = true)
    @Query(value = """
            INSERT INTO payment (id, reservation_id, amount_minor, currency,
                                 status, failure_reason)
            VALUES (:id, :reservationId, :amountMinor, :currency,
                    :status, :failureReason)
            ON CONFLICT (reservation_id) DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(@Param("id") UUID id,
                       @Param("reservationId") UUID reservationId,
                       @Param("amountMinor") long amountMinor,
                       @Param("currency") String currency,
                       @Param("status") String status,
                       @Param("failureReason") String failureReason);
}
