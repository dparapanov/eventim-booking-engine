package io.eventim.booking.service;

import java.util.UUID;

public class ReservationNotFoundException extends RuntimeException {

    public ReservationNotFoundException(UUID reservationId) {
        super("no reservation with id " + reservationId);
    }
}
