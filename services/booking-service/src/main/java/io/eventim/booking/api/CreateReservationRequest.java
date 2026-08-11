package io.eventim.booking.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

public record CreateReservationRequest(
        @NotNull UUID eventId,
        // Bounded so a single request cannot try to hold a whole arena.
        @NotEmpty @Size(max = 20) List<UUID> seatIds,
        @NotBlank String customerRef) {
}
