package io.eventim.booking.api;

import io.eventim.booking.client.PaymentProviderException;
import io.eventim.booking.service.CheckoutNotPossibleException;
import io.eventim.booking.service.EventNotFoundException;
import io.eventim.booking.service.PaymentDeclinedException;
import io.eventim.booking.service.ReservationNotChargeableException;
import io.eventim.booking.service.SeatsLostException;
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

    @ExceptionHandler(CheckoutNotPossibleException.class)
    ProblemDetail checkoutNotPossible(CheckoutNotPossibleException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.CONFLICT, exception.getMessage());
        problem.setTitle("Checkout not possible");
        return problem;
    }

    @ExceptionHandler(PaymentDeclinedException.class)
    ProblemDetail paymentDeclined(PaymentDeclinedException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.PAYMENT_REQUIRED, exception.getMessage());
        problem.setTitle("Payment declined");
        return problem;
    }

    @ExceptionHandler(SeatsLostException.class)
    ProblemDetail seatsLost(SeatsLostException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.CONFLICT, exception.getMessage());
        problem.setTitle("Seats lost before booking");
        return problem;
    }

    @ExceptionHandler(PaymentProviderException.class)
    ProblemDetail paymentProviderUnavailable(PaymentProviderException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.SERVICE_UNAVAILABLE, exception.getMessage());
        problem.setTitle("Payment provider unavailable");
        return problem;
    }

    @ExceptionHandler(ReservationNotChargeableException.class)
    ProblemDetail notChargeable(ReservationNotChargeableException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.INTERNAL_SERVER_ERROR, exception.getMessage());
        problem.setTitle("Reservation cannot be charged");
        return problem;
    }
}
