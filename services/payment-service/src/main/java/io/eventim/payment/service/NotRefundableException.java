package io.eventim.payment.service;

import java.util.UUID;

public class NotRefundableException extends RuntimeException {

    public NotRefundableException(UUID reservationId) {
        super("Payment for reservation " + reservationId
                + " was declined, so there is nothing to refund");
    }
}
