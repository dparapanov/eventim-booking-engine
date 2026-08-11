package io.eventim.booking.domain;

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
