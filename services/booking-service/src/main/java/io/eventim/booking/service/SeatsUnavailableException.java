package io.eventim.booking.service;

import java.util.List;
import java.util.UUID;

public class SeatsUnavailableException extends RuntimeException {

    private final List<UUID> requestedSeatIds;

    public SeatsUnavailableException(List<UUID> requestedSeatIds) {
        super("%d requested seats could not all be held".formatted(requestedSeatIds.size()));
        this.requestedSeatIds = List.copyOf(requestedSeatIds);
    }

    public List<UUID> getRequestedSeatIds() {
        return requestedSeatIds;
    }
}
