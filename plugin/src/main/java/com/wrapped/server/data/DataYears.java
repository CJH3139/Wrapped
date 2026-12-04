package com.wrapped.server.data;

import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.UUID;

public final class DataYears {
    private DataYears() {
    }

    public static SortedSet<Integer> of(History h, List<Snapshot> snapshots) {
        TreeSet<Integer> out = new TreeSet<>();
        if (h != null) {
            for (Session s : h.logSessions()) {
                if (s.start().toLocalDate().isBefore(h.installDate())) {
                    out.add(s.start().getYear());
                }
            }
            for (Session s : h.liveSessions()) {
                out.add(s.start().getYear());
            }
            for (Map.Entry<LocalDate, Map<String, Integer>> e : h.logChat().entrySet()) {
                if (e.getKey().isBefore(h.installDate()) && !e.getValue().isEmpty()
                        && h.logChatRecognised().getOrDefault(e.getKey(), false)) {
                    out.add(e.getKey().getYear());
                }
            }
            for (Map.Entry<LocalDate, Map<UUID, Integer>> e : h.liveChat().entrySet()) {
                if (!e.getValue().isEmpty()) {
                    out.add(e.getKey().getYear());
                }
            }
        }
        for (Snapshot s : snapshots) {
            out.add(s.date().getYear());
        }
        return Collections.unmodifiableSortedSet(out);
    }
}
