package io.eventim.payment.api;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record RefundRequestDTO(
        @NotNull UUID reservationId,
        String reason) {
}
