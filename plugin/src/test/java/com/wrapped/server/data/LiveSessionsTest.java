package com.wrapped.server.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class LiveSessionsTest {
    private static final UUID A = UUID.randomUUID();
    private static final UUID B = UUID.randomUUID();
    private static final LocalDateTime T = LocalDateTime.of(2026, 11, 2, 10, 0);

    @Test
    void joinThenQuitGivesSession() {
        LiveSessions live = new LiveSessions();
        live.open(A, "Alex", T);
        assertEquals(Optional.of(new Session(A, "Alex", T, T.plusHours(1))), live.close(A, T.plusHours(1)));
        assertTrue(live.close(A, T.plusHours(2)).isEmpty());
    }

    @Test
    void secondJoinKeepsFirstStart() {
        LiveSessions live = new LiveSessions();
        live.open(A, "Alex", T);
        live.open(A, "Alex", T.plusMinutes(5));
        assertEquals(T, live.close(A, T.plusHours(1)).orElseThrow().start());
    }

    @Test
    void clockGoingBackwardsDropsSession() {
        LiveSessions live = new LiveSessions();
        live.open(A, "Alex", T);
        assertTrue(live.close(A, T.minusMinutes(1)).isEmpty());
    }

    @Test
    void closeAllClosesEveryOpenSessionAtOneTime() {
        LiveSessions live = new LiveSessions();
        live.open(A, "Alex", T);
        live.open(B, "Bo", T.plusMinutes(10));
        List<Session> closed = live.closeAll(T.plusHours(2));
        assertEquals(2, closed.size());
        assertTrue(closed.stream().allMatch(s -> s.end().equals(T.plusHours(2))));
        assertEquals(0, live.size());
    }
}
