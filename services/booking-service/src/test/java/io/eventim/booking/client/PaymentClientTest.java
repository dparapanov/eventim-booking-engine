package io.eventim.booking.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.net.ServerSocket;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

class PaymentClientTest {

    @Test
    @DisplayName("a provider that accepts the connection but never answers fails fast")
    void readTimeoutIsEnforced() throws Exception {
        try (ServerSocket silentProvider = new ServerSocket(0)) {
            Thread accepting = Thread.ofVirtual().start(() -> {
                try (var ignored = silentProvider.accept()) {
                    Thread.sleep(Duration.ofMinutes(1));
                } catch (Exception stopped) {
                    Thread.currentThread().interrupt();
                }
            });

            PaymentClient client = new PaymentClient(
                    RestClient.builder(),
                    "http://localhost:" + silentProvider.getLocalPort(),
                    Duration.ofSeconds(1),
                    Duration.ofMillis(300));

            long startedAt = System.nanoTime();
            assertThatExceptionOfType(PaymentProviderException.class).isThrownBy(() ->
                    client.charge(UUID.randomUUID(), 1000, "EUR", PaymentSimulation.NONE));

            // Without a read timeout this would sit here for the full minute.
            assertThat(Duration.ofNanos(System.nanoTime() - startedAt))
                    .isLessThan(Duration.ofSeconds(5));
            accepting.interrupt();
        }
    }
}
