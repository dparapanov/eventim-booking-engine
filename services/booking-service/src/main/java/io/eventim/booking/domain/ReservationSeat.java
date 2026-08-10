package io.eventim.booking.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

/** Line item: which seats a reservation covers, at the price agreed when held. */
@Entity
@Table(name = "reservation_seat")
public class ReservationSeat {

    @EmbeddedId
    private Id id;

    @Column(name = "price_minor", nullable = false)
    private long priceMinor;

    protected ReservationSeat() {
        // for JPA
    }

    public ReservationSeat(UUID reservationId, UUID seatId, long priceMinor) {
        this.id = new Id(reservationId, seatId);
        this.priceMinor = priceMinor;
    }

    public UUID getReservationId() {
        return id.getReservationId();
    }

    public UUID getSeatId() {
        return id.getSeatId();
    }

    public long getPriceMinor() {
        return priceMinor;
    }

    @Embeddable
    public static class Id implements Serializable {

        @Column(name = "reservation_id", nullable = false)
        private UUID reservationId;

        @Column(name = "seat_id", nullable = false)
        private UUID seatId;

        protected Id() {
            // for JPA
        }

        Id(UUID reservationId, UUID seatId) {
            this.reservationId = reservationId;
            this.seatId = seatId;
        }

        UUID getReservationId() {
            return reservationId;
        }

        UUID getSeatId() {
            return seatId;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof Id that)) {
                return false;
            }
            return Objects.equals(reservationId, that.reservationId)
                    && Objects.equals(seatId, that.seatId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(reservationId, seatId);
        }
    }
}
