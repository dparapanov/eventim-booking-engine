package io.eventim.booking.service;

import java.util.UUID;

public class SeatsLostException extends RuntimeException {

    public SeatsLostException(UUID reservationId) {
        super("The hold on reservation " + reservationId + " expired while the payment was in "
                + "flight, so the seats could not be booked. The charge has been refunded.");
    }
}
