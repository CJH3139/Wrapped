package com.wrapped.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wrapped.sessions.Session;
import com.wrapped.stats.FileRecord;
import com.wrapped.stats.FileRecords;
import com.wrapped.store.ScanStore;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ScanViewTest {
    private static final String NAME = "iCJH";
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 10);
    private static final LocalDate MARCH_1 = LocalDate.of(2026, 3, 1);
    private static final LocalDate MARCH_2 = LocalDate.of(2026, 3, 2);
    private static final List<String> PLAY = List.of(
            "[10:00:00] [main/INFO]: Setting user: iCJH",
            "[10:00:05] [Render thread/INFO]: Connecting to minehut.com, 25565",
            "[11:00:00] [Render thread/INFO]: Stopping!");
    private static final List<String> BEFORE_MIDNIGHT = List.of(
            "[22:00:00] [main/INFO]: Setting user: iCJH",
            "[22:00:05] [Render thread/INFO]: Connecting to minehut.com, 25565",
            "[23:59:59] [Render thread/INFO]: x");
    private static final List<String> AFTER_MIDNIGHT = List.of(
            "[00:00:00] [Render thread/INFO]: y",
            "[00:10:00] [Render thread/INFO]: Connecting to hypixel.net, 25565",
            "[01:00:00] [Render thread/INFO]: Stopping!");

    @TempDir
    Path home;

    private ScanStore store;

    @BeforeEach
    void setUp() {
        store = ScanStore.load(home, UUID.randomUUID());
    }

    private static FileRecord record(String fingerprint, String fileName, LocalDate date, List<String> lines) {
        return FileRecords.parse(fileName, false, fingerprint, date, lines, NAME);
    }

    private static long millis(LocalDate date, int hour) {
        return date.atTime(hour, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    private void put(String key, String launcher, String gameDir, String label, Map<String, FileRecord> byName,
            Map<String, Long> modified) {
        Map<String, ScanStore.FileEntry> files = new LinkedHashMap<>();
        byName.forEach((name, record) -> {
            store.putRecord(record);
            files.put(name, new ScanStore.FileEntry(10, modified.getOrDefault(name, 0L), record.fingerprint()));
        });
        store.putSource(key, new ScanStore.SourceEntry(launcher, false, "/path/" + key, gameDir, label, files));
    }

    private void put(String key, String gameDir, Map<String, FileRecord> byName) {
        put(key, "Prism Launcher", gameDir, key, byName, Map.of());
    }

    private ScanView view(Predicate<String> declined, Predicate<String> merged, Set<String> own) {
        return new ScanView(store, declined, merged, own);
    }

    private ScanView plain() {
        return view(k -> false, k -> false, Set.of());
    }

    private static List<String> fingerprints(List<FileRecord> records) {
        return records.stream().map(FileRecord::fingerprint).toList();
    }

    @Test
    void ownLogFoldersAreNeverEnabled() {
        put("own", "game", Map.of("2026-03-01-1.log.gz", record("fp1", "2026-03-01-1.log.gz", MARCH_1, PLAY)));
        store.setToggle("own", true);
        ScanView view = view(k -> false, k -> false, Set.of("own"));
        assertFalse(view.enabled("own"));
        FileRecord fresh = record("fp2", "latest.log", TODAY, PLAY);
        assertEquals(List.of(), view.records(Map.of("own", Map.of("latest.log", fresh))));
        ScanView.Row row = view.rows().get(0);
        assertEquals(ScanView.State.THIS_INSTANCE, row.state());
        assertFalse(row.on());
    }

    @Test
    void declinedGameDirStartsOffAndCanBeTurnedOn() {
        put("a", "declined", Map.of("2026-03-01-1.log.gz", record("fp1", "2026-03-01-1.log.gz", MARCH_1, PLAY)));
        ScanView view = view("declined"::equals, k -> false, Set.of());
        assertFalse(view.enabled("a"));
        assertEquals(List.of(), view.records(Map.of()));
        assertEquals(ScanView.State.DECLINED, view.rows().get(0).state());
        assertFalse(view.rows().get(0).on());
        store.setToggle("a", true);
        assertTrue(view.enabled("a"));
        assertEquals(List.of("fp1"), fingerprints(view.records(Map.of())));
        assertEquals(ScanView.State.NORMAL, view.rows().get(0).state());
        assertTrue(view.rows().get(0).on());
    }

    @Test
    void oneClientClusterSourcesFollowSharedGameDirDecline() {
        String shared = "e:\\oneclient\\.minecraft";
        put("e:\\oneclient\\.minecraft\\logs", shared, Map.of("2026-03-01-1.log.gz", record("fp1", "2026-03-01-1.log.gz", MARCH_1, PLAY)));
        put("e:\\oneclient\\clusters\\a\\logs", shared, Map.of("2026-03-01-2.log.gz", record("fp2", "2026-03-01-2.log.gz", MARCH_1, PLAY)));
        put("e:\\oneclient\\clusters\\b\\logs", shared, Map.of("2026-03-01-3.log.gz", record("fp3", "2026-03-01-3.log.gz", MARCH_1, PLAY)));
        put("c:\\kite\\logs", "", Map.of("2026-03-01-4.log.gz", record("fp4", "2026-03-01-4.log.gz", MARCH_1, PLAY)));
        ScanView view = view(shared::equals, k -> false, Set.of());
        assertFalse(view.enabled("e:\\oneclient\\clusters\\a\\logs"));
        assertFalse(view.enabled("e:\\oneclient\\clusters\\b\\logs"));
        assertFalse(view.enabled("e:\\oneclient\\.minecraft\\logs"));
        assertTrue(view.enabled("c:\\kite\\logs"));
        assertEquals(List.of("fp4"), fingerprints(view.records(Map.of())));
    }

    @Test
    void sourceWithoutGameDirCannotBeDeclined() {
        put("kite", "", Map.of("2026-03-01-1.log.gz", record("fp1", "2026-03-01-1.log.gz", MARCH_1, PLAY)));
        ScanView view = view(k -> true, k -> true, Set.of());
        assertTrue(view.enabled("kite"));
        assertEquals(List.of("fp1"), fingerprints(view.records(Map.of())));
        assertEquals(ScanView.State.NORMAL, view.rows().get(0).state());
        assertTrue(view.rows().get(0).on());
    }

    @Test
    void sameLogInTwoSourcesCountsOnce() {
        FileRecord shared = record("fp1", "2026-03-01-1.log.gz", MARCH_1, PLAY);
        put("a", "ga", Map.of("2026-03-01-1.log.gz", shared));
        put("b", "gb", Map.of("2026-03-01-1.log.gz", shared, "2026-03-01-2.log.gz",
                record("fp2", "2026-03-01-2.log.gz", MARCH_1, PLAY)));
        List<FileRecord> records = plain().records(Map.of("c", Map.of("latest.log", shared)));
        assertEquals(List.of("fp1", "fp2"), fingerprints(records));
    }

    @Test
    void headerlessCopyNeverBeatsAttributedCopy() {
        for (List<String> keys : List.of(List.of("a", "b"), List.of("b", "a"))) {
            store = ScanStore.load(home.resolve(keys.get(0)), UUID.randomUUID());
            FileRecord before = record("fpP", "2026-03-01-1.log.gz", MARCH_1, BEFORE_MIDNIGHT);
            FileRecord after = record("fpF", "2026-03-02-1.log.gz", MARCH_2, AFTER_MIDNIGHT);
            put(keys.get(0), "g0", Map.of("2026-03-01-1.log.gz", before, "2026-03-02-1.log.gz", after));
            put(keys.get(1), "g1", Map.of("2026-03-02-1.log.gz", after));
            List<FileRecord> records = plain().records(Map.of());
            assertEquals(2, records.size());
            FileRecord counted = records.stream().filter(r -> r.fingerprint().equals("fpF")).findFirst().orElseThrow();
            assertEquals(2, counted.sessions().size());
            assertTrue(counted.sessions().stream().allMatch(s -> s.account().equals(NAME)), keys.toString());
        }
    }

    @Test
    void foldersAreNeverMixedForStitching() {
        put("a", "ga", Map.of("2026-03-01-1.log.gz", record("fpP", "2026-03-01-1.log.gz", MARCH_1, BEFORE_MIDNIGHT)));
        put("b", "gb", Map.of("2026-03-02-1.log.gz", record("fpF", "2026-03-02-1.log.gz", MARCH_2, AFTER_MIDNIGHT)));
        List<FileRecord> records = plain().records(Map.of());
        FileRecord alone = records.stream().filter(r -> r.fingerprint().equals("fpF")).findFirst().orElseThrow();
        assertEquals(1, alone.sessions().size());
        assertEquals("", alone.sessions().get(0).account());
    }

    @Test
    void storedLatestEntriesAreIgnored() {
        Map<String, FileRecord> files = new LinkedHashMap<>();
        files.put("latest.log", record("fpL", "latest.log", LocalDate.of(2026, 3, 5), PLAY));
        files.put("2026-03-02-1.log.gz", record("fpR", "2026-03-02-1.log.gz", MARCH_2, PLAY));
        put("a", "Prism Launcher", "ga", "a", files, Map.of("latest.log", millis(LocalDate.of(2026, 3, 5), 12)));
        assertEquals(List.of("fpR"), fingerprints(plain().records(Map.of())));
    }

    @Test
    void freshLatestMatchingRotatedFileCountsOnceUnderRotatedName() {
        FileRecord rotated = record("fp1", "2026-03-01-1.log.gz", MARCH_1, PLAY);
        put("a", "ga", Map.of("2026-03-01-1.log.gz", rotated));
        FileRecord fresh = record("fp1", "latest.log", MARCH_2, PLAY);
        List<FileRecord> records = plain().records(Map.of("a", Map.of("latest.log", fresh)));
        assertEquals(List.of(rotated), records);
    }

    @Test
    void freshOnlySourceWithoutStoreEntryCountsNothing() {
        FileRecord fresh = record("fp1", "latest.log", TODAY, PLAY);
        assertEquals(List.of(), plain().records(Map.of("unknown", Map.of("latest.log", fresh))));
        assertFalse(plain().enabled("unknown"));
    }

    @Test
    void zeroSessionRecordsAreLeftOut() {
        put("a", "ga", Map.of(
                "2026-03-01-1.log.gz", record("fpEmpty", "2026-03-01-1.log.gz", MARCH_1, List.of()),
                "2026-03-01-2.log.gz", record("fpForge", "2026-03-01-2.log.gz", MARCH_1,
                        List.of("[10:00:00] [main/INFO] [minecraft/Minecraft]: Setting user: iCJH")),
                "2026-03-01-3.log.gz", record("fpChat", "2026-03-01-3.log.gz", MARCH_1,
                        List.of("[12:00:00] [main/INFO]: Setting user: iCJH",
                                "[12:00:01] [Render thread/INFO]: [CHAT] <iCJH> hello there")),
                "2026-03-01-4.log.gz", record("fpPlay", "2026-03-01-4.log.gz", MARCH_1, PLAY)));
        assertEquals(List.of("fpChat", "fpPlay"), fingerprints(plain().records(Map.of())));
        assertEquals(4, plain().rows().get(0).logs());
    }

    @Test
    void zeroSessionFileStillLendsItsAccountToTheNextFile() {
        List<String> menuOnly = List.of("[22:00:00] [main/INFO]: Setting user: iCJH", "[23:59:59] [Render thread/INFO]: x");
        put("a", "ga", Map.of("2026-03-01-1.log.gz", record("fpMenu", "2026-03-01-1.log.gz", MARCH_1, menuOnly),
                "2026-03-02-1.log.gz", record("fpF", "2026-03-02-1.log.gz", MARCH_2, AFTER_MIDNIGHT)));
        List<FileRecord> records = plain().records(Map.of());
        assertEquals(List.of("fpF"), fingerprints(records));
        List<Session> sessions = records.get(0).sessions();
        assertEquals(1, sessions.size());
        assertEquals(NAME, sessions.get(0).account());
    }

    @Test
    void turningSourceOffRemovesOnlyRecordsNoOtherEnabledSourceHas() {
        FileRecord shared = record("fp2", "2026-03-01-2.log.gz", MARCH_1, PLAY);
        put("a", "ga", Map.of("2026-03-01-1.log.gz", record("fp1", "2026-03-01-1.log.gz", MARCH_1, PLAY),
                "2026-03-01-2.log.gz", shared));
        put("b", "gb", Map.of("2026-03-01-2.log.gz", shared));
        assertEquals(List.of("fp1", "fp2"), fingerprints(plain().records(Map.of())));
        store.setToggle("a", false);
        assertEquals(List.of("fp2"), fingerprints(plain().records(Map.of())));
        FileRecord fresh = record("fp3", "latest.log", TODAY, PLAY);
        assertEquals(List.of("fp2"), fingerprints(plain().records(Map.of("a", Map.of("latest.log", fresh)))));
    }

    @Test
    void orphanRecordIsNeverCounted() {
        store.putRecord(record("orphan", "2026-03-01-1.log.gz", MARCH_1, PLAY));
        put("off", "ga", Map.of("2026-03-01-2.log.gz", record("offOnly", "2026-03-01-2.log.gz", MARCH_1, PLAY)));
        store.setToggle("off", false);
        assertTrue(store.record("orphan").isPresent());
        assertEquals(List.of(), plain().records(Map.of()));
    }

    @Test
    void freshRecordsJoinTheirSourceOnce() {
        FileRecord stored = record("fp1", "2026-03-01-1.log.gz", MARCH_1, PLAY);
        put("a", "ga", Map.of("2026-03-01-1.log.gz", stored));
        put("b", "gb", Map.of());
        put("own", "gown", Map.of());
        FileRecord fresh = record("fp9", "latest.log", TODAY, PLAY);
        List<FileRecord> records = plain().records(Map.of("a", Map.of("latest.log", fresh),
                "b", Map.of("latest.log", fresh), "own", Map.of("latest.log", record("fp8", "latest.log", TODAY, PLAY))));
        assertEquals(List.of("fp1", "fp9", "fp8"), fingerprints(records));
        List<FileRecord> withOwn = view(k -> false, k -> false, Set.of("own")).records(Map.of("own",
                Map.of("latest.log", record("fp8", "latest.log", TODAY, PLAY))));
        assertEquals(List.of("fp1"), fingerprints(withOwn));
    }

    @Test
    void vanishedSourceKeepsItsRecords() {
        Path logs = home.resolve("gone/logs");
        Tree.at(home).log("gone/logs", "2026-03-01-1.log.gz", PLAY.toArray(String[]::new));
        Env env = new Env(Env.Os.LINUX, home, Map.of(), home.resolve("game"), home.resolve("game"), Optional.empty());
        ScanFiles files = new ScanFiles(env);
        Source source = new Source("Prism Launcher", false, logs, Optional.of(home.resolve("gone")), "gone");
        new ScanReader(files, store, NAME).read(source, () -> {
        }, () -> false);
        List<FileRecord> first = plain().records(Map.of());
        assertEquals(1, first.size());
        Tree.at(home).dir("elsewhere");
        try {
            java.nio.file.Files.move(logs, home.resolve("elsewhere/logs"));
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        assertEquals(Map.of(), new ScanReader(files, store, NAME).read(source, () -> {
        }, () -> false));
        assertEquals(first, plain().records(Map.of()));
        assertEquals(1, plain().rows().get(0).logs());
    }

    @Test
    void rowsReportStates() {
        FileRecord r = record("fp1", "2026-03-01-1.log.gz", MARCH_1, PLAY);
        Map<String, FileRecord> one = Map.of("2026-03-01-1.log.gz", r);
        put("k1", "Prism Launcher", "gOwn", "Zed", one, Map.of());
        put("k2", "Lunar Client", "", "profiles/26", Map.of(), Map.of());
        put("k3", "Prism Launcher", "gMerged", "Alpha", one, Map.of());
        put("k4", "Prism Launcher", "gDeclined", "Mid", one, Map.of());
        put("k5", "OneClient", "gDeclined", "Shared", Map.of("2026-03-01-1.log.gz", r,
                "2026-03-01-2.log.gz", record("fp2", "2026-03-01-2.log.gz", MARCH_1, PLAY)), Map.of());
        put("k6", "Lunar Client", "gMerged", "offline/1.8", one, Map.of());
        store.setToggle("k5", true);
        store.setToggle("k6", false);
        ScanView view = view("gDeclined"::equals, "gMerged"::equals, Set.of("k1"));
        List<ScanView.Row> rows = view.rows();
        assertEquals(List.of("k3", "k4", "k1", "k6", "k2", "k5"), rows.stream().map(ScanView.Row::key).toList());
        Map<String, ScanView.Row> byKey = new LinkedHashMap<>();
        rows.forEach(row -> byKey.put(row.key(), row));
        assertEquals(new ScanView.Row("k1", "Prism Launcher", false, "Zed", "/path/k1", 1, false,
                ScanView.State.THIS_INSTANCE), byKey.get("k1"));
        assertEquals(new ScanView.Row("k2", "Lunar Client", false, "profiles/26", "/path/k2", 0, true,
                ScanView.State.NORMAL), byKey.get("k2"));
        assertEquals(ScanView.State.IN_TOTAL, byKey.get("k3").state());
        assertTrue(byKey.get("k3").on());
        assertEquals(ScanView.State.DECLINED, byKey.get("k4").state());
        assertFalse(byKey.get("k4").on());
        assertEquals(ScanView.State.NORMAL, byKey.get("k5").state());
        assertTrue(byKey.get("k5").on());
        assertEquals(2, byKey.get("k5").logs());
        assertEquals(ScanView.State.IN_TOTAL, byKey.get("k6").state());
        assertTrue(byKey.get("k6").on());
    }

    @Test
    void emptySnapshotIsEmpty() {
        assertEquals(List.of(), ScanSnapshot.EMPTY.records());
        assertEquals(Map.of(), ScanSnapshot.EMPTY.worlds());
        assertEquals(Set.of(), ScanSnapshot.EMPTY.names());
    }
}
