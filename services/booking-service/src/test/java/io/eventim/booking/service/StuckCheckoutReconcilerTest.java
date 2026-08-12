package io.eventim.booking.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.eventim.booking.TestcontainersConfiguration;
import io.eventim.booking.client.PaymentClient;
import io.eventim.booking.client.PaymentProviderException;
import io.eventim.booking.client.PaymentOutcomeDTO;
import io.eventim.booking.client.PaymentSimulation;
import io.eventim.booking.domain.Event;
import io.eventim.booking.domain.Seat;
import io.eventim.booking.domain.SeatStatus;
import io.eventim.booking.repository.EventRepository;
import io.eventim.booking.repository.SeatRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = "eventim.booking.reconciler.interval=1h")
class StuckCheckoutReconcilerTest {

    @Autowired
    private StuckCheckoutReconciler reconciler;

    @Autowired
    private ReservationService reservationService;

    @Autowired
    private CheckoutService checkout;

    @Autowired
    private EventRepository events;

    @Autowired
    private SeatRepository seats;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private PaymentClient payments;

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
                .name("Reconciler Test")
                .venue("Test Arena")
                .startsAt(Instant.now().plus(30, ChronoUnit.DAYS))
                .build());

        List<Seat> created = new ArrayList<>();
        for (int i = 1; i <= 3; i++) {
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
    @DisplayName("a checkout interrupted after charging is finished by the reconciler")
    void finishesInterruptedCheckout() {
        UUID reservationId = crashedAfterCharging();
        // The replay returns the original charge, exactly as the real service would.
        when(payments.charge(any(), anyLong(), anyString(), any())).thenReturn(PaymentOutcomeDTO.builder()
                .paymentId(UUID.randomUUID())
                .reservationId(reservationId)
                .status("SUCCEEDED")
                .amountMinor(10000)
                .currency("EUR")
                .build());

        reconciler.reconcile();

        assertThat(statusOf(reservationId)).isEqualTo("CONFIRMED");
        assertThat(seats.findByReservationId(reservationId))
                .allSatisfy(seat -> assertThat(seat.getStatus()).isEqualTo(SeatStatus.BOOKED));
    }

    @Test
    @DisplayName("if the hold lapsed while the process was down, the charge is refunded")
    void refundsWhenTheHoldLapsedDuringTheOutage() {
        UUID reservationId = crashedAfterCharging();
        jdbc.update("UPDATE seat SET held_until = now() - interval '1 second' WHERE held_by = ?",
                reservationId);
        when(payments.charge(any(), anyLong(), anyString(), any())).thenReturn(PaymentOutcomeDTO.builder()
                .paymentId(UUID.randomUUID())
                .reservationId(reservationId)
                .status("SUCCEEDED")
                .amountMinor(10000)
                .currency("EUR")
                .build());

        reconciler.reconcile();

        verify(payments).refund(eq(reservationId), anyString());
        assertThat(statusOf(reservationId)).isEqualTo("REFUNDED");
    }

    @Test
    @DisplayName("repeated failures drive the attempt counter to the ceiling and park the row")
    void givesUpAfterTheCeiling() {
        UUID reservationId = crashedAfterCharging();
        // The provider is down for every attempt. Nothing here edits the counter:
        // if reconciling did not advance it, this would loop forever instead.
        when(payments.charge(any(), anyLong(), anyString(), any()))
                .thenThrow(new PaymentProviderException("provider down", null));

        for (int pass = 0; pass < 8; pass++) {
            jdbc.update("UPDATE reservation SET last_attempt_at = now() - interval '5 minutes' "
                    + "WHERE id = ? AND status IN ('PAYMENT_PENDING','REFUND_PENDING')",
                    reservationId);
            reconciler.reconcile();
        }

        assertThat(statusOf(reservationId)).isEqualTo("NEEDS_ATTENTION");
        assertThat(attemptsOf(reservationId)).isGreaterThan(1);
        assertThat(seats.findByReservationId(reservationId))
                .allSatisfy(seat -> assertThat(seat.getStatus()).isEqualTo(SeatStatus.AVAILABLE));
    }

    @Test
    @DisplayName("never refunds a reservation another actor confirmed while it was charging")
    void doesNotRefundABookingSomeoneElseConfirmed() {
        UUID reservationId = crashedAfterCharging();
        // Stands in for a second replica that won the race: by the time our charge
        // returns, the seats are BOOKED and the reservation is CONFIRMED.
        when(payments.charge(any(), anyLong(), anyString(), any())).thenAnswer(invocation -> {
            jdbc.update("UPDATE seat SET status = 'BOOKED', held_until = NULL WHERE held_by = ?",
                    reservationId);
            jdbc.update("UPDATE reservation SET status = 'CONFIRMED', payment_id = ? WHERE id = ?",
                    UUID.randomUUID().toString(), reservationId);
            return PaymentOutcomeDTO.builder()
                    .paymentId(UUID.randomUUID())
                    .reservationId(reservationId)
                    .status("SUCCEEDED")
                    .amountMinor(10000)
                    .currency("EUR")
                    .build();
        });

        reconciler.reconcile();

        verify(payments, never()).refund(any(), anyString());
        assertThat(statusOf(reservationId)).isEqualTo("CONFIRMED");
        assertThat(seats.findByReservationId(reservationId))
                .allSatisfy(seat -> assertThat(seat.getStatus()).isEqualTo(SeatStatus.BOOKED));
    }

    @Test
    @DisplayName("a healthy reservation is left alone")
    void ignoresReservationsThatAreNotStuck() {
        UUID reservationId = reservationService
                .hold(eventId, seatIds.subList(0, 2), "customer-1").reservation().getId();

        reconciler.reconcile();

        assertThat(statusOf(reservationId)).isEqualTo("HELD");
        verify(payments, times(0)).charge(any(), anyLong(), anyString(), any());
    }

    /** Leaves the reservation exactly as a process killed mid-checkout would. */
    private UUID crashedAfterCharging() {
        UUID reservationId = reservationService
                .hold(eventId, seatIds.subList(0, 2), "customer-1").reservation().getId();
        jdbc.update("UPDATE reservation SET status = 'PAYMENT_PENDING', payment_attempts = 1, "
                + "last_attempt_at = now() - interval '5 minutes' WHERE id = ?", reservationId);
        return reservationId;
    }

    private Integer attemptsOf(UUID reservationId) {
        return jdbc.queryForObject(
                "SELECT payment_attempts FROM reservation WHERE id = ?", Integer.class,
                reservationId);
    }

    private String statusOf(UUID reservationId) {
        return jdbc.queryForObject(
                "SELECT status FROM reservation WHERE id = ?", String.class, reservationId);
    }
}
