package io.eventim.booking.api;

import io.eventim.booking.service.EventNotFoundException;
import io.eventim.booking.service.ReservationNotFoundException;
import io.eventim.booking.service.SeatsUnavailableException;
import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** RFC 7807 responses, so failures are machine-readable rather than a stack trace. */
@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(SeatsUnavailableException.class)
    ProblemDetail seatsUnavailable(SeatsUnavailableException exception) {
        // 409 rather than 400: the request was well formed, the world moved on.
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.CONFLICT,
                "One or more requested seats are no longer available. "
                        + "Reservations are all-or-nothing, so nothing was held.");
        problem.setType(URI.create("https://eventim.io/problems/seats-unavailable"));
        problem.setTitle("Seats unavailable");
        problem.setProperty("requestedSeatIds", exception.getRequestedSeatIds());
        problem.setProperty("unavailableSeatIds", exception.getUnavailableSeatIds());
        return problem;
    }

    @ExceptionHandler(EventNotFoundException.class)
    ProblemDetail eventNotFound(EventNotFoundException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.NOT_FOUND, exception.getMessage());
        problem.setType(URI.create("https://eventim.io/problems/event-not-found"));
        problem.setTitle("Event not found");
        return problem;
    }

    @ExceptionHandler(ReservationNotFoundException.class)
    ProblemDetail reservationNotFound(ReservationNotFoundException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.NOT_FOUND, exception.getMessage());
        problem.setType(URI.create("https://eventim.io/problems/reservation-not-found"));
        problem.setTitle("Reservation not found");
        return problem;
    }
}
