package com.example.healthdemo.core;

import java.util.Arrays;
import java.util.Optional;

/** Dependencies checked by the demo, separated into required and optional. */
public enum Dependency {

    DATABASE("database", "Primary database", true,
            "Required for every order request; a failure makes readiness DOWN."),

    CACHE("cache", "Distributed cache", true,
            "Required for request handling; a slow probe must time out, not hang readiness."),

    PAYMENT_API("payment-api", "Payment provider", false,
            "Optional at the instance level; a failure degrades the service but keeps it in rotation."),

    SEARCH("search", "Search index", false,
            "Optional; search results may be stale while this dependency is unavailable.");

    private final String id;
    private final String displayName;
    private final boolean required;
    private final String description;

    Dependency(String id, String displayName, boolean required, String description) {
        this.id = id;
        this.displayName = displayName;
        this.required = required;
        this.description = description;
    }

    public String id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    public boolean required() {
        return required;
    }

    public String description() {
        return description;
    }

    public static Optional<Dependency> fromId(String id) {
        return Arrays.stream(values())
                .filter(dependency -> dependency.id.equalsIgnoreCase(id)
                        || dependency.name().equalsIgnoreCase(id))
                .findFirst();
    }
}
