package io.eventim.payment.api;

import io.eventim.payment.domain.Payment;
import io.eventim.payment.domain.PaymentStatus;
import lombok.Builder;
import java.util.UUID;

@Builder
public record PaymentResponseDTO(
        UUID paymentId,
        UUID reservationId,
        PaymentStatus status,
        long amountMinor,
        String currency,
        String failureReason) {

    public static PaymentResponseDTO of(Payment payment) {
        return PaymentResponseDTO.builder()
                .paymentId(payment.getId())
                .reservationId(payment.getReservationId())
                .status(payment.getStatus())
                .amountMinor(payment.getAmountMinor())
                .currency(payment.getCurrency())
                .failureReason(payment.getFailureReason())
                .build();
    }
}
