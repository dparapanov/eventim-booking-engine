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
    private final int claimed;

    public SeatsUnavailableException(List<UUID> requestedSeatIds, int claimed) {
        super("claimed %d of %d requested seats".formatted(claimed, requestedSeatIds.size()));
        this.requestedSeatIds = List.copyOf(requestedSeatIds);
        this.claimed = claimed;
    }

    public List<UUID> getRequestedSeatIds() {
        return requestedSeatIds;
    }

    public int getClaimed() {
        return claimed;
    }
}
