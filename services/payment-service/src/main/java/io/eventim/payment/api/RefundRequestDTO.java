package io.eventim.payment.api;

import jakarta.validation.constraints.NotNull;
import lombok.Builder;
import java.util.UUID;

@Builder
public record RefundRequestDTO(
        @NotNull UUID reservationId,
        String reason) {
}
