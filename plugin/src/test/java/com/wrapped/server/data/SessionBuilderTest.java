package com.wrapped.server.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SessionBuilderTest {
    private static final LocalDate D = LocalDate.of(2026, 3, 4);

    private static List<Session> build(String... lines) {
        return SessionBuilder.build(ServerLogParser.parse(D, List.of(lines)));
    }

    private static LocalDateTime at(int h, int m) {
        return LocalDateTime.of(D, java.time.LocalTime.of(h, m));
    }

    @Test
    void loginLogoutMakesOneSession() {
        var s = build(
                "[09:59:59 INFO]: UUID of player Steve is 069a79f4-44e9-4726-a5be-fca90e38aaf5",
                "[10:00:00 INFO]: Steve[/1.2.3.4:5] logged in with entity id 1 at (0.0, 0.0, 0.0)",
                "[11:30:00 INFO]: Steve lost connection: Disconnected");
        assertEquals(1, s.size());
        assertEquals(Duration.ofMinutes(90), s.get(0).length());
        assertEquals(UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5"), s.get(0).uuid());
        assertEquals("Steve", s.get(0).name());
    }

    @Test
    void uuidIsNullWithoutUuidLine() {
        var s = build("[10:00:00 INFO]: Steve joined the game", "[10:10:00 INFO]: Steve left the game");
        assertNull(s.get(0).uuid());
    }

    @Test
    void joinLeaveUsedOnlyWithoutLoginLines() {
        var only = build("[10:00:00 INFO]: Steve joined the game", "[11:30:00 INFO]: Steve left the game");
        assertEquals(1, only.size());
        assertEquals(Duration.ofMinutes(90), only.get(0).length());
        var both = build(
                "[10:00:00 INFO]: Steve[/1.2.3.4:5] logged in with entity id 1 at (0.0, 0.0, 0.0)",
                "[10:00:00 INFO]: Steve joined the game",
                "[11:30:00 INFO]: Steve lost connection: Disconnected",
                "[11:30:00 INFO]: Steve left the game");
        assertEquals(1, both.size());
    }

    @Test
    void stopClosesAllOpen() {
        var s = build(
                "[10:00:00 INFO]: Steve joined the game",
                "[10:05:00 INFO]: Alex joined the game",
                "[12:00:00 INFO]: Stopping server");
        assertEquals(2, s.size());
        assertEquals(at(12, 0), s.get(0).end());
        assertEquals(at(12, 0), s.get(1).end());
    }

    @Test
    void fileEndWithoutStopClosesAtLastTimestamp() {
        var s = build(
                "[10:00:00 INFO]: Steve joined the game",
                "[13:07:00 INFO]: <Alex> hello");
        assertEquals(LocalDateTime.of(D, java.time.LocalTime.of(13, 7, 0)), s.get(0).end());
    }

    @Test
    void startWhileOpenClosesPreviousAtStart() {
        var s = build(
                "[10:00:00 INFO]: Steve joined the game",
                "[11:00:00 INFO]: Starting minecraft server version 1.21.4");
        assertEquals(at(11, 0), s.get(0).end());
    }

    @Test
    void secondLoginWithoutLogoutClosesFirst() {
        var s = build(
                "[10:00:00 INFO]: Steve[/1.2.3.4:5] logged in with entity id 1 at (0.0, 0.0, 0.0)",
                "[10:30:00 INFO]: Steve[/1.2.3.4:5] logged in with entity id 2 at (0.0, 0.0, 0.0)",
                "[11:00:00 INFO]: Steve lost connection: Disconnected");
        assertEquals(2, s.size());
        assertEquals(at(10, 30), s.get(0).end());
        assertEquals(at(11, 0), s.get(1).end());
    }

    @Test
    void emptyInputGivesNoSessions() {
        assertEquals(List.of(), SessionBuilder.build(List.of()));
    }
}
