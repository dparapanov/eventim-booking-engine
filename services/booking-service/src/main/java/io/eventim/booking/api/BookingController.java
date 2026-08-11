package io.eventim.booking.api;

import io.eventim.booking.service.ReservationService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1")
public class BookingController {

    private final ReservationService reservations;

    public BookingController(ReservationService reservations) {
        this.reservations = reservations;
    }

    @GetMapping("/events/{eventId}/seats")
    public List<SeatView> seats(@PathVariable UUID eventId) {
        return reservations.availability(eventId);
    }

    @PostMapping("/reservations")
    @ResponseStatus(HttpStatus.CREATED)
    public ReservationView reserve(@Valid @RequestBody CreateReservationRequest request) {
        return reservations.hold(request.eventId(), request.seatIds(), request.customerRef());
    }

    @GetMapping("/reservations/{reservationId}")
    public ReservationView reservation(@PathVariable UUID reservationId) {
        return reservations.find(reservationId);
    }
}
