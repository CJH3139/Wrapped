package com.wrapped.server.data;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class SessionBuilder {
    private SessionBuilder() {
    }

    public record FileSessions(List<Session> sessions, List<Session> openAtEnd,
            Map<String, LocalDateTime> danglingCloses) {
    }

    public static List<Session> build(List<LogLine> oneFile) {
        return buildFile(oneFile).sessions();
    }

    public static FileSessions buildFile(List<LogLine> oneFile) {
        if (oneFile.isEmpty()) {
            return new FileSessions(List.of(), List.of(), Map.of());
        }
        boolean hasLogin = oneFile.stream().anyMatch(l -> l.kind() == LogLine.Kind.LOGIN);
        LogLine.Kind open = hasLogin ? LogLine.Kind.LOGIN : LogLine.Kind.JOIN;
        LogLine.Kind close = hasLogin ? LogLine.Kind.LOGOUT : LogLine.Kind.LEAVE;
        List<Session> out = new ArrayList<>();
        Map<String, LocalDateTime> opened = new LinkedHashMap<>();
        Map<String, UUID> uuids = new HashMap<>();
        Map<String, UUID> openUuids = new HashMap<>();
        Set<String> seen = new HashSet<>();
        Map<String, LocalDateTime> dangling = new LinkedHashMap<>();
        boolean started = false;
        for (LogLine l : oneFile) {
            if (l.kind() == LogLine.Kind.LOGIN || l.kind() == LogLine.Kind.JOIN) {
                seen.add(l.name());
            } else if (!started && (l.kind() == LogLine.Kind.LOGOUT || l.kind() == LogLine.Kind.LEAVE)
                    && !seen.contains(l.name())) {
                dangling.putIfAbsent(l.name(), l.time());
            } else if (l.kind() == LogLine.Kind.START) {
                started = true;
            }
            if (l.kind() == LogLine.Kind.UUID) {
                uuids.put(l.name(), l.uuid());
            } else if (l.kind() == open) {
                closeOne(out, opened, openUuids, l.name(), l.time());
                opened.put(l.name(), l.time());
                openUuids.put(l.name(), uuids.get(l.name()));
            } else if (l.kind() == close) {
                closeOne(out, opened, openUuids, l.name(), l.time());
            } else if (l.kind() == LogLine.Kind.START || l.kind() == LogLine.Kind.STOP) {
                closeAll(out, opened, openUuids, l.time());
            }
        }
        int closedBefore = out.size();
        closeAll(out, opened, openUuids, oneFile.get(oneFile.size() - 1).time());
        List<Session> openAtEnd = List.copyOf(out.subList(closedBefore, out.size()));
        return new FileSessions(out, openAtEnd, dangling);
    }

    private static void closeOne(List<Session> out, Map<String, LocalDateTime> opened, Map<String, UUID> uuids, String name, LocalDateTime end) {
        LocalDateTime start = opened.remove(name);
        if (start != null) {
            out.add(new Session(uuids.remove(name), name, start, end));
        }
    }

    private static void closeAll(List<Session> out, Map<String, LocalDateTime> opened, Map<String, UUID> uuids, LocalDateTime end) {
        for (String name : new ArrayList<>(opened.keySet())) {
            closeOne(out, opened, uuids, name, end);
        }
    }
}
