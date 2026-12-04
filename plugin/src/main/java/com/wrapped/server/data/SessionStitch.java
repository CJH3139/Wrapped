package com.wrapped.server.data;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class SessionStitch {
    private static final Pattern INDEX = Pattern.compile("-(\\d+)\\.log(?:\\.gz)?$");

    public static final Comparator<LogTail> ORDER = Comparator.comparing(LogTail::date)
            .thenComparing(t -> LogIngest.LATEST.equals(t.file()))
            .thenComparingLong(t -> index(t.file()))
            .thenComparing(LogTail::file);

    private SessionStitch() {
    }

    public static List<Session> stitch(List<Session> logSessions, List<LogTail> tails) {
        List<LogTail> ordered = new ArrayList<>(tails);
        ordered.sort(ORDER);
        Map<Session, Session> replaced = new HashMap<>();
        for (int i = 1; i < ordered.size(); i++) {
            Map<String, LocalDateTime> closes = new HashMap<>();
            ordered.get(i).danglingCloses().forEach((name, at) -> closes.put(name.toLowerCase(Locale.ROOT), at));
            for (Session s : ordered.get(i - 1).openAtEnd()) {
                LocalDateTime close = closes.get(s.name().toLowerCase(Locale.ROOT));
                if (close != null && !close.isBefore(s.end())) {
                    replaced.put(s, new Session(s.uuid(), s.name(), s.start(), close));
                }
            }
        }
        if (replaced.isEmpty()) {
            return logSessions;
        }
        List<Session> out = new ArrayList<>(logSessions.size());
        for (Session s : logSessions) {
            out.add(replaced.getOrDefault(s, s));
        }
        return out;
    }

    private static long index(String file) {
        Matcher m = INDEX.matcher(file);
        if (!m.find()) {
            return Long.MAX_VALUE;
        }
        try {
            return Long.parseLong(m.group(1));
        } catch (NumberFormatException e) {
            return Long.MAX_VALUE;
        }
    }
}
