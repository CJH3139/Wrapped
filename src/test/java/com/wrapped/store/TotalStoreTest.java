package com.wrapped.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wrapped.stats.FileRecord;
import com.wrapped.world.WorldTally;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TotalStoreTest {
    @TempDir
    Path dir;

    private static FileRecord rec(String fp, boolean latest) {
        return new FileRecord(fp + ".log.gz", latest, fp, LocalDate.of(2026, 3, 1), List.of(), Map.of());
    }

    @Test
    void mergeTwiceDoesNotDoubleCount() {
        TotalStore s = TotalStore.load(dir, UUID.randomUUID());
        List<FileRecord> rs = List.of(rec("a", false), rec("b", false));
        s.merge(dir.resolve("i1"), rs);
        s.merge(dir.resolve("i1"), rs);
        assertEquals(2, s.records().size());
    }

    @Test
    void overlappingInstancesCountOnce() {
        TotalStore s = TotalStore.load(dir, UUID.randomUUID());
        s.merge(dir.resolve("i1"), List.of(rec("a", false), rec("b", false)));
        s.merge(dir.resolve("i2"), List.of(rec("a", false), rec("c", false)));
        assertEquals(3, s.records().size());
    }

    @Test
    void mergeRefreshesAlreadyMergedInstance() {
        TotalStore s = TotalStore.load(dir, UUID.randomUUID());
        s.merge(dir.resolve("i1"), List.of(rec("a", false)));
        s.merge(dir.resolve("i1"), List.of(rec("a", false), rec("b", false)));
        assertEquals(2, s.records().size());
    }

    @Test
    void isMergedOnlyAfterMergeNotDecline() {
        TotalStore s = TotalStore.load(dir, UUID.randomUUID());
        assertFalse(s.isMerged(dir.resolve("i1")));
        s.merge(dir.resolve("i1"), List.of());
        s.decline(dir.resolve("i2"));
        assertTrue(s.isMerged(dir.resolve("i1")));
        assertFalse(s.isMerged(dir.resolve("i2")));
    }

    @Test
    void askOnlyForNewInstances() {
        TotalStore s = TotalStore.load(dir, UUID.randomUUID());
        assertTrue(s.shouldAsk(dir.resolve("i1")));
        assertTrue(s.shouldAsk(dir.resolve("i2")));
        s.merge(dir.resolve("i1"), List.of());
        s.decline(dir.resolve("i2"));
        assertFalse(s.shouldAsk(dir.resolve("i1")));
        assertFalse(s.shouldAsk(dir.resolve("i2")));
    }

    @Test
    void keyLookupsCompareStoredStringsWithoutResolvingPaths() throws IOException {
        TotalStore s = TotalStore.load(dir, UUID.randomUUID());
        Path merged = Files.createDirectories(dir.resolve("i1"));
        Path declined = Files.createDirectories(dir.resolve("i2"));
        s.merge(merged, List.of());
        s.decline(declined);
        s.putWorlds(merged, Map.of());
        assertTrue(s.isMergedKey(TotalStore.key(merged)));
        assertTrue(s.isDeclinedKey(TotalStore.key(declined)));
        assertTrue(s.hasWorldsKey(TotalStore.key(merged)));
        assertFalse(s.isMergedKey(TotalStore.key(declined)));
        assertFalse(s.isDeclinedKey(TotalStore.key(merged)));
        assertFalse(s.hasWorldsKey(TotalStore.key(declined)));
        String roundabout = dir.resolve("i2").resolve("..").resolve("i1").toString();
        assertTrue(s.isMerged(Path.of(roundabout)));
        assertFalse(s.isMergedKey(roundabout));
        for (String empty : new String[] {"", null}) {
            assertFalse(s.isMergedKey(empty));
            assertFalse(s.isDeclinedKey(empty));
            assertFalse(s.hasWorldsKey(empty));
        }
    }

    @Test
    void latestRecordsAreNeverStoredButAppearInView() {
        UUID id = UUID.randomUUID();
        TotalStore s = TotalStore.load(dir, id);
        FileRecord live = rec("live", true);
        s.merge(dir.resolve("i1"), List.of(rec("a", false), live));
        assertTrue(s.save());
        TotalStore reloaded = TotalStore.load(dir, id);
        assertEquals(1, reloaded.records().size());
        assertFalse(reloaded.shouldAsk(dir.resolve("i1")));
        List<FileRecord> view = List.copyOf(reloaded.view(List.of(live, rec("a", false))));
        assertEquals(2, view.size());
        assertTrue(view.stream().anyMatch(FileRecord::latest));
    }

    @Test
    void versionMismatchStartsEmpty() throws Exception {
        UUID id = UUID.randomUUID();
        Path f = dir.resolve("total").resolve(id + ".json");
        Files.createDirectories(f.getParent());
        Files.writeString(f, "{\"version\":99,\"records\":{},\"mergedInstances\":[\"x\"]}");
        assertTrue(TotalStore.load(dir, id).shouldAsk(dir.resolve("x")));
    }

    @Test
    void dataDirBranches() {
        assertEquals(Path.of("C:/Users/u/AppData/Roaming", "wrapped"),
                AppDirs.dataDir("Windows 11", Map.of("APPDATA", "C:/Users/u/AppData/Roaming"), "C:/Users/u"));
        assertEquals(Path.of("/Users/u", "Library", "Application Support", "wrapped"),
                AppDirs.dataDir("Mac OS X", Map.of(), "/Users/u"));
        assertEquals(Path.of("/xdg", "wrapped"), AppDirs.dataDir("Linux", Map.of("XDG_DATA_HOME", "/xdg"), "/home/u"));
        assertEquals(Path.of("/home/u", ".local", "share", "wrapped"), AppDirs.dataDir("Linux", Map.of(), "/home/u"));
    }

    private static WorldTally t(long mined, long play) {
        return new WorldTally(mined, 0, 0, 0, 0, 0, Map.of(), play);
    }

    @Test
    void worldsFromOtherInstancesSurviveReload() {
        UUID id = UUID.randomUUID();
        Path a = dir.resolve("a");
        Path b = dir.resolve("b");
        TotalStore s = TotalStore.load(dir, id);
        assertTrue(s.putWorlds(a, Map.of(2026, Map.of("W#1", t(10, 100)))));
        assertFalse(s.putWorlds(a, Map.of(2026, Map.of("W#1", t(10, 100)))));
        assertTrue(s.putWorlds(b, Map.of(2026, Map.of("V#2", t(5, 50)), 2025, Map.of("V#2", t(7, 70)))));
        assertTrue(s.save());
        TotalStore back = TotalStore.load(dir, id);
        assertEquals(List.of(Map.of("V#2", t(5, 50))), back.worldsExcept(a, 2026));
        assertEquals(2, back.worldsExcept(dir.resolve("c"), 2026).size());
        assertEquals(List.of(), back.worldsExcept(b, 2025));
    }

    @Test
    void unreadableNewerFileIsNeverOverwritten() throws Exception {
        UUID id = UUID.randomUUID();
        Path file = Files.createDirectories(dir.resolve("total")).resolve(id + ".json");
        Files.writeString(file, "{\"version\": 99, \"records\": {}}");
        TotalStore s = TotalStore.load(dir, id);
        s.merge(dir.resolve("a"), List.of());
        assertFalse(s.save());
        assertEquals("{\"version\": 99, \"records\": {}}", Files.readString(file));
    }

    @Test
    void corruptFileIsKeptAsideBeforeStartingOver() throws Exception {
        UUID id = UUID.randomUUID();
        Path file = Files.createDirectories(dir.resolve("total")).resolve(id + ".json");
        Files.writeString(file, "{\"version\": 2, \"records\": [");
        TotalStore s = TotalStore.load(dir, id);
        s.merge(dir.resolve("a"), List.of());
        assertTrue(s.save());
        try (var files = Files.list(file.getParent())) {
            assertTrue(files.anyMatch(f -> f.getFileName().toString().startsWith(id + ".json.corrupt-")));
        }
    }

    @Test
    void savingKeepsWhatAnotherInstanceSavedMeanwhile() {
        UUID id = UUID.randomUUID();
        Path a = dir.resolve("a");
        Path b = dir.resolve("b");
        TotalStore first = TotalStore.load(dir, id);
        TotalStore second = TotalStore.load(dir, id);
        second.merge(b, List.of());
        second.putWorlds(b, Map.of(2026, Map.of("B#1", t(3, 30))));
        assertTrue(second.save());
        first.merge(a, List.of());
        first.putWorlds(a, Map.of(2026, Map.of("A#1", t(4, 40))));
        assertTrue(first.save());
        TotalStore back = TotalStore.load(dir, id);
        assertTrue(back.isMerged(a));
        assertTrue(back.isMerged(b));
        assertEquals(List.of(Map.of("B#1", t(3, 30))), back.worldsExcept(a, 2026));
        assertEquals(List.of(Map.of("A#1", t(4, 40))), back.worldsExcept(b, 2026));
    }

    @Test
    void isDeclinedIsTrueOnlyAfterDecline() {
        TotalStore s = TotalStore.load(dir, UUID.randomUUID());
        assertFalse(s.isDeclined(dir.resolve("i1")));
        s.decline(dir.resolve("i1"));
        s.merge(dir.resolve("i2"), List.of());
        assertTrue(s.isDeclined(dir.resolve("i1")));
        assertFalse(s.isDeclined(dir.resolve("i2")));
        s.merge(dir.resolve("i1"), List.of());
        assertFalse(s.isDeclined(dir.resolve("i1")));
    }

    @Test
    void hasWorldsIsTrueOnlyAfterPutWorlds() {
        TotalStore s = TotalStore.load(dir, UUID.randomUUID());
        assertFalse(s.hasWorlds(dir.resolve("i1")));
        s.merge(dir.resolve("i1"), List.of());
        assertFalse(s.hasWorlds(dir.resolve("i1")));
        s.putWorlds(dir.resolve("i1"), Map.of());
        assertTrue(s.hasWorlds(dir.resolve("i1")));
        assertFalse(s.hasWorlds(dir.resolve("i2")));
    }

    private static void link(Path link, Path target) throws IOException, InterruptedException {
        try {
            Files.createSymbolicLink(link, target);
            return;
        } catch (IOException | UnsupportedOperationException | SecurityException e) {
            if (File.separatorChar != '\\') {
                return;
            }
        }
        Process p = new ProcessBuilder("cmd", "/c", "mklink", "/J", link.toString(), target.toString())
                .redirectErrorStream(true).start();
        p.getInputStream().readAllBytes();
        p.waitFor();
    }

    @Test
    void keyFoldsCaseOnWindowsAndResolvesRealPath() throws Exception {
        boolean windows = File.separatorChar == '\\';
        Path real = Files.createDirectories(dir.resolve("Real").resolve("Game"));
        String key = TotalStore.key(real);
        if (windows) {
            assertEquals(key, TotalStore.key(Path.of(real.toString().toUpperCase(Locale.ROOT))));
        }

        Path missing = dir.resolve("Nope").resolve("A").resolve("..").resolve("B");
        String expected = missing.toAbsolutePath().normalize().toString();
        assertEquals(windows ? expected.toLowerCase(Locale.ROOT) : expected, TotalStore.key(missing));

        Path alias = dir.resolve("Alias");
        link(alias, real);
        Assumptions.assumeTrue(Files.exists(alias), "links cannot be created here");
        assertEquals(key, TotalStore.key(alias));
    }
}
