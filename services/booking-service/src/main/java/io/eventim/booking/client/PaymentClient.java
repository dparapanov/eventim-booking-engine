package io.eventim.booking.client;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
@Slf4j
public class PaymentClient {

    private final RestClient http;

    public PaymentClient(
            RestClient.Builder builder,
            @Value("${eventim.booking.payment.base-url}") String baseUrl,
            @Value("${eventim.booking.payment.connect-timeout}") Duration connectTimeout,
            @Value("${eventim.booking.payment.read-timeout}") Duration readTimeout) {
        // Checkout is synchronous, so without a read timeout one hung provider
        // holds a request thread until the container gives up on it.
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectTimeout);
        factory.setReadTimeout(readTimeout);
        this.http = builder.baseUrl(baseUrl).requestFactory(factory).build();
    }

    public PaymentOutcomeDTO charge(UUID reservationId, long amountMinor, String currency,
                                    PaymentSimulation simulation) {
        try {
            return http.post()
                    .uri("/v1/payments")
                    .headers(headers -> {
                        // Passed through so a slow or failing provider can be
                        // reproduced from a single checkout call.
                        if (simulation.delayMs() != null) {
                            headers.add("X-Simulate-Delay-Ms", simulation.delayMs());
                        }
                        if (simulation.failure() != null) {
                            headers.add("X-Simulate-Failure", simulation.failure());
                        }
                    })
                    .body(Map.of("reservationId", reservationId,
                            "amountMinor", amountMinor,
                            "currency", currency))
                    .retrieve()
                    .body(PaymentOutcomeDTO.class);
        } catch (RestClientException failed) {
            // The outcome is unknown, not failed: the charge may well have been
            // taken. This line is the only trace of it until the reconciler runs.
            log.warn("Charge for reservation {} did not complete: {}",
                    reservationId, failed.getMessage());
            throw new PaymentProviderException(
                    "Charge for reservation " + reservationId + " did not complete", failed);
        }
    }

    public void refund(UUID reservationId, String reason) {
        try {
            http.post()
                    .uri("/v1/refunds")
                    .body(Map.of("reservationId", reservationId, "reason", reason))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException failed) {
            log.warn("Refund for reservation {} did not complete: {}",
                    reservationId, failed.getMessage());
            throw new PaymentProviderException(
                    "Refund for reservation " + reservationId + " did not complete", failed);
        }
    }
}
