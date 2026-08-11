package io.eventim.payment.service;

import java.util.UUID;

public class PaymentNotFoundException extends RuntimeException {

    public PaymentNotFoundException(UUID reservationId) {
        super("No payment recorded for reservation " + reservationId);
    }
}
