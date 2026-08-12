package io.eventim.booking.api;

import io.eventim.booking.client.PaymentSimulation;
import io.eventim.booking.service.Availability;
import io.eventim.booking.service.CheckoutService;
import io.eventim.booking.service.ReservationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1")
@RequiredArgsConstructor
public class BookingController {

    private final ReservationService reservations;
    private final CheckoutService checkout;

    @GetMapping("/events/{eventId}/seats")
    public List<SeatResponseDTO> seats(@PathVariable UUID eventId) {
        Availability availability = reservations.availability(eventId);
        return availability.seats().stream()
                .map(seat -> SeatResponseDTO.of(seat, availability.asOf()))
                .toList();
    }

    @PostMapping("/reservations")
    @ResponseStatus(HttpStatus.CREATED)
    public ReservationResponseDTO reserve(@Valid @RequestBody CreateReservationRequestDTO request) {
        return ReservationResponseDTO.of(
                reservations.hold(request.eventId(), request.seatIds(), request.customerRef()));
    }

    @PostMapping("/checkout")
    public ReservationResponseDTO checkout(
            @Valid @RequestBody CheckoutRequestDTO request,
            @RequestHeader(value = "X-Simulate-Delay-Ms", required = false) String delayMs,
            @RequestHeader(value = "X-Simulate-Failure", required = false) String failure) {
        return ReservationResponseDTO.of(checkout.checkout(request.reservationId(),
                PaymentSimulation.builder().delayMs(delayMs).failure(failure).build()));
    }

    @GetMapping("/reservations/{reservationId}")
    public ReservationResponseDTO reservation(@PathVariable UUID reservationId) {
        return ReservationResponseDTO.of(reservations.find(reservationId));
    }
}
