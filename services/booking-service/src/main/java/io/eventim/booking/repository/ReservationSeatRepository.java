package io.eventim.booking.repository;

import io.eventim.booking.domain.ReservationSeat;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ReservationSeatRepository extends JpaRepository<ReservationSeat, UUID> {

    @Query("SELECT COALESCE(SUM(rs.priceMinor), 0) FROM ReservationSeat rs "
            + "WHERE rs.reservationId = :reservationId")
    long totalMinor(@Param("reservationId") UUID reservationId);
}
