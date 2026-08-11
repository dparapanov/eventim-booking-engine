package io.eventim.booking.api;

import io.eventim.booking.service.ReservationService;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1")
public class BookingController {

    private final ReservationService reservations;

    public BookingController(ReservationService reservations) {
        this.reservations = reservations;
    }

    /** Real-time seat availability for an event. */
    @GetMapping("/events/{eventId}/seats")
    public List<SeatView> seats(@PathVariable UUID eventId) {
        return reservations.availability(eventId);
    }

    /** Requests a temporary hold on specific seats. All of them, or none. */
    @PostMapping("/reservations")
    public ResponseEntity<ReservationView> reserve(@Valid @RequestBody CreateReservationRequest request) {
        ReservationView created =
                reservations.hold(request.eventId(), request.seatIds(), request.customerRef());
        return ResponseEntity
                .created(URI.create("/v1/reservations/" + created.reservationId()))
                .body(created);
    }

    /**
     * Current state of a reservation. Needed once checkout can leave a reservation
     * mid-payment, and useful on its own for confirming a hold.
     */
    @GetMapping("/reservations/{reservationId}")
    public ReservationView reservation(@PathVariable UUID reservationId) {
        return reservations.find(reservationId);
    }
}
