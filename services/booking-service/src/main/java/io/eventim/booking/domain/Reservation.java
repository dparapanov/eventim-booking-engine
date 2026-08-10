package io.eventim.booking.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * A customer's claim over one or more seats.
 *
 * <p>Distinct from the seats themselves: the reservation carries the payment
 * lifecycle, the seats carry ownership. A reservation in PAYMENT_PENDING is also
 * the durable record that a payment is in flight, which is what lets the
 * reconciler find and finish interrupted work — no outbox table required.
 */
@Entity
@Table(name = "reservation")
public class Reservation {

    @Id
    private UUID id;

    @Column(name = "event_id", nullable = false)
    private UUID eventId;

    @Column(name = "customer_ref", nullable = false)
    private String customerRef;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ReservationStatus status;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "payment_id")
    private String paymentId;

    @Column(name = "payment_attempts", nullable = false)
    private int paymentAttempts;

    @Column(name = "last_attempt_at")
    private Instant lastAttemptAt;

    @Column(name = "failure_reason")
    private String failureReason;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    protected Reservation() {
        // for JPA
    }

    public Reservation(UUID id, UUID eventId, String customerRef, Instant expiresAt) {
        this.id = id;
        this.eventId = eventId;
        this.customerRef = customerRef;
        this.status = ReservationStatus.HELD;
        this.expiresAt = expiresAt;
        this.paymentAttempts = 0;
        this.updatedAt = Instant.now();
    }

    public void setExpiresAt(Instant expiresAt) {
        this.expiresAt = expiresAt;
        this.updatedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public UUID getEventId() {
        return eventId;
    }

    public String getCustomerRef() {
        return customerRef;
    }

    public ReservationStatus getStatus() {
        return status;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public String getPaymentId() {
        return paymentId;
    }

    public int getPaymentAttempts() {
        return paymentAttempts;
    }

    public Instant getLastAttemptAt() {
        return lastAttemptAt;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
