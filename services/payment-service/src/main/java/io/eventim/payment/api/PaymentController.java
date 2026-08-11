package io.eventim.payment.api;

import io.eventim.payment.domain.Payment;
import io.eventim.payment.domain.Refund;
import io.eventim.payment.service.PaymentService;
import io.eventim.payment.service.Recorded;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1")
@RequiredArgsConstructor
public class PaymentController {

    private final PaymentService payments;

    @PostMapping("/payments")
    public ResponseEntity<PaymentResponseDTO> charge(
            @Valid @RequestBody ChargeRequestDTO request,
            @RequestHeader(value = SimulationHeaders.FAILURE, required = false) String simulate) {
        Recorded<Payment> outcome = payments.charge(
                request.reservationId(), request.amountMinor(), request.currency(),
                SimulationHeaders.FAILURE_DECLINE.equalsIgnoreCase(simulate));
        return respond(PaymentResponseDTO.of(outcome.value()), outcome.created());
    }

    @PostMapping("/refunds")
    public ResponseEntity<RefundResponseDTO> refund(@Valid @RequestBody RefundRequestDTO request) {
        Recorded<Refund> outcome = payments.refund(request.reservationId(), request.reason());
        return respond(RefundResponseDTO.of(outcome.value()), outcome.created());
    }

    private <T> ResponseEntity<T> respond(T body, boolean created) {
        return ResponseEntity.status(created ? HttpStatus.CREATED : HttpStatus.OK).body(body);
    }
}
