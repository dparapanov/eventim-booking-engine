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
 * A physical position in an event.
 *
 * <p>{@code heldBy} is deliberately a plain column rather than a JPA association:
 * seats are claimed by a single conditional UPDATE, never by loading an object
 * graph and mutating it. Mapping it as a relationship would invite exactly the
 * read-then-write pattern the design exists to avoid.
 */
@Entity
@Table(name = "seat")
public class Seat {

    @Id
    private UUID id;

    @Column(name = "event_id", nullable = false)
    private UUID eventId;

    @Column(nullable = false)
    private String section;

    @Column(name = "row_label", nullable = false)
    private String rowLabel;

    @Column(name = "number", nullable = false)
    private int number;

    @Column(name = "price_minor", nullable = false)
    private long priceMinor;

    @Column(nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private SeatStatus status;

    @Column(name = "held_by")
    private UUID heldBy;

    @Column(name = "held_until")
    private Instant heldUntil;

    protected Seat() {
        // for JPA
    }

    public Seat(UUID id, UUID eventId, String section, String rowLabel, int number,
                long priceMinor, String currency) {
        this.id = id;
        this.eventId = eventId;
        this.section = section;
        this.rowLabel = rowLabel;
        this.number = number;
        this.priceMinor = priceMinor;
        this.currency = currency;
        this.status = SeatStatus.AVAILABLE;
    }

    /**
     * Whether this seat could be claimed at the given moment. Mirrors the SQL
     * predicate used by the acquisition query — a lapsed hold counts as free.
     */
    public boolean isClaimableAt(Instant when) {
        return status == SeatStatus.AVAILABLE
                || (status == SeatStatus.HELD && heldUntil != null && heldUntil.isBefore(when));
    }

    public UUID getId() {
        return id;
    }

    public UUID getEventId() {
        return eventId;
    }

    public String getSection() {
        return section;
    }

    public String getRowLabel() {
        return rowLabel;
    }

    public int getNumber() {
        return number;
    }

    public long getPriceMinor() {
        return priceMinor;
    }

    public String getCurrency() {
        return currency;
    }

    public SeatStatus getStatus() {
        return status;
    }

    public UUID getHeldBy() {
        return heldBy;
    }

    public Instant getHeldUntil() {
        return heldUntil;
    }
}
