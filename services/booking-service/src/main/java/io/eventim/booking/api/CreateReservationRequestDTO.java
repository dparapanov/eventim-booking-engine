package io.eventim.booking.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Builder;
import java.util.List;
import java.util.UUID;

@Builder
public record CreateReservationRequestDTO(
        @NotNull UUID eventId,
        @NotEmpty @Size(max = 20) List<UUID> seatIds,
        @NotBlank String customerRef) {
}
