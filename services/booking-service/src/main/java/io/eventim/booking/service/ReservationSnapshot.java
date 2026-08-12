package io.eventim.booking.service;

import io.eventim.booking.domain.Reservation;
import io.eventim.booking.domain.Seat;
import java.time.Instant;
import java.util.List;
import lombok.Builder;

@Builder
public record ReservationSnapshot(Reservation reservation, List<Seat> seats, Instant asOf) {
}
