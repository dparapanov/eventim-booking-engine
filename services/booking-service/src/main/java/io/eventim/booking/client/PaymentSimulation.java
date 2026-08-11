package io.eventim.booking.client;

import lombok.Builder;

@Builder
public record PaymentSimulation(String delayMs, String failure) {

    public static final PaymentSimulation NONE = PaymentSimulation.builder().build();
}
