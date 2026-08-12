package io.eventim.booking.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record CheckoutRequestDTO(
        @NotNull UUID reservationId,
        @NotBlank String paymentMethod) {
}
