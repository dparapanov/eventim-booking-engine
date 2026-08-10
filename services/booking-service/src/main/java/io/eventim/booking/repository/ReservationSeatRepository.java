package io.eventim.booking.repository;

import io.eventim.booking.domain.ReservationSeat;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ReservationSeatRepository
        extends JpaRepository<ReservationSeat, ReservationSeat.Id> {

    @Query("SELECT rs FROM ReservationSeat rs WHERE rs.id.reservationId = :reservationId")
    List<ReservationSeat> findByReservationId(@Param("reservationId") UUID reservationId);
}
