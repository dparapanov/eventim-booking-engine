package io.eventim.booking.service;

import java.util.List;
import java.util.UUID;

/**
 * Thrown when not every requested seat could be claimed.
 *
 * <p>Reservations are all-or-nothing, so this rolls the whole attempt back: a
 * customer asking for three seats together does not want two of them.
 */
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

    /**
     * The seats that blocked the request. May be empty if a requested id does not
     * belong to the event at all, which fails the same way.
     */
    public List<UUID> getUnavailableSeatIds() {
        return unavailableSeatIds;
    }
}
