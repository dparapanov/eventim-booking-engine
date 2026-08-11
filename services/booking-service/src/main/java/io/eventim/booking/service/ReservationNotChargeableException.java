package io.eventim.booking.service;

public class ReservationNotChargeableException extends RuntimeException {

    public ReservationNotChargeableException(String message) {
        super(message);
    }
}
