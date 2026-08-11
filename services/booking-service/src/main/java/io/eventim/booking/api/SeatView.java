package io.eventim.booking.api;

import io.eventim.booking.domain.Seat;
import io.eventim.booking.domain.SeatStatus;
import java.time.Instant;
import java.util.UUID;

public record SeatView(
        UUID id,
        String section,
        String rowLabel,
        int number,
        long priceMinor,
        String currency,
        SeatStatus status,
        Instant heldUntil) {

    /**
     * Reports the effective status, not the stored one: a seat whose hold has
     * lapsed reads AVAILABLE even though its row still says HELD. Anything else
     * would have this endpoint disagree with what a reservation would accept.
     */
    public static SeatView of(Seat seat, Instant now) {
        boolean lapsed = seat.isClaimableAt(now);
        SeatStatus effective = lapsed ? SeatStatus.AVAILABLE : seat.getStatus();
        Instant heldUntil = effective == SeatStatus.HELD ? seat.getHeldUntil() : null;
        return new SeatView(seat.getId(), seat.getSection(), seat.getRowLabel(),
                seat.getNumber(), seat.getPriceMinor(), seat.getCurrency(),
                effective, heldUntil);
    }
}
