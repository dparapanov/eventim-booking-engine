package io.eventim.booking.api;

import io.eventim.booking.service.EventNotFoundException;
import io.eventim.booking.service.ReservationNotFoundException;
import io.eventim.booking.service.SeatsUnavailableException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(SeatsUnavailableException.class)
    ProblemDetail seatsUnavailable(SeatsUnavailableException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.CONFLICT,
                "One or more requested seats are no longer available. "
                        + "Reservations are all-or-nothing, so nothing was held.");
        problem.setTitle("Seats unavailable");
        problem.setProperty("requestedSeatIds", exception.getRequestedSeatIds());
        problem.setProperty("unavailableSeatIds", exception.getUnavailableSeatIds());
        return problem;
    }

    @ExceptionHandler(EventNotFoundException.class)
    ProblemDetail eventNotFound(EventNotFoundException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.NOT_FOUND, exception.getMessage());
        problem.setTitle("Event not found");
        return problem;
    }

    @ExceptionHandler(ReservationNotFoundException.class)
    ProblemDetail reservationNotFound(ReservationNotFoundException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.NOT_FOUND, exception.getMessage());
        problem.setTitle("Reservation not found");
        return problem;
    }
}
