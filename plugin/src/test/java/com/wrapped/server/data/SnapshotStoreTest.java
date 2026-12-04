package com.wrapped.server.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SnapshotStoreTest {
    @TempDir
    Path dir;

    @Test
    void roundTrip() {
        SnapshotStore store = new SnapshotStore(dir.resolve("snapshots"));
        UUID id = UUID.randomUUID();
        Snapshot b = new Snapshot(LocalDate.of(2027, 1, 1),
                Map.of(id, new StatValues(1, 2, 3, 4, 5, Map.of("minecraft:zombie", 6L))));
        Snapshot a = new Snapshot(LocalDate.of(2026, 6, 10), Map.of());
        store.save(b);
        store.save(a);
        assertEquals(List.of(a, b), store.all());
    }

    @Test
    void corruptFileIsSkipped() throws java.io.IOException {
        SnapshotStore store = new SnapshotStore(dir);
        Snapshot good = new Snapshot(LocalDate.of(2026, 6, 10), Map.of());
        store.save(good);
        java.nio.file.Files.writeString(dir.resolve("2027-01-01.json"), "{\"date\":\"2027-01-01\",\"pla");
        java.nio.file.Files.writeString(dir.resolve("2027-02-01.json"), "{}");
        assertEquals(List.of(good), store.all());
    }

    @Test
    void leftoverTmpFileIsIgnored() throws java.io.IOException {
        SnapshotStore store = new SnapshotStore(dir);
        Snapshot good = new Snapshot(LocalDate.of(2026, 6, 10), Map.of());
        store.save(good);
        java.nio.file.Files.writeString(dir.resolve("2027-01-01.json.tmp"), "{}");
        assertEquals(List.of(good), store.all());
    }

    @Test
    void savingSameDateTwiceOverwrites() {
        SnapshotStore store = new SnapshotStore(dir);
        UUID id = UUID.randomUUID();
        store.save(new Snapshot(LocalDate.of(2026, 6, 10), Map.of()));
        Snapshot second = new Snapshot(LocalDate.of(2026, 6, 10),
                Map.of(id, new StatValues(9, 0, 0, 0, 0, Map.of())));
        store.save(second);
        assertEquals(List.of(second), store.all());
    }

    @Test
    void emptyWhenNoDirectory() {
        assertEquals(List.of(), new SnapshotStore(dir.resolve("none")).all());
    }

    @Test
    void needsYearStart() {
        SnapshotStore store = new SnapshotStore(dir);
        store.save(new Snapshot(LocalDate.of(2026, 6, 10), Map.of()));
        assertTrue(store.needsYearStart(LocalDate.of(2027, 1, 1)));
        store.save(new Snapshot(LocalDate.of(2027, 1, 1), Map.of()));
        assertFalse(store.needsYearStart(LocalDate.of(2027, 1, 1)));
    }
}
