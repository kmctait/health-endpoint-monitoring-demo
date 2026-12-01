package com.example.healthdemo.core;

/** Runtime view of a simulated dependency, used by the dashboard controls. */
public record DependencyView(
        String id,
        String name,
        boolean required,
        DependencyMode mode,
        long baseLatencyMs,
        long slowLatencyMs,
        long timeoutMs,
        long degradedLatencyMs,
        String description) {
}
