package com.wrapped.server.data;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record History(List<Session> logSessions, List<Session> liveSessions,
        Map<LocalDate, Map<String, Integer>> logChat, Map<LocalDate, Boolean> logChatRecognised,
        Map<LocalDate, Map<UUID, Integer>> liveChat, LocalDate installDate, List<LogTail> logTails) {
    public History(List<Session> logSessions, List<Session> liveSessions,
            Map<LocalDate, Map<String, Integer>> logChat, Map<LocalDate, Boolean> logChatRecognised,
            Map<LocalDate, Map<UUID, Integer>> liveChat, LocalDate installDate) {
        this(logSessions, liveSessions, logChat, logChatRecognised, liveChat, installDate, List.of());
    }
}
