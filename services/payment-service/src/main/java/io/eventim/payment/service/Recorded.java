package io.eventim.payment.service;

import lombok.Builder;

@Builder
public record Recorded<T>(T value, boolean created) {
}
