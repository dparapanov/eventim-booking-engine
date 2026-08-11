package io.eventim.booking.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Builder;
import java.util.UUID;

@Builder
public record CheckoutRequestDTO(
        @NotNull UUID reservationId,
        @NotBlank String paymentMethod) {
}
