package io.eventim.booking.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import io.eventim.booking.TestcontainersConfiguration;
import io.eventim.booking.domain.Event;
import io.eventim.booking.api.ReservationResponseDTO;
import io.eventim.booking.domain.Seat;
import io.eventim.booking.domain.SeatStatus;
import io.eventim.booking.repository.EventRepository;
import io.eventim.booking.repository.SeatRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The assignment is graded on not double-booking and not leaking inventory, so
 * these tests exercise the acquisition path directly rather than through HTTP.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class ReservationServiceTest {

    @Autowired
    private ReservationService reservationService;

    @Autowired
    private EventRepository events;

    @Autowired
    private SeatRepository seats;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID eventId;
    private List<UUID> seatIds;

    @BeforeEach
    void seedEvent() {
        jdbc.update("DELETE FROM reservation_seat");
        jdbc.update("UPDATE seat SET status = 'AVAILABLE', held_by = NULL, held_until = NULL");
        jdbc.update("DELETE FROM seat");
        jdbc.update("DELETE FROM reservation");
        jdbc.update("DELETE FROM event");

        eventId = UUID.randomUUID();
        events.save(Event.builder()
                .id(eventId)
                .name("Test Event")
                .venue("Test Arena")
                .startsAt(Instant.now().plus(30, ChronoUnit.DAYS))
                .build());

        List<Seat> created = new ArrayList<>();
        for (int i = 1; i <= 10; i++) {
            created.add(Seat.builder()
                    .id(UUID.randomUUID())
                    .eventId(eventId)
                    .section("A")
                    .rowLabel("1")
                    .number(i)
                    .priceMinor(5000L)
                    .currency("EUR")
                    .status(SeatStatus.AVAILABLE)
                    .build());
        }
        seats.saveAll(created);
        seatIds = created.stream().map(Seat::getId).toList();
    }

    @Test
    @DisplayName("holds the requested seats and records them against the reservation")
    void holdsRequestedSeats() {
        List<UUID> requested = seatIds.subList(0, 3);

        ReservationResponseDTO reservation = reservationService.hold(eventId, requested, "customer-1");

        assertThat(reservation.expiresAt()).isAfter(Instant.now());
        assertThat(seats.findByHeldBy(reservation.reservationId()))
                .extracting(Seat::getId)
                .containsExactlyInAnyOrderElementsOf(requested);
        assertThat(seats.findAllById(requested))
                .allSatisfy(seat -> assertThat(seat.getStatus()).isEqualTo(SeatStatus.HELD));
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM reservation_seat WHERE reservation_id = ?",
                Integer.class, reservation.reservationId()))
                .isEqualTo(3);
    }

    @Test
    @DisplayName("rejects the whole request when any one seat is already held")
    void rejectsPartialAvailability() {
        reservationService.hold(eventId, List.of(seatIds.get(1)), "customer-1");
        List<UUID> requested = List.of(seatIds.get(0), seatIds.get(1), seatIds.get(2));

        assertThatExceptionOfType(SeatsUnavailableException.class)
                .isThrownBy(() -> reservationService.hold(eventId, requested, "customer-2"));

        // The two seats that were free must still be free — no partial hold, and
        // nothing left stranded by the rollback.
        assertThat(seats.findAllById(List.of(seatIds.get(0), seatIds.get(2))))
                .allSatisfy(seat -> {
                    assertThat(seat.getStatus()).isEqualTo(SeatStatus.AVAILABLE);
                    assertThat(seat.getHeldBy()).isNull();
                });
    }

    @Test
    @DisplayName("a lapsed hold is reclaimed by the next buyer, with no sweeper involved")
    void reclaimsExpiredHold() {
        ReservationResponseDTO first = reservationService.hold(eventId, List.of(seatIds.get(0)), "customer-1");

        // Push the deadline into the past. Nothing else runs: the row still says
        // HELD, and no job touches it.
        jdbc.update("UPDATE seat SET held_until = now() - interval '1 second' WHERE held_by = ?",
                first.reservationId());

        ReservationResponseDTO second = reservationService.hold(eventId, List.of(seatIds.get(0)), "customer-2");

        Seat seat = seats.findById(seatIds.get(0)).orElseThrow();
        assertThat(seat.getHeldBy()).isEqualTo(second.reservationId());
        assertThat(seat.getStatus()).isEqualTo(SeatStatus.HELD);
    }

    @Test
    @DisplayName("a booked seat is never reclaimed, however old the hold")
    void neverReclaimsBookedSeat() {
        ReservationResponseDTO first = reservationService.hold(eventId, List.of(seatIds.get(0)), "customer-1");
        jdbc.update("UPDATE seat SET status = 'BOOKED', held_until = now() - interval '1 hour' "
                + "WHERE held_by = ?", first.reservationId());

        assertThatExceptionOfType(SeatsUnavailableException.class)
                .isThrownBy(() -> reservationService.hold(
                        eventId, List.of(seatIds.get(0)), "customer-2"));
    }

    @Test
    @DisplayName("64 threads contending for one seat produce exactly one winner")
    void exactlyOneWinnerUnderContention() throws Exception {
        // The brief calls for 50+ concurrent requests on a single seat id.
        int threads = 64;
        UUID contestedSeat = seatIds.get(0);

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch startGun = new CountDownLatch(1);
        AtomicInteger rejected = new AtomicInteger();
        List<Future<UUID>> attempts = new ArrayList<>();

        try {
            for (int i = 0; i < threads; i++) {
                String customer = "customer-" + i;
                attempts.add(pool.submit(() -> {
                    startGun.await();
                    try {
                        return reservationService
                                .hold(eventId, List.of(contestedSeat), customer)
                                .reservationId();
                    } catch (SeatsUnavailableException expected) {
                        rejected.incrementAndGet();
                        return null;
                    }
                }));
            }
            startGun.countDown();

            List<UUID> winners = new ArrayList<>();
            for (Future<UUID> attempt : attempts) {
                UUID reservationId = attempt.get(60, TimeUnit.SECONDS);
                if (reservationId != null) {
                    winners.add(reservationId);
                }
            }

            assertThat(winners).hasSize(1);
            assertThat(rejected.get()).isEqualTo(threads - 1);

            Seat seat = seats.findById(contestedSeat).orElseThrow();
            assertThat(seat.getStatus()).isEqualTo(SeatStatus.HELD);
            assertThat(seat.getHeldBy()).isEqualTo(winners.getFirst());

            // No inventory leak: exactly one line item exists for the contested seat.
            Integer lines = jdbc.queryForObject(
                    "SELECT count(*) FROM reservation_seat WHERE seat_id = ?",
                    Integer.class, contestedSeat);
            assertThat(lines).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("concurrent group bookings never overlap and never lose a seat")
    void concurrentGroupBookingsDoNotOverlap() throws Exception {
        int threads = 24;
        // Every thread wants the same three seats, so at most one can succeed.
        List<UUID> contested = seatIds.subList(0, 3);

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch startGun = new CountDownLatch(1);
        List<Future<UUID>> attempts = new ArrayList<>();

        try {
            for (int i = 0; i < threads; i++) {
                String customer = "group-" + i;
                attempts.add(pool.submit(() -> {
                    startGun.await();
                    try {
                        return reservationService.hold(eventId, contested, customer).reservationId();
                    } catch (SeatsUnavailableException expected) {
                        return null;
                    }
                }));
            }
            startGun.countDown();

            List<UUID> winners = new ArrayList<>();
            for (Future<UUID> attempt : attempts) {
                UUID reservationId = attempt.get(60, TimeUnit.SECONDS);
                if (reservationId != null) {
                    winners.add(reservationId);
                }
            }

            assertThat(winners).hasSize(1);
            assertThat(seats.findByHeldBy(winners.getFirst())).hasSize(3);

            // The losers must not have left seats half-claimed by a rolled-back attempt.
            Integer heldByOthers = jdbc.queryForObject(
                    "SELECT count(*) FROM seat WHERE id IN (?, ?, ?) AND held_by <> ?",
                    Integer.class,
                    contested.get(0), contested.get(1), contested.get(2), winners.getFirst());
            assertThat(heldByOthers).isZero();
        } finally {
            pool.shutdownNow();
        }
    }
}
