package io.eventim.booking.repository;

import io.eventim.booking.domain.ReservationSeat;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ReservationSeatRepository
        extends JpaRepository<ReservationSeat, ReservationSeat.Id> {
}
