package io.eventim.booking.client;

import lombok.Builder;
import java.util.UUID;

@Builder
public record PaymentOutcomeDTO(
        UUID paymentId,
        UUID reservationId,
        String status,
        long amountMinor,
        String currency,
        String failureReason) {

    public boolean succeeded() {
        return "SUCCEEDED".equals(status);
    }
}
