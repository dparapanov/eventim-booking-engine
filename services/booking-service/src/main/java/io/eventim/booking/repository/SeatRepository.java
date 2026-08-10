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
    @Query(value = "SELECT now() + (:ttlSeconds * interval '1 second')", nativeQuery = true)
    Instant deadlineFromNow(@Param("ttlSeconds") long ttlSeconds);

    List<Seat> findByHeldBy(UUID reservationId);
}
