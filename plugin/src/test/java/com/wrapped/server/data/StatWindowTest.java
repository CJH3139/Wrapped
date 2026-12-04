package com.wrapped.server.data;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class StatWindowTest {
    private static final UUID A = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID B = UUID.fromString("00000000-0000-0000-0000-00000000000b");

    private static Map<UUID, StatValues> blocks(long n) {
        return Map.of(A, new StatValues(n, 0, 0, 0, 0, Map.of()));
    }

    private static Snapshot snap(int y, int m, int d, long n) {
        return new Snapshot(LocalDate.of(y, m, d), blocks(n));
    }

    @Test
    void installYearIsAllTime() {
        StatWindow w = StatWindow.resolve(2026, List.of(snap(2026, 6, 10, 100)), blocks(500), LocalDate.of(2026, 12, 1));
        assertEquals(StatWindow.Label.ALL_TIME, w.label());
        assertEquals(blocks(500), w.values());
    }

    @Test
    void yearWithStartSnapshotIsExact() {
        StatWindow w = StatWindow.resolve(2027, List.of(snap(2026, 6, 10, 100), snap(2027, 1, 1, 300)), blocks(500),
                LocalDate.of(2027, 12, 1));
        assertEquals(StatWindow.Label.EXACT, w.label());
        assertEquals(200, w.values().get(A).blocksMined());
        assertEquals(LocalDate.of(2027, 1, 1), w.since());
    }

    @Test
    void lateStartSnapshotKeepsRealDate() {
        StatWindow w = StatWindow.resolve(2027, List.of(snap(2026, 6, 10, 100), snap(2027, 1, 3, 300)), blocks(500),
                LocalDate.of(2027, 12, 1));
        assertEquals(StatWindow.Label.EXACT, w.label());
        assertEquals(LocalDate.of(2027, 1, 3), w.since());
    }

    @Test
    void pastYearUsesNextStart() {
        StatWindow w = StatWindow.resolve(2027,
                List.of(snap(2026, 6, 10, 100), snap(2027, 1, 1, 300), snap(2028, 1, 2, 450)), blocks(900),
                LocalDate.of(2028, 6, 1));
        assertEquals(StatWindow.Label.EXACT, w.label());
        assertEquals(150, w.values().get(A).blocksMined());
    }

    @Test
    void playerMissingFromStartCountsFromZero() {
        Map<UUID, StatValues> current = Map.of(A, new StatValues(500, 0, 0, 0, 0, Map.of()),
                B, new StatValues(70, 0, 0, 0, 0, Map.of()));
        StatWindow w = StatWindow.resolve(2027, List.of(snap(2026, 6, 10, 100), snap(2027, 1, 1, 300)), current,
                LocalDate.of(2027, 12, 1));
        assertEquals(70, w.values().get(B).blocksMined());
        assertEquals(200, w.values().get(A).blocksMined());
    }
}
