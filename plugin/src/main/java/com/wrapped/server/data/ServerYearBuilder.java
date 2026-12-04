package com.wrapped.server.data;

import com.wrapped.server.data.ServerYear.Ranked;
import com.wrapped.server.data.ServerYear.Source;
import com.wrapped.server.data.ServerYear.Stat;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.ToLongFunction;

public final class ServerYearBuilder {
    private static final int PODIUM = 3;

    private record Played(UUID uuid, LocalDateTime start, LocalDateTime end, boolean fromLog) {
        long minutes() {
            return Math.max(0, Duration.between(start, end).toMinutes());
        }
    }

    private record Presence(int busiestHour, DayOfWeek busiestDay, LocalDate peakDay, int peakOnline) {
    }

    private record ChatResult(Stat stat, LocalDate first) {
    }

    private final int year;
    private final History history;
    private final StatWindow window;
    private final Map<UUID, String> names;
    private final Map<String, UUID> byName = new HashMap<>();
    private final Set<String> excludedNamesLower;
    private final Set<UUID> excludedUuids;
    private final LocalDate yearStart;
    private final List<Played> all = new ArrayList<>();
    private final List<Played> inYear = new ArrayList<>();

    private ServerYearBuilder(int year, History history, StatWindow window, Map<UUID, String> userCache,
            Set<String> excludedNamesLower, Set<UUID> excludedUuids) {
        this.year = year;
        this.history = history;
        this.window = window;
        this.names = new HashMap<>(userCache);
        this.excludedNamesLower = excludedNamesLower;
        this.excludedUuids = excludedUuids;
        this.yearStart = LocalDate.of(year, 1, 1);
    }

    public static ServerYear build(int year, History h, StatWindow w, Map<UUID, String> names,
            Set<String> excludedNamesLower, Set<UUID> excludedUuids, LocalDate today) {
        ServerYearBuilder b = new ServerYearBuilder(year, h, w, names, excludedNamesLower, excludedUuids);
        b.collectSessions();
        return b.assemble();
    }

    private void collectSessions() {
        List<Session> logSessions = SessionStitch.stitch(history.logSessions(), history.logTails());
        List<Session> sessions = new ArrayList<>(logSessions);
        sessions.addAll(history.liveSessions());
        sessions.sort(Comparator.comparing(Session::start));
        for (Session s : sessions) {
            if (s.uuid() != null && s.name() != null) {
                names.put(s.uuid(), s.name());
            }
        }
        names.forEach((id, name) -> byName.put(name.toLowerCase(Locale.ROOT), id));
        for (Session s : logSessions) {
            if (s.start().toLocalDate().isBefore(history.installDate())) {
                addSession(s, true);
            }
        }
        for (Session s : history.liveSessions()) {
            if (!s.start().toLocalDate().isBefore(history.installDate())) {
                addSession(s, false);
            }
        }
    }

    private void addSession(Session s, boolean fromLog) {
        UUID id = s.uuid() != null ? s.uuid() : byName.get(s.name().toLowerCase(Locale.ROOT));
        if (id == null || !allowed(id)) {
            return;
        }
        LocalDateTime end = s.end().isBefore(s.start()) ? s.start() : s.end();
        Played p = new Played(id, s.start(), end, fromLog);
        all.add(p);
        if (s.start().getYear() == year) {
            inYear.add(p);
        }
    }

    private boolean allowed(UUID id) {
        String name = names.get(id);
        return name != null && !excludedUuids.contains(id)
                && !excludedNamesLower.contains(name.toLowerCase(Locale.ROOT));
    }

    private ServerYear assemble() {
        Presence presence = presence();
        Map<UUID, StatValues> stats = allowedStats();
        LocalDate sessionSince = sinceOf(earliestSessionDate());
        ChatResult chat = chat();
        return new ServerYear(year, hours(sessionSince), longestSession(sessionSince),
                statFile(stats, StatValues::blocksMined), statFile(stats, StatValues::mobKills),
                statFile(stats, StatValues::distanceCm), chat.stat(), statFile(stats, StatValues::deaths),
                streak(sessionSince), uniquePlayers(), newPlayers(), presence.peakDay(), presence.peakOnline(),
                presence.busiestHour(), presence.busiestDay(), sum(stats, StatValues::diamondsMined),
                sum(stats, StatValues::deaths), topKillerMob(stats),
                earlier(earliestSessionDate(), chat.first()));
    }

    private Presence presence() {
        long[] hours = new long[24];
        long[] days = new long[7];
        List<Object[]> events = new ArrayList<>();
        for (Played p : inYear) {
            LocalDateTime cursor = p.start();
            while (cursor.isBefore(p.end())) {
                LocalDateTime next = cursor.truncatedTo(ChronoUnit.HOURS).plusHours(1);
                if (next.isAfter(p.end())) {
                    next = p.end();
                }
                long seconds = Duration.between(cursor, next).getSeconds();
                hours[cursor.getHour()] += seconds;
                days[cursor.getDayOfWeek().getValue() - 1] += seconds;
                cursor = next;
            }
            events.add(new Object[] {p.start(), 1});
            events.add(new Object[] {p.end(), -1});
        }
        events.sort(Comparator.<Object[], LocalDateTime>comparing(e -> (LocalDateTime) e[0])
                .thenComparingInt(e -> (Integer) e[1]));
        int online = 0;
        int peak = 0;
        LocalDate peakDay = null;
        for (Object[] e : events) {
            online += (Integer) e[1];
            if (online > peak) {
                peak = online;
                peakDay = ((LocalDateTime) e[0]).toLocalDate();
            }
        }
        int hour = argMax(hours);
        int day = argMax(days);
        return new Presence(Math.max(hour, 0), day < 0 ? null : DayOfWeek.of(day + 1), peakDay, peak);
    }

    private static int argMax(long[] values) {
        int best = -1;
        long max = 0;
        for (int i = 0; i < values.length; i++) {
            if (values[i] > max) {
                max = values[i];
                best = i;
            }
        }
        return best;
    }

    private Stat hours(LocalDate since) {
        Map<UUID, Long> minutes = new HashMap<>();
        for (Played p : inYear) {
            minutes.merge(p.uuid(), p.minutes(), Long::sum);
        }
        return ranked(minutes, sumOf(minutes), sessionSource(), since);
    }

    private Stat longestSession(LocalDate since) {
        Map<UUID, Long> longest = new HashMap<>();
        for (Played p : inYear) {
            longest.merge(p.uuid(), p.minutes(), Math::max);
        }
        return ranked(longest, maxOf(longest), sessionSource(), since);
    }

    private Stat streak(LocalDate since) {
        Map<UUID, Set<LocalDate>> days = new HashMap<>();
        LocalDate yearEnd = LocalDate.of(year, 12, 31);
        for (Played p : inYear) {
            Set<LocalDate> set = days.computeIfAbsent(p.uuid(), k -> new HashSet<>());
            LocalDate last = p.end().toLocalDate().isAfter(yearEnd) ? yearEnd : p.end().toLocalDate();
            for (LocalDate d = p.start().toLocalDate(); !d.isAfter(last); d = d.plusDays(1)) {
                set.add(d);
            }
        }
        Map<UUID, Long> runs = new HashMap<>();
        days.forEach((id, set) -> runs.put(id, longestRun(set)));
        return ranked(runs, maxOf(runs), sessionSource(), since);
    }

    private Source sessionSource() {
        return inYear.stream().anyMatch(Played::fromLog) ? Source.LOGS : Source.LIVE;
    }

    private static long longestRun(Set<LocalDate> days) {
        long best = 0;
        for (LocalDate d : days) {
            if (days.contains(d.minusDays(1))) {
                continue;
            }
            long len = 1;
            while (days.contains(d.plusDays(len))) {
                len++;
            }
            best = Math.max(best, len);
        }
        return best;
    }

    private ChatResult chat() {
        Map<UUID, Long> counts = new HashMap<>();
        LocalDate first = null;
        boolean logs = false;
        for (Map.Entry<LocalDate, Map<String, Integer>> day : history.logChat().entrySet()) {
            LocalDate date = day.getKey();
            if (date.getYear() != year || !date.isBefore(history.installDate())
                    || !history.logChatRecognised().getOrDefault(date, false)) {
                continue;
            }
            logs = true;
            first = earlier(first, date);
            day.getValue().forEach((name, n) -> {
                UUID id = byName.get(name.toLowerCase(Locale.ROOT));
                if (id != null && allowed(id)) {
                    counts.merge(id, (long) n, Long::sum);
                }
            });
        }
        for (Map.Entry<LocalDate, Map<UUID, Integer>> day : history.liveChat().entrySet()) {
            LocalDate date = day.getKey();
            if (date.getYear() != year || date.isBefore(history.installDate())) {
                continue;
            }
            first = earlier(first, date);
            day.getValue().forEach((id, n) -> {
                if (allowed(id)) {
                    counts.merge(id, (long) n, Long::sum);
                }
            });
        }
        Stat stat = ranked(counts, sumOf(counts), logs ? Source.LOGS : Source.LIVE, sinceOf(first));
        return new ChatResult(stat, first);
    }

    private Stat statFile(Map<UUID, StatValues> stats, ToLongFunction<StatValues> field) {
        Map<UUID, Long> values = new HashMap<>();
        stats.forEach((id, v) -> values.put(id, field.applyAsLong(v)));
        boolean exact = window.label() == StatWindow.Label.EXACT;
        return ranked(values, sumOf(values), exact ? Source.STATS_EXACT : Source.STATS_ALL_TIME,
                exact ? sinceOf(window.since()) : null);
    }

    private Map<UUID, StatValues> allowedStats() {
        Map<UUID, StatValues> out = new HashMap<>();
        window.values().forEach((id, v) -> {
            if (allowed(id)) {
                out.put(id, v);
            }
        });
        return out;
    }

    private static long sum(Map<UUID, StatValues> stats, ToLongFunction<StatValues> field) {
        return stats.values().stream().mapToLong(field).sum();
    }

    private static String topKillerMob(Map<UUID, StatValues> stats) {
        Map<String, Long> totals = new HashMap<>();
        stats.values().forEach(v -> v.killedBy().forEach((k, n) -> totals.merge(k, n, Long::sum)));
        return totals.entrySet().stream()
                .filter(e -> e.getValue() > 0)
                .min(Map.Entry.<String, Long>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .map(e -> mobName(e.getKey()))
                .orElse("");
    }

    private static String mobName(String key) {
        String bare = key.startsWith("minecraft:") ? key.substring("minecraft:".length()) : key;
        List<String> words = new ArrayList<>();
        for (String word : bare.split("_")) {
            if (!word.isEmpty()) {
                words.add(Character.toUpperCase(word.charAt(0)) + word.substring(1));
            }
        }
        return String.join(" ", words);
    }

    private long uniquePlayers() {
        return inYear.stream().map(Played::uuid).distinct().count();
    }

    private long newPlayers() {
        Map<UUID, LocalDateTime> firsts = new HashMap<>();
        for (Played p : all) {
            firsts.merge(p.uuid(), p.start(), (a, b) -> a.isBefore(b) ? a : b);
        }
        return firsts.values().stream().filter(t -> t.getYear() == year).count();
    }

    private LocalDate earliestSessionDate() {
        return inYear.stream().map(p -> p.start().toLocalDate()).min(Comparator.naturalOrder()).orElse(null);
    }

    private LocalDate sinceOf(LocalDate first) {
        return first != null && first.isAfter(yearStart) ? first : null;
    }

    private static LocalDate earlier(LocalDate a, LocalDate b) {
        if (a == null) {
            return b;
        }
        return b == null || a.isBefore(b) ? a : b;
    }

    private static long sumOf(Map<UUID, Long> values) {
        return values.values().stream().filter(v -> v > 0).mapToLong(Long::longValue).sum();
    }

    private static long maxOf(Map<UUID, Long> values) {
        return values.values().stream().mapToLong(Long::longValue).max().orElse(0);
    }

    private Stat ranked(Map<UUID, Long> values, long total, Source source, LocalDate since) {
        List<Ranked> top = values.entrySet().stream()
                .filter(e -> e.getValue() > 0)
                .map(e -> new Ranked(e.getKey(), names.get(e.getKey()), e.getValue()))
                .sorted(Comparator.comparingLong(Ranked::value).reversed().thenComparing(Ranked::name))
                .limit(PODIUM)
                .toList();
        return new Stat(top, total, source, since);
    }
}
