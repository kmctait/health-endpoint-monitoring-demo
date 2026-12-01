package com.example.healthdemo.core;

/** Which health endpoint produced a report. */
public enum HealthKind {
    LIVE,
    READY,
    STARTUP,
    DEEP,
    CACHED
}
