package io.eventim.booking.api;

import io.eventim.booking.domain.Seat;
import io.eventim.booking.domain.SeatStatus;
import java.time.Instant;
import java.util.UUID;

/**
 * A seat as the API reports it.
 *
 * <p>{@code status} is the <em>effective</em> status, not the stored one: a seat
 * whose hold has lapsed reports AVAILABLE even though its row still says HELD.
 * Anything else would have the availability endpoint disagree with what a
 * reservation request would actually accept.
 */
public record SeatView(
        UUID id,
        String section,
        String rowLabel,
        int number,
        long priceMinor,
        String currency,
        SeatStatus status,
        Instant heldUntil) {

    public static SeatView of(Seat seat, Instant now) {
        boolean lapsed = seat.isClaimableAt(now);
        SeatStatus effective = lapsed ? SeatStatus.AVAILABLE : seat.getStatus();
        Instant heldUntil = effective == SeatStatus.HELD ? seat.getHeldUntil() : null;
        return new SeatView(seat.getId(), seat.getSection(), seat.getRowLabel(),
                seat.getNumber(), seat.getPriceMinor(), seat.getCurrency(),
                effective, heldUntil);
    }
}
