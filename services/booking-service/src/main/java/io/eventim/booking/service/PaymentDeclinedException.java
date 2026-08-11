package io.eventim.booking.service;

import java.util.UUID;

public class PaymentDeclinedException extends RuntimeException {

    public PaymentDeclinedException(UUID reservationId, String reason) {
        super("Payment for reservation " + reservationId + " was declined"
                + (reason == null ? "" : ": " + reason));
    }
}
