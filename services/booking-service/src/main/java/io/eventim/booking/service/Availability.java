package io.eventim.booking.service;

import io.eventim.booking.domain.Seat;
import java.time.Instant;
import java.util.List;

public record Availability(List<Seat> seats, Instant asOf) {
}
