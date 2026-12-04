package com.wrapped.server.data;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.UUID;

public record Session(UUID uuid, String name, LocalDateTime start, LocalDateTime end) {
    public Duration length() {
        return Duration.between(start, end);
    }
}
