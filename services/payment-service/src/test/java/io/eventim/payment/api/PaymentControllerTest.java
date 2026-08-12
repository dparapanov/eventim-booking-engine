package io.eventim.payment.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.eventim.payment.TestcontainersConfiguration;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

@Import(TestcontainersConfiguration.class)
@AutoConfigureMockMvc
@SpringBootTest
class PaymentControllerTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID reservationId;

    @BeforeEach
    void reset() {
        jdbc.update("DELETE FROM refund");
        jdbc.update("DELETE FROM payment");
        reservationId = UUID.randomUUID();
    }

    @Test
    @DisplayName("first charge is 201, replay is 200 with the same payment id")
    void chargeThenReplay() throws Exception {
        String body = charge().andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.amountMinor").value(24000))
                .andReturn().getResponse().getContentAsString();
        String paymentId = json.readTree(body).get("paymentId").asString();

        charge().andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentId").value(paymentId));
    }

    @Test
    @DisplayName("the decline header records a declined payment, not an HTTP error")
    void declineHeader() throws Exception {
        mvc.perform(post("/v1/payments")
                        .header(SimulationHeaders.FAILURE, SimulationHeaders.FAILURE_DECLINE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(chargeBody()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("DECLINED"))
                .andExpect(jsonPath("$.failureReason").isNotEmpty());
    }

    @Test
    @DisplayName("the error header fails the request before anything is recorded")
    void errorHeader() throws Exception {
        mvc.perform(post("/v1/payments")
                        .header(SimulationHeaders.FAILURE, SimulationHeaders.FAILURE_ERROR)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(chargeBody()))
                .andExpect(status().isServiceUnavailable());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM payment", Integer.class)).isZero();
    }

    @Test
    @DisplayName("the delay header actually delays the response")
    void delayHeader() throws Exception {
        long start = System.nanoTime();
        mvc.perform(post("/v1/payments")
                        .header(SimulationHeaders.DELAY_MS, "300")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(chargeBody()))
                .andExpect(status().isCreated());

        assertThat(System.nanoTime() - start).isGreaterThan(300_000_000L);
    }

    @Test
    @DisplayName("a malformed delay header is rejected")
    void malformedDelayHeader() throws Exception {
        mvc.perform(post("/v1/payments")
                        .header(SimulationHeaders.DELAY_MS, "soon")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(chargeBody()))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("refund is 201 then 200, and returns the charged amount")
    void refundThenReplay() throws Exception {
        charge().andExpect(status().isCreated());

        mvc.perform(post("/v1/refunds")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reservationId":"%s","reason":"seats lost"}"""
                                .formatted(reservationId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.amountMinor").value(24000));

        mvc.perform(post("/v1/refunds")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reservationId":"%s"}""".formatted(reservationId)))
                .andExpect(status().isOk());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM refund", Integer.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("refunding an unknown reservation is a 404 problem document")
    void refundUnknown() throws Exception {
        mvc.perform(post("/v1/refunds")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reservationId":"%s"}""".formatted(UUID.randomUUID())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Payment not found"));
    }

    @Test
    @DisplayName("refunding a declined charge is a 409")
    void refundDeclined() throws Exception {
        mvc.perform(post("/v1/payments")
                        .header(SimulationHeaders.FAILURE, SimulationHeaders.FAILURE_DECLINE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(chargeBody()))
                .andExpect(status().isCreated());

        mvc.perform(post("/v1/refunds")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reservationId":"%s"}""".formatted(reservationId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Nothing to refund"));
    }

    @Test
    @DisplayName("rejects a charge with no amount")
    void rejectsZeroAmount() throws Exception {
        mvc.perform(post("/v1/payments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reservationId":"%s","amountMinor":0,"currency":"EUR"}"""
                                .formatted(reservationId)))
                .andExpect(status().isBadRequest());
    }

    private org.springframework.test.web.servlet.ResultActions charge() throws Exception {
        return mvc.perform(post("/v1/payments")
                .contentType(MediaType.APPLICATION_JSON)
                .content(chargeBody()));
    }

    private String chargeBody() {
        return """
                {"reservationId":"%s","amountMinor":24000,"currency":"EUR"}"""
                .formatted(reservationId);
    }
}
