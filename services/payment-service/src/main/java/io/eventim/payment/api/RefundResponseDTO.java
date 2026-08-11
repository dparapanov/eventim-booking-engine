package io.eventim.payment.api;

import io.eventim.payment.domain.Refund;
import java.util.UUID;

public record RefundResponseDTO(
        UUID refundId,
        UUID paymentId,
        long amountMinor,
        String reason) {

    public static RefundResponseDTO of(Refund refund) {
        return new RefundResponseDTO(refund.getId(), refund.getPaymentId(),
                refund.getAmountMinor(), refund.getReason());
    }
}
