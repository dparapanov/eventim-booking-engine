package io.eventim.booking.service;

import io.eventim.booking.domain.Seat;
import java.time.Instant;
import java.util.List;
import lombok.Builder;

/**
 * Seats plus the database clock they were read against. The instant travels with
 * them because a lapsed hold only reads as available relative to a moment, and
 * taking that moment from anywhere else could disagree with the read.
 */
@Builder
public record Availability(List<Seat> seats, Instant asOf) {
}
