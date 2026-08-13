package io.eventim.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import io.eventim.e2e.BookingApi.Response;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ContentionE2ETest extends EnvironmentUp {

    @Test
    @DisplayName("50 buyers rush one seat: exactly one gets it, the rest are told 409 at once")
    void oneSeatOneWinner() throws Exception {
        String contestedSeat = BookingApi.availableSeatIds(1).getFirst();
        int buyers = 50;

        List<Integer> outcomes = allAtOnce(buyers, buyer ->
                BookingApi.hold(List.of(contestedSeat), "rush-" + buyer).status());

        assertThat(outcomes).filteredOn(status -> status == 201).hasSize(1);
        assertThat(outcomes).filteredOn(status -> status == 409).hasSize(buyers - 1);
        assertThat(outcomes).containsOnly(201, 409);
    }

    @Test
    @DisplayName("24 groups want the same three seats: one group gets all three, nobody gets two")
    void groupBookingsNeverOverlap() throws Exception {
        List<String> contested = BookingApi.availableSeatIds(3);
        int groups = 24;

        List<Integer> outcomes = allAtOnce(groups, group ->
                BookingApi.hold(contested, "group-" + group).status());

        assertThat(outcomes).filteredOn(status -> status == 201).hasSize(1);
        assertThat(BookingApi.seats().stream()
                .filter(seat -> contested.contains(seat.get("id").asString()))
                .filter(seat -> "HELD".equals(seat.get("status").asString())))
                .hasSize(3);
    }

    @Test
    @DisplayName("50 concurrent charges for one reservation are answered as the same single charge")
    void concurrentChargesChargeOnce() throws Exception {
        String reservationId = UUID.randomUUID().toString();
        int callers = 50;

        List<Response> outcomes = allAtOnce(callers, caller ->
                BookingApi.charge(reservationId, 24000, "EUR"));

        assertThat(outcomes).filteredOn(response -> response.status() == 201).hasSize(1);
        assertThat(outcomes).filteredOn(response -> response.status() == 200).hasSize(callers - 1);

        String paymentId = outcomes.getFirst().text("paymentId");
        assertThat(paymentId).isNotNull();
        assertThat(outcomes).extracting(response -> response.text("paymentId"))
                .containsOnly(paymentId);
    }

    /** Releases every request at the same instant, so they genuinely contend. */
    private static <T> List<T> allAtOnce(int count, Attempt<T> attempt) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(count);
        CountDownLatch startGun = new CountDownLatch(1);
        List<Future<T>> pending = new ArrayList<>();
        try {
            for (int i = 0; i < count; i++) {
                int index = i;
                pending.add(pool.submit(() -> {
                    startGun.await();
                    return attempt.run(index);
                }));
            }
            startGun.countDown();

            List<T> outcomes = new ArrayList<>();
            for (Future<T> future : pending) {
                outcomes.add(future.get(90, TimeUnit.SECONDS));
            }
            return outcomes;
        } finally {
            pool.shutdownNow();
        }
    }

    @FunctionalInterface
    private interface Attempt<T> {
        T run(int index);
    }
}
