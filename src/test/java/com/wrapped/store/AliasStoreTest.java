package com.wrapped.store;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.wrapped.sessions.HostAliases;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AliasStoreTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 3);

    @TempDir
    Path dir;

    private static HostAliases.Endpoint at(String host, int port) {
        return new HostAliases.Endpoint(host, port);
    }

    @Test
    void lookupsAreDueWhenMissingOrStale() {
        AliasStore store = AliasStore.load(dir);
        assertEquals(List.of("a.net", "b.net"), store.due(List.of("a.net", "b.net"), TODAY));
        store.record("a.net", Set.of(), TODAY.minusDays(AliasStore.RECHECK_DAYS));
        store.record("b.net", Set.of(), TODAY.minusDays(AliasStore.RECHECK_DAYS + 1));
        assertEquals(List.of("b.net"), store.due(List.of("a.net", "b.net"), TODAY));
        store.record("a.net", Set.of(), TODAY.plusDays(1));
        assertEquals(List.of("a.net", "b.net"), store.due(List.of("a.net", "b.net"), TODAY));
    }

    @Test
    void targetsAccumulateAndSurviveReload() {
        AliasStore store = AliasStore.load(dir);
        store.record("a.net", Set.of(at("old.a.net", 25565)), TODAY.minusDays(30));
        store.record("a.net", Set.of(at("new.a.net", 25565)), TODAY);
        store.save();
        AliasStore back = AliasStore.load(dir);
        assertEquals(Map.of("a.net", Set.of(at("old.a.net", 25565), at("new.a.net", 25565))), back.targets());
        assertEquals(List.of(), back.due(List.of("a.net"), TODAY));
    }
}
