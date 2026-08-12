package io.eventim.booking.client;

public record PaymentSimulation(String delayMs, String failure) {

    public static final PaymentSimulation NONE = new PaymentSimulation(null, null);
}
