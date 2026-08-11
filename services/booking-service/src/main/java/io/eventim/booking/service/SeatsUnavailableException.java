package io.eventim.booking.service;

import java.util.List;
import java.util.UUID;

public class SeatsUnavailableException extends RuntimeException {

    private final List<UUID> requestedSeatIds;
    private final List<UUID> unavailableSeatIds;

    public SeatsUnavailableException(List<UUID> requestedSeatIds, List<UUID> unavailableSeatIds) {
        super("%d of %d requested seats are unavailable"
                .formatted(unavailableSeatIds.size(), requestedSeatIds.size()));
        this.requestedSeatIds = List.copyOf(requestedSeatIds);
        this.unavailableSeatIds = List.copyOf(unavailableSeatIds);
    }

    public List<UUID> getRequestedSeatIds() {
        return requestedSeatIds;
    }

    /** Empty if a requested id does not belong to the event at all. */
    public List<UUID> getUnavailableSeatIds() {
        return unavailableSeatIds;
    }
}
