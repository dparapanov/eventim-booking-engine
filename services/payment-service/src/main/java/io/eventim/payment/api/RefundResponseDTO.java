package io.eventim.payment.api;

import io.eventim.payment.domain.Refund;
import lombok.Builder;
import java.util.UUID;

@Builder
public record RefundResponseDTO(
        UUID refundId,
        UUID paymentId,
        long amountMinor,
        String reason) {

    public static RefundResponseDTO of(Refund refund) {
        return RefundResponseDTO.builder()
                .refundId(refund.getId())
                .paymentId(refund.getPaymentId())
                .amountMinor(refund.getAmountMinor())
                .reason(refund.getReason())
                .build();
    }
}
