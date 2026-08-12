package io.eventim.booking.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import io.eventim.booking.TestcontainersConfiguration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

@Import(TestcontainersConfiguration.class)
@AutoConfigureMockMvc
@SpringBootTest
class BookingControllerTest {

    private static final UUID DEMO_EVENT = UUID.fromString("11111111-1111-1111-1111-111111111111");

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void resetInventory() {
        // Other tests wipe the demo data; put the seats back the way the migration
        // left them so these assertions do not depend on execution order.
        jdbc.update("DELETE FROM reservation_seat");
        jdbc.update("UPDATE seat SET status = 'AVAILABLE', held_by = NULL, held_until = NULL");
        jdbc.update("DELETE FROM reservation");
        if (Integer.valueOf(0).equals(jdbc.queryForObject(
                "SELECT count(*) FROM event WHERE id = ?", Integer.class, DEMO_EVENT))) {
            jdbc.update("INSERT INTO event (id, name, venue, starts_at) "
                    + "VALUES (?, 'Eventim Demo Show', 'Demo Arena', now() + interval '30 days')",
                    DEMO_EVENT);
        }
        if (Integer.valueOf(0).equals(jdbc.queryForObject(
                "SELECT count(*) FROM seat WHERE event_id = ?", Integer.class, DEMO_EVENT))) {
            jdbc.update("""
                    INSERT INTO seat (id, event_id, section, row_label, number,
                                      price_minor, currency, status)
                    SELECT gen_random_uuid(), ?, s.section, r.row_label, n.number,
                           s.price_minor, 'EUR', 'AVAILABLE'
                      FROM (VALUES ('A', 12000::bigint), ('B', 8000::bigint))
                             AS s(section, price_minor)
                     CROSS JOIN (VALUES ('1'), ('2')) AS r(row_label)
                     CROSS JOIN generate_series(1, 10) AS n(number)
                    """, DEMO_EVENT);
        }
    }

    @Test
    @DisplayName("lists demo inventory in seat-map order")
    void listsSeats() throws Exception {
        String body = mvc.perform(get("/v1/events/{id}/seats", DEMO_EVENT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(40)))
                .andExpect(jsonPath("$[0].status").value("AVAILABLE"))
                .andReturn().getResponse().getContentAsString();

        JsonNode seats = json.readTree(body);
        // Seat 10 must not sort between 1 and 2, which is what a single text label
        // would have done.
        assertThat(seats.get(0).get("number").asInt()).isEqualTo(1);
        assertThat(seats.get(1).get("number").asInt()).isEqualTo(2);
        assertThat(seats.get(9).get("number").asInt()).isEqualTo(10);
    }

    @Test
    @DisplayName("unknown event is a 404 problem document")
    void unknownEvent() throws Exception {
        mvc.perform(get("/v1/events/{id}/seats", UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Event not found"));
    }

    @Test
    @DisplayName("holds seats and reports them as HELD afterwards")
    void holdsSeats() throws Exception {
        List<String> seatIds = firstAvailableSeatIds(2);

        String body = mvc.perform(post("/v1/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(CreateReservationRequestDTO.builder()
                                .eventId(DEMO_EVENT)
                                .seatIds(seatIds.stream().map(UUID::fromString).toList())
                                .customerRef("customer-1")
                                .build())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("HELD"))
                .andExpect(jsonPath("$.seats", hasSize(2)))
                .andExpect(jsonPath("$.totalMinor").value(24000))
                .andReturn().getResponse().getContentAsString();

        String reservationId = json.readTree(body).get("reservationId").asString();
        mvc.perform(get("/v1/reservations/{id}", reservationId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("HELD"))
                .andExpect(jsonPath("$.seats[0].status").value("HELD"));
    }

    @Test
    @DisplayName("a taken seat makes the whole request 409 and names the offender")
    void rejectsUnavailableSeats() throws Exception {
        List<String> seatIds = firstAvailableSeatIds(3);
        String taken = seatIds.getFirst();

        mvc.perform(post("/v1/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(CreateReservationRequestDTO.builder()
                                .eventId(DEMO_EVENT)
                                .seatIds(List.of(UUID.fromString(taken)))
                                .customerRef("customer-1")
                                .build())))
                .andExpect(status().isCreated());

        mvc.perform(post("/v1/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(CreateReservationRequestDTO.builder()
                                .eventId(DEMO_EVENT)
                                .seatIds(seatIds.stream().map(UUID::fromString).toList())
                                .customerRef("customer-2")
                                .build())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Seats unavailable"))
                .andExpect(jsonPath("$.unavailableSeatIds", hasSize(1)))
                .andExpect(jsonPath("$.unavailableSeatIds[0]").value(taken));
    }

    @Test
    @DisplayName("a lapsed hold is reported AVAILABLE even though the row still says HELD")
    void lapsedHoldReadsAsAvailable() throws Exception {
        String seatId = firstAvailableSeatIds(1).getFirst();

        mvc.perform(post("/v1/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(CreateReservationRequestDTO.builder()
                                .eventId(DEMO_EVENT)
                                .seatIds(List.of(UUID.fromString(seatId)))
                                .customerRef("customer-1")
                                .build())))
                .andExpect(status().isCreated());

        jdbc.update("UPDATE seat SET held_until = now() - interval '1 second' WHERE id = ?::uuid",
                seatId);

        // The stored row is untouched and still says HELD.
        assertThat(jdbc.queryForObject(
                "SELECT status FROM seat WHERE id = ?::uuid", String.class, seatId))
                .isEqualTo("HELD");

        String body = mvc.perform(get("/v1/events/{id}/seats", DEMO_EVENT))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        JsonNode seat = findSeat(json.readTree(body), seatId);
        assertThat(seat.get("status").asString()).isEqualTo("AVAILABLE");
        assertThat(seat.get("heldUntil").isNull()).isTrue();
    }

    @Test
    @DisplayName("a lapsed reservation reads EXPIRED, agreeing with its own seats")
    void lapsedReservationReadsExpired() throws Exception {
        List<String> seatIds = firstAvailableSeatIds(1);
        String body = mvc.perform(post("/v1/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(CreateReservationRequestDTO.builder()
                                .eventId(DEMO_EVENT)
                                .seatIds(List.of(UUID.fromString(seatIds.getFirst())))
                                .customerRef("customer-1")
                                .build())))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String reservationId = json.readTree(body).get("reservationId").asString();

        jdbc.update("UPDATE reservation SET expires_at = now() - interval '1 second' WHERE id = ?::uuid",
                reservationId);
        jdbc.update("UPDATE seat SET held_until = now() - interval '1 second' WHERE id = ?::uuid",
                seatIds.getFirst());

        // Both halves of one payload must tell the same story; the stored rows
        // are untouched and still say HELD.
        mvc.perform(get("/v1/reservations/{id}", reservationId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("EXPIRED"))
                .andExpect(jsonPath("$.seats[0].status").value("AVAILABLE"));

        assertThat(jdbc.queryForObject(
                "SELECT status FROM reservation WHERE id = ?::uuid", String.class, reservationId))
                .isEqualTo("HELD");
    }

    @Test
    @DisplayName("rejects a request with no seats")
    void rejectsEmptyRequest() throws Exception {
        mvc.perform(post("/v1/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(CreateReservationRequestDTO.builder()
                                .eventId(DEMO_EVENT)
                                .seatIds(List.of())
                                .customerRef("customer-1")
                                .build())))
                .andExpect(status().isBadRequest());
    }

    private List<String> firstAvailableSeatIds(int count) {
        return jdbc.queryForList("""
                SELECT id FROM seat
                 WHERE event_id = ? AND status = 'AVAILABLE'
                 ORDER BY section, row_label, number
                 LIMIT ?
                """, String.class, DEMO_EVENT, count);
    }

    private JsonNode findSeat(JsonNode seats, String seatId) {
        for (JsonNode seat : seats) {
            if (seat.get("id").asString().equals(seatId)) {
                return seat;
            }
        }
        throw new AssertionError("seat " + seatId + " not in response");
    }
}
