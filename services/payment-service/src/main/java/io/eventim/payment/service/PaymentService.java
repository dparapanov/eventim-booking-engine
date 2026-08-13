package io.eventim.payment.service;

import io.eventim.payment.domain.Payment;
import io.eventim.payment.domain.PaymentStatus;
import io.eventim.payment.domain.Refund;
import io.eventim.payment.repository.PaymentRepository;
import io.eventim.payment.repository.RefundRepository;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Slf4j
@RequiredArgsConstructor
public class PaymentService {

    private final PaymentRepository payments;
    private final RefundRepository refunds;

    @Transactional
    public Recorded<Payment> charge(UUID reservationId, long amountMinor,
                                    String currency, boolean decline) {
        PaymentStatus status = decline ? PaymentStatus.DECLINED : PaymentStatus.SUCCEEDED;
        String failureReason = decline ? "Simulated decline" : null;

        int inserted = payments.insertIfAbsent(UUID.randomUUID(), reservationId,
                amountMinor, currency, status.name(), failureReason);

        Payment stored = payments.findByReservationId(reservationId)
                .orElseThrow(() -> new IllegalStateException(
                        "payment vanished after insert for reservation " + reservationId));
        log.info("Charge for reservation {} {} as {}", reservationId,
                inserted == 1 ? "recorded" : "replayed", stored.getStatus());
        return new Recorded<>(stored, inserted == 1);
    }

    @Transactional
    public Recorded<Refund> refund(UUID reservationId, String reason) {
        Payment payment = payments.findByReservationId(reservationId)
                .orElseThrow(() -> new PaymentNotFoundException(reservationId));
        if (payment.getStatus() != PaymentStatus.SUCCEEDED) {
            throw new NotRefundableException(reservationId);
        }

        int inserted = refunds.insertIfAbsent(UUID.randomUUID(), payment.getId(),
                payment.getAmountMinor(), reason);

        Refund stored = refunds.findByPaymentId(payment.getId())
                .orElseThrow(() -> new IllegalStateException(
                        "refund vanished after insert for payment " + payment.getId()));
        log.info("Refund for reservation {} {}", reservationId,
                inserted == 1 ? "recorded" : "replayed");
        return new Recorded<>(stored, inserted == 1);
    }
}
