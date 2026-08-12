package io.eventim.payment.api;

import io.eventim.payment.domain.Payment;
import io.eventim.payment.domain.PaymentStatus;
import java.util.UUID;

public record PaymentResponseDTO(
        UUID paymentId,
        UUID reservationId,
        PaymentStatus status,
        long amountMinor,
        String currency,
        String failureReason) {

    public static PaymentResponseDTO of(Payment payment) {
        return new PaymentResponseDTO(payment.getId(), payment.getReservationId(),
                payment.getStatus(), payment.getAmountMinor(),
                payment.getCurrency(), payment.getFailureReason());
    }
}
