package io.eventim.booking.domain;

/**
 * Lifecycle of a customer's claim over one or more seats.
 *
 * <pre>
 * HELD ──► PAYMENT_PENDING ──► CONFIRMED
 *   │             ├──► FAILED            (seats released)
 *   │             └──► REFUND_PENDING ──► REFUNDED
 *   └──► EXPIRED
 * </pre>
 *
 * NEEDS_ATTENTION is where the reconciler gives up after repeated failures,
 * rather than retrying forever.
 */
public enum ReservationStatus {
    HELD,
    PAYMENT_PENDING,
    CONFIRMED,
    FAILED,
    REFUND_PENDING,
    REFUNDED,
    EXPIRED,
    NEEDS_ATTENTION
}
