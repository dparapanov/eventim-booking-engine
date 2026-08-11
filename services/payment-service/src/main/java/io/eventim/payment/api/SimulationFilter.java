package io.eventim.payment.api;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class SimulationFilter extends OncePerRequestFilter {

    private final Duration maxDelay;

    // Written out rather than generated: Spring resolves @Value from constructor
    // parameters, and Lombok would leave the annotation behind on the field.
    public SimulationFilter(@Value("${eventim.payment.max-simulated-delay}") Duration maxDelay) {
        this.maxDelay = maxDelay;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        if (SimulationHeaders.FAILURE_ERROR
                .equalsIgnoreCase(request.getHeader(SimulationHeaders.FAILURE))) {
            response.sendError(HttpStatus.SERVICE_UNAVAILABLE.value(),
                    "Simulated payment provider outage");
            return;
        }

        String delay = request.getHeader(SimulationHeaders.DELAY_MS);
        if (delay != null && !delay.isBlank()) {
            try {
                sleep(Math.clamp(Long.parseLong(delay.trim()), 0, maxDelay.toMillis()));
            } catch (NumberFormatException malformed) {
                response.sendError(HttpStatus.BAD_REQUEST.value(),
                        SimulationHeaders.DELAY_MS + " must be a whole number of milliseconds");
                return;
            }
        }

        chain.doFilter(request, response);
    }

    private void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
