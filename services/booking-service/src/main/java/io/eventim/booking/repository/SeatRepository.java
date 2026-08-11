package io.eventim.booking.repository;

import io.eventim.booking.domain.Seat;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SeatRepository extends JpaRepository<Seat, UUID> {

    List<Seat> findByEventIdOrderBySectionAscRowLabelAscNumberAsc(UUID eventId);

    List<Seat> findByHeldBy(UUID reservationId);

    @Modifying(clearAutomatically = true)
    @Query(value = """
            UPDATE seat
               SET status     = 'HELD',
                   held_by    = :reservationId,
                   held_until = :heldUntil
             WHERE event_id = :eventId
               AND id IN (:seatIds)
               AND (status = 'AVAILABLE'
                    OR (status = 'HELD' AND held_until < now()))
            """, nativeQuery = true)
    int claimSeats(@Param("eventId") UUID eventId,
                   @Param("seatIds") Collection<UUID> seatIds,
                   @Param("reservationId") UUID reservationId,
                   @Param("heldUntil") Instant heldUntil);

    @Modifying(clearAutomatically = true)
    @Query(value = """
            UPDATE seat
               SET status = 'BOOKED', held_until = NULL
             WHERE held_by = :reservationId
               AND status = 'HELD'
               AND held_until >= now()
            """, nativeQuery = true)
    int bookSeats(@Param("reservationId") UUID reservationId);

    @Modifying(clearAutomatically = true)
    @Query(value = """
            UPDATE seat
               SET status = 'AVAILABLE', held_by = NULL, held_until = NULL
             WHERE held_by = :reservationId
               AND status = 'HELD'
            """, nativeQuery = true)
    int releaseSeats(@Param("reservationId") UUID reservationId);

    @Query(value = "SELECT now()", nativeQuery = true)
    Instant databaseNow();

    @Query(value = """
            SELECT id FROM seat
             WHERE event_id = :eventId
               AND id IN (:seatIds)
               AND held_by IS DISTINCT FROM :reservationId
               AND NOT (status = 'AVAILABLE'
                        OR (status = 'HELD' AND held_until < now()))
            """, nativeQuery = true)
    List<UUID> findUnavailableIds(@Param("eventId") UUID eventId,
                                  @Param("seatIds") Collection<UUID> seatIds,
                                  @Param("reservationId") UUID reservationId);

    @Query(value = """
            SELECT s.* FROM seat s
              JOIN reservation_seat rs ON rs.seat_id = s.id
             WHERE rs.reservation_id = :reservationId
             ORDER BY s.section, s.row_label, s.number
            """, nativeQuery = true)
    List<Seat> findByReservationId(@Param("reservationId") UUID reservationId);
}
