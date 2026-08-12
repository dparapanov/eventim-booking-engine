package io.eventim.booking.api;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.ProblemDetail;

/**
 * Provoking a real deadlock is timing-dependent, so the mapping is asserted
 * directly: what matters is that a caller is told to retry rather than that the
 * service looks broken.
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    @DisplayName("a lock-order deadlock is a retriable 409, not a 500")
    void deadlockBecomesConflict() {
        ProblemDetail problem = handler.lockContention(
                new PessimisticLockingFailureException("deadlock detected"));

        assertThat(problem.getStatus()).isEqualTo(409);
        assertThat(problem.getTitle()).isEqualTo("Contended with a concurrent request");
        assertThat(problem.getDetail()).contains("safe to retry");
    }

    @Test
    @DisplayName("a lock that could not be acquired gets the same answer")
    void cannotAcquireLockBecomesConflict() {
        ProblemDetail problem = handler.lockContention(
                new CannotAcquireLockException("could not obtain lock"));

        assertThat(problem.getStatus()).isEqualTo(409);
    }
}
