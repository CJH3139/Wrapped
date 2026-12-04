package com.wrapped.server.show;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ViewerStateStoreTest {
    @TempDir
    Path dir;

    private static ViewerState state(UUID id) {
        return new ViewerState(id, "world", 1.5, 64, -3.25, 90f, 12.5f, "SURVIVAL", true, false, 0.2f, 0.1f);
    }

    @Test
    void roundTripAndDelete() {
        ViewerStateStore store = new ViewerStateStore(dir.resolve("viewers"));
        UUID id = UUID.randomUUID();
        store.save(state(id));
        assertEquals(Optional.of(state(id)), store.load(id));
        store.delete(id);
        assertEquals(Optional.empty(), store.load(id));
    }

    @Test
    void pendingListsUnrestored() {
        ViewerStateStore store = new ViewerStateStore(dir);
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        store.save(state(a));
        store.save(state(b));
        store.delete(a);
        assertEquals(Set.of(b), store.pending());
    }

    @Test
    void survivesNewInstance() {
        UUID id = UUID.randomUUID();
        new ViewerStateStore(dir).save(state(id));
        ViewerStateStore again = new ViewerStateStore(dir);
        assertEquals(Optional.of(state(id)), again.load(id));
        assertEquals(Set.of(id), again.pending());
    }

    @Test
    void corruptFileIsAbsentAndNotPending() throws IOException {
        ViewerStateStore store = new ViewerStateStore(dir);
        UUID bad = UUID.randomUUID();
        UUID good = UUID.randomUUID();
        Files.writeString(dir.resolve(bad + ".json"), "{\"uuid\":");
        Files.writeString(dir.resolve("not-a-uuid.json"), "{}");
        store.save(state(good));
        assertEquals(Optional.empty(), store.load(bad));
        assertEquals(Set.of(good), store.pending());
    }

    @Test
    void noDirectoryAndMissingDelete() {
        ViewerStateStore store = new ViewerStateStore(dir.resolve("none"));
        assertTrue(store.pending().isEmpty());
        assertEquals(Optional.empty(), store.load(UUID.randomUUID()));
        store.delete(UUID.randomUUID());
    }
}
