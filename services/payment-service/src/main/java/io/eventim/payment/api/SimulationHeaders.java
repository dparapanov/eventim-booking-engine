package io.eventim.payment.api;

public final class SimulationHeaders {

    public static final String DELAY_MS = "X-Simulate-Delay-Ms";
    public static final String FAILURE = "X-Simulate-Failure";

    public static final String FAILURE_DECLINE = "decline";

    public static final String FAILURE_ERROR = "error";

    private SimulationHeaders() {
    }
}
