package com.wrapped.server.data;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

public record Snapshot(LocalDate date, Map<UUID, StatValues> values) {
}
