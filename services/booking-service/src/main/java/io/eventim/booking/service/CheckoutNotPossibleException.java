package io.eventim.booking.service;

import io.eventim.booking.domain.ReservationStatus;
import java.util.UUID;

public class CheckoutNotPossibleException extends RuntimeException {

    public CheckoutNotPossibleException(UUID reservationId, ReservationStatus status) {
        super("Reservation " + reservationId + " cannot be checked out while it is " + status);
    }

    public CheckoutNotPossibleException(UUID reservationId) {
        super("The hold on reservation " + reservationId + " has expired");
    }
}
