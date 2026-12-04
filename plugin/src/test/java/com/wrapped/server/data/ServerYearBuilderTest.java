package com.wrapped.server.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wrapped.server.data.ServerYear.Ranked;
import com.wrapped.server.data.ServerYear.Source;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ServerYearBuilderTest {
    private static final UUID STEVE = id(1);
    private static final UUID ALEX = id(2);
    private static final UUID ADMIN = id(3);
    private static final UUID GHOST = id(4);
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 20);
    private static final StatWindow NO_STATS = new StatWindow(Map.of(), StatWindow.Label.ALL_TIME, null);
    private static final Map<UUID, String> NAMES = Map.of(STEVE, "Steve", ALEX, "Alex", ADMIN, "Admin");

    private static UUID id(int n) {
        return UUID.fromString("00000000-0000-0000-0000-00000000000" + n);
    }

    private static Session session(UUID uuid, String name, String start, int minutes) {
        LocalDateTime s = LocalDateTime.parse(start);
        return new Session(uuid, name, s, s.plusMinutes(minutes));
    }

    private static History history(String install, List<Session> logs, List<Session> live) {
        return new History(logs, live, Map.of(), Map.of(), Map.of(), LocalDate.parse(install));
    }

    private static ServerYear build(History h, StatWindow w, Set<String> excludedNames) {
        return ServerYearBuilder.build(2026, h, w, NAMES, excludedNames, Set.of(), TODAY);
    }

    private static ServerYear build(History h) {
        return build(h, NO_STATS, Set.of());
    }

    private static StatValues stats(long blocks, long kills, long deaths, long cm, long diamonds,
            Map<String, Long> killedBy) {
        return new StatValues(blocks, kills, deaths, cm, diamonds, killedBy);
    }

    @Test
    void logSessionsBeforeInstallLiveAfter() {
        History h = history("2026-06-01",
                List.of(session(STEVE, "Steve", "2026-05-01T10:00", 120),
                        session(STEVE, "Steve", "2026-06-05T10:00", 60)),
                List.of(session(STEVE, "Steve", "2026-06-05T12:00", 180)));
        ServerYear y = build(h);
        assertEquals(300, y.hours().top().get(0).value());
        assertEquals(300, y.hours().total());
        assertEquals(Source.LOGS, y.hours().source());
        assertEquals(LocalDate.of(2026, 5, 1), y.hours().since());
        assertEquals(LocalDate.of(2026, 5, 1), y.coverageStart());
    }

    @Test
    void liveOnlyYearIsLiveAndFullYearHasNoSince() {
        History h = history("2026-01-01", List.of(), List.of(session(STEVE, "Steve", "2026-01-01T10:00", 60)));
        ServerYear y = build(h);
        assertEquals(Source.LIVE, y.hours().source());
        assertNull(y.hours().since());
    }

    @Test
    void sessionCountsInYearOfItsStart() {
        History h = history("2027-06-01", List.of(session(STEVE, "Steve", "2026-12-31T23:00", 120)), List.of());
        assertEquals(120, build(h).hours().total());
        assertEquals(0, ServerYearBuilder.build(2027, h, NO_STATS, NAMES, Set.of(), Set.of(), TODAY).hours().total());
    }

    @Test
    void peakOnline() {
        History h = history("2026-12-01", List.of(
                session(STEVE, "Steve", "2026-04-02T10:00", 120),
                session(ALEX, "Alex", "2026-04-02T10:30", 60),
                session(ADMIN, "Admin", "2026-04-02T11:00", 30),
                session(STEVE, "Steve", "2026-05-02T10:00", 30)), List.of());
        ServerYear y = build(h);
        assertEquals(3, y.peakOnline());
        assertEquals(LocalDate.of(2026, 4, 2), y.peakDay());
    }

    @Test
    void busiestHourAndDay() {
        History h = history("2026-12-01", List.of(
                session(STEVE, "Steve", "2026-04-02T20:30", 90),
                session(ALEX, "Alex", "2026-04-03T09:00", 30)), List.of());
        ServerYear y = build(h);
        assertEquals(21, y.busiestHour());
        assertEquals(DayOfWeek.THURSDAY, y.busiestDay());
    }

    @Test
    void streak() {
        List<Session> logs = new ArrayList<>();
        for (int d = 1; d <= 5; d++) {
            logs.add(session(STEVE, "Steve", "2026-02-0" + d + "T10:00", 30));
        }
        logs.add(session(STEVE, "Steve", "2026-02-07T10:00", 30));
        ServerYear y = build(history("2026-12-01", logs, List.of()));
        assertEquals(5, y.streak().top().get(0).value());
        assertEquals(5, y.streak().total());
    }

    @Test
    void newPlayers() {
        History h = history("2027-01-01", List.of(
                session(STEVE, "Steve", "2025-12-30T10:00", 30),
                session(STEVE, "Steve", "2026-03-01T10:00", 30),
                session(ALEX, "Alex", "2026-03-02T10:00", 30)), List.of());
        ServerYear y = build(h);
        assertEquals(2, y.uniquePlayers());
        assertEquals(1, y.newPlayers());
    }

    @Test
    void excludedAndNamelessNeverAppear() {
        History h = history("2026-12-01", List.of(
                session(STEVE, "Steve", "2026-03-01T10:00", 30),
                session(ADMIN, "Admin", "2026-03-01T10:00", 600)), List.of());
        Map<UUID, StatValues> values = Map.of(
                STEVE, stats(10, 0, 1, 0, 2, Map.of("minecraft:zombie", 1L)),
                ADMIN, stats(1000, 0, 5, 0, 50, Map.of("minecraft:creeper", 9L)),
                GHOST, stats(5000, 0, 7, 0, 70, Map.of("minecraft:creeper", 9L)));
        ServerYear y = build(h, new StatWindow(values, StatWindow.Label.ALL_TIME, null), Set.of("admin"));
        assertEquals(1, y.uniquePlayers());
        assertEquals(30, y.hours().total());
        assertEquals(List.of("Steve"), y.blocksMined().top().stream().map(Ranked::name).toList());
        assertEquals(10, y.blocksMined().total());
        assertEquals(2, y.diamondsMined());
        assertEquals(1, y.totalDeaths());
        assertEquals("Zombie", y.topKillerMob());
    }

    @Test
    void topIsThreeSortedTiesByName() {
        Map<UUID, String> names = Map.of(id(1), "D", id(2), "B", id(3), "A", id(4), "C");
        Map<UUID, StatValues> values = Map.of(
                id(1), stats(5, 0, 0, 0, 0, Map.of()), id(2), stats(9, 0, 0, 0, 0, Map.of()),
                id(3), stats(9, 0, 0, 0, 0, Map.of()), id(4), stats(1, 0, 0, 0, 0, Map.of()));
        ServerYear y = ServerYearBuilder.build(2026, history("2026-12-01", List.of(), List.of()),
                new StatWindow(values, StatWindow.Label.ALL_TIME, null), names, Set.of(), Set.of(), TODAY);
        assertEquals(List.of("A", "B", "D"), y.blocksMined().top().stream().map(Ranked::name).toList());
        assertEquals(24, y.blocksMined().total());
    }

    @Test
    void zeroValuesDropped() {
        Map<UUID, StatValues> values = Map.of(
                STEVE, stats(0, 0, 0, 0, 0, Map.of()), ALEX, stats(0, 0, 2, 0, 0, Map.of()));
        ServerYear y = build(history("2026-12-01", List.of(), List.of()),
                new StatWindow(values, StatWindow.Label.ALL_TIME, null), Set.of());
        assertEquals(List.of("Alex"), y.deaths().top().stream().map(Ranked::name).toList());
        assertEquals("", y.topKillerMob());
    }

    @Test
    void exactStatsCarrySource() {
        Map<UUID, StatValues> values = Map.of(STEVE, stats(10, 0, 0, 0, 0, Map.of()));
        ServerYear y = build(history("2026-12-01", List.of(), List.of()),
                new StatWindow(values, StatWindow.Label.EXACT, LocalDate.of(2026, 1, 3)), Set.of());
        assertEquals(Source.STATS_EXACT, y.blocksMined().source());
        assertEquals(LocalDate.of(2026, 1, 3), y.blocksMined().since());
        ServerYear all = build(history("2026-12-01", List.of(), List.of()),
                new StatWindow(values, StatWindow.Label.ALL_TIME, null), Set.of());
        assertEquals(Source.STATS_ALL_TIME, all.blocksMined().source());
        assertNull(all.blocksMined().since());
    }

    @Test
    void chatUsesOnlyRecognisedLogDays() {
        LocalDate bad = LocalDate.of(2026, 2, 1);
        LocalDate good = LocalDate.of(2026, 3, 1);
        LocalDate live = LocalDate.of(2026, 7, 1);
        Map<LocalDate, Map<String, Integer>> logChat = new HashMap<>();
        logChat.put(bad, Map.of("Steve", 100));
        logChat.put(good, Map.of("steve", 4, "Nobody", 50));
        History h = new History(List.of(), List.of(), logChat, Map.of(bad, false, good, true),
                Map.of(live, Map.of(STEVE, 6, ADMIN, 9)), LocalDate.of(2026, 6, 1));
        ServerYear y = build(h, NO_STATS, Set.of("admin"));
        assertEquals(10, y.chat().total());
        assertEquals(10, y.chat().top().get(0).value());
        assertEquals(Source.LOGS, y.chat().source());
        assertEquals(good, y.chat().since());
        assertEquals(good, y.coverageStart());
    }

    @Test
    void nullUuidSessionsResolveByNameAndUnresolvedDropped() {
        History h = history("2026-12-01", List.of(
                session(null, "STEVE", "2026-03-01T10:00", 30),
                session(null, "Stranger", "2026-03-01T10:00", 30)), List.of());
        ServerYear y = build(h);
        assertEquals(1, y.uniquePlayers());
        assertEquals(STEVE, y.hours().top().get(0).uuid());
    }

    @Test
    void emptyHistoryHasNoCoverage() {
        ServerYear y = build(history("2026-12-01", List.of(), List.of()));
        assertNull(y.coverageStart());
        assertNull(y.peakDay());
        assertNull(y.busiestDay());
        assertTrue(y.hours().top().isEmpty());
    }

    @Test
    void negativeSessionsCountAsZero() {
        LocalDateTime start = LocalDateTime.of(2026, 11, 1, 1, 59);
        History h = history("2026-12-01", List.of(new Session(STEVE, "Steve", start, start.minusMinutes(59)),
                session(ALEX, "Alex", "2026-11-02T10:00", 30)), List.of());
        ServerYear y = build(h);
        assertEquals(30, y.hours().total());
        assertEquals(List.of(new Ranked(ALEX, "Alex", 30)), y.longestSession().top());
    }

    @Test
    void onlyZeroLengthSessionsLeaveNoPeakDay() {
        History h = history("2026-12-01", List.of(session(STEVE, "Steve", "2026-04-02T10:00", 0)), List.of());
        ServerYear y = build(h);
        assertEquals(1, y.uniquePlayers());
        assertNull(y.peakDay());
        assertEquals(0, y.peakOnline());
    }
}
