package io.eventim.booking.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.eventim.booking.TestcontainersConfiguration;
import io.eventim.booking.client.PaymentClient;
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
@SpringBootTest
class CheckoutServiceTest {

    @Autowired
    private CheckoutService checkout;

    @Autowired
    private ReservationService reservationService;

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
                .name("Checkout Test")
                .venue("Test Arena")
                .startsAt(Instant.now().plus(30, ChronoUnit.DAYS))
                .build());

        List<Seat> created = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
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
    @DisplayName("a successful payment books the seats and confirms the reservation")
    void happyPath() {
        UUID reservationId = hold(2);
        succeedingPayment(reservationId, 10000);

        ReservationSnapshot confirmed = checkout.checkout(reservationId, PaymentSimulation.NONE);

        assertThat(confirmed.reservation().getStatus().name()).isEqualTo("CONFIRMED");
        assertThat(confirmed.reservation().getPaymentId()).isNotBlank();
        assertThat(seats.findByReservationId(reservationId))
                .allSatisfy(seat -> assertThat(seat.getStatus()).isEqualTo(SeatStatus.BOOKED));
    }

    @Test
    @DisplayName("the amount charged comes from the reservation, never from the caller")
    void chargesTheReservationTotal() {
        UUID reservationId = hold(3);
        succeedingPayment(reservationId, 15000);

        checkout.checkout(reservationId, PaymentSimulation.NONE);

        verify(payments).charge(eq(reservationId), eq(15000L), eq("EUR"), any());
    }

    @Test
    @DisplayName("a declined payment releases the seats and leaves nothing booked")
    void declinedPaymentReleasesSeats() {
        UUID reservationId = hold(2);
        when(payments.charge(any(), anyLong(), anyString(), any())).thenReturn(PaymentOutcomeDTO.builder()
                .paymentId(UUID.randomUUID())
                .reservationId(reservationId)
                .status("DECLINED")
                .amountMinor(10000)
                .currency("EUR")
                .failureReason("Simulated decline")
                .build());

        assertThatExceptionOfType(PaymentDeclinedException.class)
                .isThrownBy(() -> checkout.checkout(reservationId, PaymentSimulation.NONE));

        assertThat(statusOf(reservationId)).isEqualTo("FAILED");
        assertThat(seats.findByReservationId(reservationId))
                .allSatisfy(seat -> assertThat(seat.getStatus()).isEqualTo(SeatStatus.AVAILABLE));
        verify(payments, never()).refund(any(), anyString());
    }

    @Test
    @DisplayName("a hold that lapses during payment is refunded and the seats go back on sale")
    void holdLapsingDuringPaymentIsRefunded() {
        UUID reservationId = hold(2);
        // The hold expires while the provider is still working — the case the PM
        // confirmed is strict, so the seats are lost and the charge is given back.
        when(payments.charge(any(), anyLong(), anyString(), any())).thenAnswer(invocation -> {
            jdbc.update("UPDATE seat SET held_until = now() - interval '1 second' "
                    + "WHERE held_by = ?", reservationId);
            return PaymentOutcomeDTO.builder()
                .paymentId(UUID.randomUUID())
                .reservationId(reservationId)
                .status("SUCCEEDED")
                .amountMinor(10000)
                .currency("EUR")
                .build();
        });

        assertThatExceptionOfType(SeatsLostException.class)
                .isThrownBy(() -> checkout.checkout(reservationId, PaymentSimulation.NONE));

        verify(payments).refund(eq(reservationId), anyString());
        assertThat(statusOf(reservationId)).isEqualTo("REFUNDED");
        assertThat(seats.findByReservationId(reservationId))
                .allSatisfy(seat -> {
                    assertThat(seat.getStatus()).isEqualTo(SeatStatus.AVAILABLE);
                    assertThat(seat.getHeldBy()).isNull();
                });
    }

    @Test
    @DisplayName("checking out twice confirms once and charges once")
    void replayDoesNotChargeTwice() {
        UUID reservationId = hold(2);
        succeedingPayment(reservationId, 10000);

        ReservationSnapshot first = checkout.checkout(reservationId, PaymentSimulation.NONE);
        ReservationSnapshot replay = checkout.checkout(reservationId, PaymentSimulation.NONE);

        assertThat(replay.reservation().getStatus()).isEqualTo(first.reservation().getStatus());
        assertThat(replay.reservation().getPaymentId()).isEqualTo(first.reservation().getPaymentId());
        verify(payments, times(1)).charge(any(), anyLong(), anyString(), any());
    }

    @Test
    @DisplayName("an already expired hold is rejected before any money moves")
    void expiredHoldNeverReachesThePaymentService() {
        UUID reservationId = hold(2);
        jdbc.update("UPDATE reservation SET expires_at = now() - interval '1 second' WHERE id = ?",
                reservationId);

        assertThatExceptionOfType(CheckoutNotPossibleException.class)
                .isThrownBy(() -> checkout.checkout(reservationId, PaymentSimulation.NONE));

        verify(payments, never()).charge(any(), anyLong(), anyString(), any());
    }

    private UUID hold(int seatCount) {
        return reservationService
                .hold(eventId, seatIds.subList(0, seatCount), "customer-1")
                .reservation().getId();
    }

    private void succeedingPayment(UUID reservationId, long amountMinor) {
        when(payments.charge(any(), anyLong(), anyString(), any())).thenReturn(PaymentOutcomeDTO.builder()
                .paymentId(UUID.randomUUID())
                .reservationId(reservationId)
                .status("SUCCEEDED")
                .amountMinor(amountMinor)
                .currency("EUR")
                .build());
    }

    private String statusOf(UUID reservationId) {
        return jdbc.queryForObject(
                "SELECT status FROM reservation WHERE id = ?", String.class, reservationId);
    }
}
