package io.eventim.booking.domain;

/**
 * A seat is AVAILABLE, HELD by a reservation until a deadline, or BOOKED.
 *
 * <p>HELD is not the same as "unavailable": a hold whose {@code held_until} has
 * passed is treated as claimable again by the acquisition query, without anything
 * having written to the row. Expiry is a predicate, not an event.
 */
public enum SeatStatus {
    AVAILABLE,
    HELD,
    BOOKED
}
