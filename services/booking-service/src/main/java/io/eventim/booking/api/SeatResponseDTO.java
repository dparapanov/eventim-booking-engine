package io.eventim.booking.api;

import io.eventim.booking.domain.Seat;
import io.eventim.booking.domain.SeatStatus;
import lombok.Builder;
import java.time.Instant;
import java.util.UUID;

@Builder
public record SeatResponseDTO(
        UUID id,
        String section,
        String rowLabel,
        int number,
        long priceMinor,
        String currency,
        SeatStatus status,
        Instant heldUntil) {

    public static SeatResponseDTO of(Seat seat, Instant now) {
        boolean lapsed = seat.isClaimableAt(now);
        SeatStatus effective = lapsed ? SeatStatus.AVAILABLE : seat.getStatus();
        Instant heldUntil = effective == SeatStatus.HELD ? seat.getHeldUntil() : null;
        return SeatResponseDTO.builder()
                .id(seat.getId())
                .section(seat.getSection())
                .rowLabel(seat.getRowLabel())
                .number(seat.getNumber())
                .priceMinor(seat.getPriceMinor())
                .currency(seat.getCurrency())
                .status(effective)
                .heldUntil(heldUntil)
                .build();
    }
}
