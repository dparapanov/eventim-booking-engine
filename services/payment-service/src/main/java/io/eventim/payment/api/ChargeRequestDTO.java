package io.eventim.payment.api;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import lombok.Builder;
import java.util.UUID;

@Builder
public record ChargeRequestDTO(
        @NotNull UUID reservationId,
        @Positive long amountMinor,
        @NotNull @Pattern(regexp = "[A-Z]{3}") String currency) {
}
