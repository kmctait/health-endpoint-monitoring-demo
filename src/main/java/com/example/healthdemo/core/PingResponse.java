package com.example.healthdemo.core;

import java.time.Instant;
import java.util.UUID;

/** Self-test response that changes each call, letting agents verify they
 * are talking to the expected, live application. */
public record PingResponse(
        String status,
        String instanceId,
        UUID nonce,
        Instant time) {
}
