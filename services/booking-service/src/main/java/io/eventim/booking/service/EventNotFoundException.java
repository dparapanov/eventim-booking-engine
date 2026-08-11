package io.eventim.booking.service;

import java.util.UUID;

public class EventNotFoundException extends RuntimeException {

    public EventNotFoundException(UUID eventId) {
        super("no event with id " + eventId);
    }
}
