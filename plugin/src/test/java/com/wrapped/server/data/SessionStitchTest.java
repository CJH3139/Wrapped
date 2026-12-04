package com.wrapped.server.data;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SessionStitchTest {
    private static final UUID STEVE = UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5");
    private static final StatWindow NO_STATS = new StatWindow(Map.of(), StatWindow.Label.ALL_TIME, null);
    private static final Clock DEC = Clock.fixed(Instant.parse("2026-12-01T12:00:00Z"), ZoneOffset.UTC);

    @TempDir
    Path dir;

    private static final List<String> EVENING = List.of(
            "[10:00:00 INFO]: Starting minecraft server version 1.21.4",
            "[22:59:59 INFO]: UUID of player Steve is " + STEVE,
            "[23:00:00 INFO]: Steve[/1.2.3.4:5] logged in with entity id 1 at (0.0, 64.0, 0.0)",
            "[23:00:00 INFO]: Steve joined the game",
            "[23:59:50 INFO]: <Steve> almost midnight");

    private void ingest(HistoryStore store, String name, LocalDate date, List<String> lines) {
        LogIngest.Result r = LogIngest.ingest(date, lines, Set.of());
        store.putFile(name, lines.size(), date, r.sessions(), r.chat(), r.chatRecognised(), r.openAtEnd(),
                r.danglingCloses());
    }

    private long steveMinutes(History h) {
        ServerYear y = ServerYearBuilder.build(2026, h, NO_STATS, Map.of(STEVE, "Steve"), Set.of(), Set.of(),
                LocalDate.of(2026, 12, 1));
        return y.hours().total();
    }

    @Test
    void overnightSessionAcrossFilesIsStitched() {
        HistoryStore store = new HistoryStore(dir, DEC);
        ingest(store, "2026-03-04-1.log.gz", LocalDate.of(2026, 3, 4), EVENING);
        ingest(store, "latest.log", LocalDate.of(2026, 3, 5), List.of(
                "[01:30:00 INFO]: Steve lost connection: Disconnected",
                "[01:30:00 INFO]: Steve left the game",
                "[02:00:00 INFO]: Stopping server"));
        store.flush();
        assertEquals(150, steveMinutes(store.load()));
        assertEquals(150, steveMinutes(new HistoryStore(dir, DEC).load()));
    }

    @Test
    void crashThenRestartIsNotStitched() {
        HistoryStore store = new HistoryStore(dir, DEC);
        ingest(store, "2026-03-04-1.log.gz", LocalDate.of(2026, 3, 4), EVENING);
        ingest(store, "latest.log", LocalDate.of(2026, 3, 5), List.of(
                "[00:10:00 INFO]: Starting minecraft server version 1.21.4",
                "[01:30:00 INFO]: Steve lost connection: Disconnected",
                "[02:00:00 INFO]: Stopping server"));
        assertEquals(59, steveMinutes(store.load()));
    }

    @Test
    void stoppedFileHasNothingOpenAtEnd() {
        LogIngest.Result r = LogIngest.ingest(LocalDate.of(2026, 3, 4), List.of(
                "[10:00:00 INFO]: Steve joined the game",
                "[11:00:00 INFO]: Stopping server"), Set.of());
        assertEquals(List.of(), r.openAtEnd());
        LogIngest.Result tail = LogIngest.ingest(LocalDate.of(2026, 3, 4), List.of(
                "[10:00:00 INFO]: Alex left the game",
                "[10:05:00 INFO]: Steve joined the game",
                "[10:06:00 INFO]: Steve left the game"), Set.of());
        assertEquals(Map.of("Alex", LocalDateTime.of(2026, 3, 4, 10, 0)), tail.danglingCloses());
        assertEquals(List.of(), tail.openAtEnd());
        assertEquals(1, tail.sessions().size());
    }

    @Test
    void oldStoreWithoutEdgeFieldsStillLoads() throws IOException {
        Files.writeString(dir.resolve("history.json"), "{\"installDate\":\"2026-12-01\",\"files\":{\"a.log.gz\":"
                + "{\"size\":1,\"date\":\"2026-03-04\",\"sessions\":[{\"name\":\"Steve\",\"start\":\"2026-03-04T10:00\","
                + "\"end\":\"2026-03-04T11:00\"}],\"chat\":{},\"chatRecognised\":false}},\"live\":[],\"liveChat\":{}}");
        History h = new HistoryStore(dir, DEC).load();
        assertEquals(1, h.logSessions().size());
        assertEquals(List.of(new LogTail(LocalDate.of(2026, 3, 4), "a.log.gz", List.of(), Map.of())), h.logTails());
        assertEquals(60, steveMinutes(h));
    }

    @Test
    void filesAreOrderedByDateThenIndexWithLatestLast() {
        List<LogTail> tails = new java.util.ArrayList<>(List.of(
                new LogTail(LocalDate.of(2026, 3, 5), "latest.log", List.of(), Map.of()),
                new LogTail(LocalDate.of(2026, 3, 5), "2026-03-05-10.log.gz", List.of(), Map.of()),
                new LogTail(LocalDate.of(2026, 3, 5), "2026-03-05-2.log.gz", List.of(), Map.of()),
                new LogTail(LocalDate.of(2026, 3, 4), "2026-03-04-1.log.gz", List.of(), Map.of())));
        tails.sort(SessionStitch.ORDER);
        assertEquals(List.of("2026-03-04-1.log.gz", "2026-03-05-2.log.gz", "2026-03-05-10.log.gz", "latest.log"),
                tails.stream().map(LogTail::file).toList());
    }
}
