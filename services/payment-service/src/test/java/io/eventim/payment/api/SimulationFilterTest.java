package io.eventim.payment.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/**
 * Plain unit test on purpose: asserting the cap through a running application
 * would mean actually sleeping for it.
 */
class SimulationFilterTest {

    private final SimulationFilter filter = new SimulationFilter(Duration.ofMillis(150));

    @Test
    @DisplayName("a delay beyond the cap is clamped to it")
    void clampsExcessiveDelay() throws Exception {
        MockHttpServletRequest request = post();
        request.addHeader(SimulationHeaders.DELAY_MS, "3600000");
        MockFilterChain chain = new MockFilterChain();

        long start = System.nanoTime();
        filter.doFilter(request, new MockHttpServletResponse(), chain);
        long elapsedMillis = (System.nanoTime() - start) / 1_000_000;

        // An hour was asked for; the cap is 150ms.
        assertThat(elapsedMillis).isLessThan(5_000);
        assertThat(chain.getRequest()).isNotNull();
    }

    @Test
    @DisplayName("a negative delay is treated as no delay")
    void clampsNegativeDelay() throws Exception {
        MockHttpServletRequest request = post();
        request.addHeader(SimulationHeaders.DELAY_MS, "-5000");
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, new MockHttpServletResponse(), chain);

        assertThat(chain.getRequest()).isNotNull();
    }

    @Test
    @DisplayName("the error header stops the request reaching the chain")
    void errorHeaderShortCircuits() throws Exception {
        MockHttpServletRequest request = post();
        request.addHeader(SimulationHeaders.FAILURE, SimulationHeaders.FAILURE_ERROR);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(chain.getRequest()).isNull();
    }

    private MockHttpServletRequest post() {
        return new MockHttpServletRequest("POST", "/v1/payments");
    }
}
