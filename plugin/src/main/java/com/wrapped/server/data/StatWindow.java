package com.wrapped.server.data;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public record StatWindow(Map<UUID, StatValues> values, Label label, LocalDate since) {
    public enum Label { EXACT, ALL_TIME }

    public static StatWindow resolve(int year, List<Snapshot> snaps, Map<UUID, StatValues> current, LocalDate today) {
        Optional<Snapshot> start = yearStart(year, snaps);
        if (start.isEmpty()) {
            return new StatWindow(current, Label.ALL_TIME, null);
        }
        Map<UUID, StatValues> end;
        if (year >= today.getYear()) {
            end = current;
        } else {
            Optional<Snapshot> next = yearStart(year + 1, snaps);
            if (next.isEmpty()) {
                return new StatWindow(current, Label.ALL_TIME, null);
            }
            end = next.get().values();
        }
        Map<UUID, StatValues> base = start.get().values();
        Map<UUID, StatValues> out = new HashMap<>();
        end.forEach((id, v) -> out.put(id, v.minus(base.getOrDefault(id, StatValues.ZERO))));
        return new StatWindow(out, Label.EXACT, start.get().date());
    }

    private static Optional<Snapshot> yearStart(int year, List<Snapshot> snaps) {
        return snaps.stream()
                .filter(s -> s.date().getYear() == year)
                .min(Comparator.comparing(Snapshot::date))
                .filter(first -> snaps.stream().anyMatch(s -> s.date().isBefore(first.date())));
    }
}
