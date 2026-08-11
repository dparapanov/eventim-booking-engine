package io.eventim.booking.repository;

import io.eventim.booking.domain.ReservationSeat;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ReservationSeatRepository extends JpaRepository<ReservationSeat, UUID> {
}
