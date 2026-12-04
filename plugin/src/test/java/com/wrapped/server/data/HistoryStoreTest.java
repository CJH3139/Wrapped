package com.wrapped.server.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HistoryStoreTest {
    @TempDir
    Path dir;

    private static Clock clockOn(String date) {
        return Clock.fixed(Instant.parse(date + "T12:00:00Z"), ZoneOffset.UTC);
    }

    private static Session session(UUID id, String name, int day) {
        return new Session(id, name, LocalDateTime.of(2026, 3, day, 10, 0), LocalDateTime.of(2026, 3, day, 11, 30));
    }

    @Test
    void installDateWrittenOnce() {
        assertEquals(LocalDate.of(2026, 3, 4), new HistoryStore(dir, clockOn("2026-03-04")).installDate());
        assertEquals(LocalDate.of(2026, 3, 4), new HistoryStore(dir, clockOn("2026-09-09")).installDate());
    }

    @Test
    void fileEntrySurvivesWithoutLog() {
        HistoryStore store = new HistoryStore(dir, clockOn("2026-03-04"));
        List<Session> sessions = List.of(session(UUID.randomUUID(), "Alex", 1), session(null, "Bob", 2));
        LocalDate day = LocalDate.of(2026, 3, 2);
        store.putFile("2026-03-02-1.log.gz", 100, day, sessions, Map.of("Alex", 3), true);
        store.flush();
        History h = new HistoryStore(dir, clockOn("2026-09-09")).load();
        assertEquals(sessions, h.logSessions());
        assertEquals(Map.of(day, Map.of("Alex", 3)), h.logChat());
        assertEquals(Map.of(day, true), h.logChatRecognised());
        assertTrue(new HistoryStore(dir, clockOn("2026-09-09")).hasFile("2026-03-02-1.log.gz", 100));
    }

    @Test
    void sameNameDifferentSizeIsReparsed() {
        HistoryStore store = new HistoryStore(dir, clockOn("2026-03-04"));
        LocalDate day = LocalDate.of(2026, 3, 4);
        store.putFile("latest.log", 5, day, List.of(session(null, "Old", 1)), Map.of("Old", 1), true);
        assertTrue(store.hasFile("latest.log", 5));
        assertFalse(store.hasFile("latest.log", 10));
        store.putFile("latest.log", 10, day, List.of(session(null, "New", 2)), Map.of("New", 2), true);
        History h = store.load();
        assertEquals(List.of(session(null, "New", 2)), h.logSessions());
        assertEquals(Map.of(day, Map.of("New", 2)), h.logChat());
    }

    @Test
    void liveRecordsRoundTrip() {
        HistoryStore store = new HistoryStore(dir, clockOn("2026-03-04"));
        UUID id = UUID.randomUUID();
        LocalDate day = LocalDate.of(2026, 3, 5);
        Session s = session(id, "Alex", 5);
        store.recordSession(s);
        store.recordChat(id, "Alex", day);
        store.recordChat(id, "Alex", day);
        store.flush();
        History h = new HistoryStore(dir, clockOn("2026-09-09")).load();
        assertEquals(List.of(s), h.liveSessions());
        assertEquals(Map.of(day, Map.of(id, 2)), h.liveChat());
        assertEquals(LocalDate.of(2026, 3, 4), h.installDate());
    }

    @Test
    void corruptStoreIsMovedAsideAndTreatedAsEmpty() throws IOException {
        Files.writeString(dir.resolve("history.json"), "{\"installDate\":\"2026-0");
        HistoryStore store = new HistoryStore(dir, clockOn("2026-05-05"));
        assertTrue(Files.exists(dir.resolve("history.json.corrupt")));
        assertFalse(store.hasFile("latest.log", 1));
        assertEquals(List.of(), store.load().logSessions());
        assertEquals(LocalDate.of(2026, 5, 5), store.installDate());
    }

    @Test
    void changesAreNotOnDiskBeforeFlush() {
        HistoryStore store = new HistoryStore(dir, clockOn("2026-03-04"));
        store.recordSession(session(null, "Bob", 3));
        assertEquals(List.of(), new HistoryStore(dir, clockOn("2026-03-04")).load().liveSessions());
        store.flush();
        assertEquals(1, new HistoryStore(dir, clockOn("2026-03-04")).load().liveSessions().size());
    }

    @Test
    void flushWithoutChangesDoesNotRewrite() throws IOException {
        HistoryStore store = new HistoryStore(dir, clockOn("2026-03-04"));
        Path file = dir.resolve("history.json");
        Files.setLastModifiedTime(file, java.nio.file.attribute.FileTime.fromMillis(1000));
        store.flush();
        assertEquals(1000, Files.getLastModifiedTime(file).toMillis());
        store.recordSession(session(null, "Bob", 3));
        store.flush();
        assertTrue(Files.getLastModifiedTime(file).toMillis() > 1000);
    }
}
