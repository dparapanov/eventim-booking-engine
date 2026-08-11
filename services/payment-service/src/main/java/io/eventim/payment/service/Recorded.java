package io.eventim.payment.service;

public record Recorded<T>(T value, boolean created) {
}
