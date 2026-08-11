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

    /**
     * Claims every requested seat, or none.
     *
     * <p>This single statement is the entire no-double-booking guarantee. There is
     * no read-then-write, so there is no window between checking a seat and taking
     * it. The caller compares the returned row count against the number of seats
     * requested and rolls back if they differ — that is what makes the operation
     * all-or-nothing.
     *
     * <p>The predicate treats a lapsed hold as claimable, so expiry needs no
     * background job: the next buyer's own request reclaims the seat. Nothing ever
     * transitions a seat back to AVAILABLE on a timer.
     *
     * <p>Under READ COMMITTED, a concurrent transaction that blocks on a row locked
     * by the winner re-evaluates this WHERE clause against the committed row once
     * the lock is released. The seat no longer matches, so the loser updates zero
     * rows and fails cleanly rather than overwriting the winner.
     *
     * @return how many seats were actually claimed
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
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

    /**
     * Deadline shared by the reservation and every seat it holds.
     *
     * <p>Read from the database rather than computed in the JVM: with several
     * replicas running, clock skew between pods would otherwise let two of them
     * disagree about whether a hold has lapsed. One database, one clock.
     */
    /**
     * The database's clock. Read endpoints use it so that what the API reports as
     * available matches exactly what the acquisition query would accept.
     */
    @Query(value = "SELECT now()", nativeQuery = true)
    Instant databaseNow();

    List<Seat> findByHeldBy(UUID reservationId);

    /**
     * Which of the requested seats blocked the request, so a rejection can name
     * them instead of just counting them. Only runs on the failure path.
     *
     * <p>Runs after a partial claim, inside the transaction that is about to roll
     * back, so it must ignore the seats this attempt already took — otherwise it
     * would report the caller's own seats as unavailable.
     */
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

    /** Seats covered by a reservation, regardless of who currently holds them. */
    @Query(value = """
            SELECT s.* FROM seat s
              JOIN reservation_seat rs ON rs.seat_id = s.id
             WHERE rs.reservation_id = :reservationId
             ORDER BY s.section, s.row_label, s.number
            """, nativeQuery = true)
    List<Seat> findByReservationId(@Param("reservationId") UUID reservationId);
}
