package com.wrapped.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wrapped.sessions.Session;
import com.wrapped.stats.FileRecord;
import com.wrapped.world.WorldTally;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ScanStoreTest {
    @TempDir
    Path dir;

    private static FileRecord rec(String fp, String fileName, int attributed, int unknown) {
        List<Session> sessions = new ArrayList<>();
        LocalDateTime start = LocalDateTime.of(2026, 3, 1, 10, 0);
        for (int i = 0; i < attributed; i++) {
            sessions.add(new Session("Steve", Session.Target.world(), start.plusHours(i), start.plusHours(i).plusMinutes(30)));
        }
        for (int i = 0; i < unknown; i++) {
            sessions.add(new Session(FileRecord.UNKNOWN, Session.Target.server("example.net"),
                    start.plusDays(1).plusHours(i), start.plusDays(1).plusHours(i).plusMinutes(30)));
        }
        return new FileRecord(fileName, false, fp, LocalDate.of(2026, 3, 1), sessions, Map.of());
    }

    private static ScanStore.FileEntry file(String fp) {
        return new ScanStore.FileEntry(100, 1_700_000_000_000L, fp);
    }

    private static ScanStore.SourceEntry source(String label, Map<String, ScanStore.FileEntry> files) {
        return new ScanStore.SourceEntry("prism", false, "C:/prism/instances/a/minecraft/logs", "c:/prism/instances/a/minecraft",
                label, files);
    }

    private static WorldTally t(long mined, long play) {
        return new WorldTally(mined, 0, 0, 0, 0, 0, Map.of(), play);
    }

    private Path file(UUID id) {
        return dir.resolve("scan").resolve(id + ".json");
    }

    @Test
    void roundTripsEverything() {
        UUID id = UUID.randomUUID();
        ScanStore s = ScanStore.load(dir, id);
        s.choose(ScanStore.Choice.ON);
        s.setToggle("prism:a", false);
        s.setToggle("mmc:b", true);
        assertTrue(s.addFolder("D:/games/logs"));
        assertFalse(s.addFolder("D:/games/logs"));
        s.putSource("prism:a", source("A", Map.of("2026-03-01-1.log.gz", file("fp1"))));
        FileRecord r = rec("fp1", "2026-03-01-1.log.gz", 2, 1);
        assertTrue(s.putRecord(r));
        assertTrue(s.putWorlds("c:/prism/instances/a/minecraft", Map.of(2026, Map.of("W#1", t(10, 100)))));
        assertFalse(s.putWorlds("c:/prism/instances/a/minecraft", Map.of(2026, Map.of("W#1", t(10, 100)))));
        assertTrue(s.save());

        ScanStore back = ScanStore.load(dir, id);
        assertEquals(ScanStore.Choice.ON, back.choice());
        assertEquals(Optional.of(false), back.toggle("prism:a"));
        assertEquals(Optional.of(true), back.toggle("mmc:b"));
        assertEquals(Optional.empty(), back.toggle("other"));
        assertEquals(List.of("D:/games/logs"), back.added());
        assertEquals(s.sources(), back.sources());
        assertEquals(source("A", Map.of("2026-03-01-1.log.gz", file("fp1"))), back.sources().get("prism:a"));
        assertEquals(Optional.of(r), back.record("fp1"));
        assertEquals(Map.of("c:/prism/instances/a/minecraft", Map.of(2026, Map.of("W#1", t(10, 100)))), back.worlds());
        assertEquals(0, back.generation());
    }

    @Test
    void putRecordKeepsRicherCopy() {
        ScanStore s = ScanStore.load(dir, UUID.randomUUID());
        FileRecord two = rec("fp", "2026-03-01-1.log.gz", 2, 0);
        FileRecord one = rec("fp", "2026-03-01-1.log.gz", 1, 3);
        assertTrue(s.putRecord(two));
        assertFalse(s.putRecord(one));
        assertEquals(Optional.of(two), s.record("fp"));

        ScanStore t = ScanStore.load(dir, UUID.randomUUID());
        assertTrue(t.putRecord(one));
        assertTrue(t.putRecord(two));
        assertEquals(Optional.of(two), t.record("fp"));
        assertFalse(t.putRecord(rec("fp", "2026-03-01-1.log.gz", 2, 0)));

        FileRecord live = new FileRecord("latest.log", true, "live", LocalDate.of(2026, 3, 1), List.of(), Map.of());
        assertFalse(t.putRecord(live));
        assertEquals(Optional.empty(), t.record("live"));
        assertFalse(t.putRecord(new FileRecord("a.log", false, null, LocalDate.of(2026, 3, 1), List.of(), Map.of())));
    }

    @Test
    void realFileNameBeatsLatestOnTie() {
        FileRecord fromLatest = rec("fp", "latest.log", 1, 0);
        FileRecord fromName = rec("fp", "2026-03-01-1.log.gz", 1, 0);
        assertTrue(ScanStore.richer(fromName, fromLatest));
        assertFalse(ScanStore.richer(fromLatest, fromName));
        assertFalse(ScanStore.richer(fromName, fromName));
        assertFalse(ScanStore.richer(rec("fp", "2026-03-01-1.log.gz", 0, 2), rec("fp", "latest.log", 1, 0)));

        ScanStore s = ScanStore.load(dir, UUID.randomUUID());
        assertTrue(s.putRecord(fromLatest));
        assertTrue(s.putRecord(fromName));
        assertEquals("2026-03-01-1.log.gz", s.record("fp").orElseThrow().fileName());
        assertFalse(s.putRecord(fromLatest));
        assertEquals("2026-03-01-1.log.gz", s.record("fp").orElseThrow().fileName());
    }

    @Test
    void putSourceNeverDropsFileEntries() {
        ScanStore s = ScanStore.load(dir, UUID.randomUUID());
        s.putSource("k", source("Old", Map.of("a.log.gz", file("fa"), "b.log.gz", file("fb"))));
        s.putSource("k", new ScanStore.SourceEntry("modrinth", true, "E:/new/logs", "", "New",
                Map.of("b.log.gz", file("fb2"), "c.log.gz", file("fc"))));
        ScanStore.SourceEntry got = s.sources().get("k");
        assertEquals("modrinth", got.launcher());
        assertTrue(got.bestEffort());
        assertEquals("E:/new/logs", got.logDir());
        assertEquals("", got.gameDir());
        assertEquals("New", got.label());
        assertEquals(Map.of("a.log.gz", file("fa"), "b.log.gz", file("fb2"), "c.log.gz", file("fc")), got.files());
    }

    @Test
    void removeRecordKeepsReferencedFingerprints() {
        UUID id = UUID.randomUUID();
        ScanStore s = ScanStore.load(dir, id);
        s.putSource("k", source("A", Map.of("a.log.gz", file("used"))));
        s.putRecord(rec("used", "a.log.gz", 1, 0));
        s.putRecord(rec("orphan", "b.log.gz", 1, 0));
        assertTrue(s.save());
        s.removeRecord("used");
        s.removeRecord("orphan");
        assertTrue(s.record("used").isPresent());
        assertTrue(s.record("orphan").isEmpty());
        assertTrue(s.save());
        ScanStore back = ScanStore.load(dir, id);
        assertTrue(back.record("used").isPresent());
        assertTrue(back.record("orphan").isEmpty());
    }

    @Test
    void forgetKeepsChoicesAndClearsHistory() {
        ScanStore s = ScanStore.load(dir, UUID.randomUUID());
        s.choose(ScanStore.Choice.ON);
        s.setToggle("k", false);
        s.addFolder("D:/logs");
        s.putSource("k", source("A", Map.of("a.log.gz", file("fa"))));
        s.putRecord(rec("fa", "a.log.gz", 1, 0));
        s.putWorlds("g", Map.of(2026, Map.of("W#1", t(1, 1))));
        assertEquals(0, s.generation());
        s.forget();
        assertEquals(1, s.generation());
        assertEquals(ScanStore.Choice.ON, s.choice());
        assertEquals(Optional.of(false), s.toggle("k"));
        assertEquals(List.of("D:/logs"), s.added());
        assertEquals(source("A", Map.of()), s.sources().get("k"));
        assertTrue(s.record("fa").isEmpty());
        assertEquals(Map.of(), s.worlds());
        s.choose(ScanStore.Choice.OFF);
        assertEquals(2, s.generation());
        s.choose(ScanStore.Choice.ON);
        assertEquals(2, s.generation());
    }

    @Test
    void forgetIsNotUndoneByAbsorbOnSave() {
        UUID id = UUID.randomUUID();
        ScanStore first = ScanStore.load(dir, id);
        first.choose(ScanStore.Choice.ON);
        first.putSource("k", source("A", Map.of("a.log.gz", file("fa"))));
        first.putRecord(rec("fa", "a.log.gz", 1, 0));
        first.putWorlds("g", Map.of(2026, Map.of("W#1", t(1, 1))));
        assertTrue(first.save());

        ScanStore second = ScanStore.load(dir, id);
        second.forget();
        assertTrue(second.save());
        assertTrue(second.record("fa").isEmpty());

        ScanStore back = ScanStore.load(dir, id);
        assertEquals(ScanStore.Choice.ON, back.choice());
        assertTrue(back.record("fa").isEmpty());
        assertEquals(Map.of(), back.sources().get("k").files());
        assertEquals(Map.of(), back.worlds());
    }

    @Test
    void twoStoresSavingLoseNothing() {
        UUID id = UUID.randomUUID();
        ScanStore first = ScanStore.load(dir, id);
        ScanStore second = ScanStore.load(dir, id);
        first.putRecord(rec("fa", "a.log.gz", 1, 0));
        first.putSource("ka", source("A", Map.of("a.log.gz", file("fa"))));
        first.putWorlds("ga", Map.of(2026, Map.of("A#1", t(4, 40))));
        second.putRecord(rec("fb", "b.log.gz", 1, 0));
        second.putSource("kb", source("B", Map.of("b.log.gz", file("fb"))));
        second.putWorlds("gb", Map.of(2026, Map.of("B#1", t(3, 30))));
        assertTrue(first.save());
        assertTrue(second.save());

        ScanStore back = ScanStore.load(dir, id);
        assertTrue(back.record("fa").isPresent());
        assertTrue(back.record("fb").isPresent());
        assertEquals(source("A", Map.of("a.log.gz", file("fa"))), back.sources().get("ka"));
        assertEquals(source("B", Map.of("b.log.gz", file("fb"))), back.sources().get("kb"));
        assertEquals(2, back.worlds().size());
    }

    @Test
    void unknownVersionIsReadOnly() throws Exception {
        UUID id = UUID.randomUUID();
        Path f = file(id);
        Files.createDirectories(f.getParent());
        String content = "{\"version\": 99, \"choice\": \"ON\", \"records\": {}}";
        Files.writeString(f, content);
        ScanStore s = ScanStore.load(dir, id);
        assertEquals(ScanStore.Choice.UNASKED, s.choice());
        s.choose(ScanStore.Choice.OFF);
        s.putRecord(rec("fa", "a.log.gz", 1, 0));
        assertFalse(s.save());
        assertEquals(content, Files.readString(f));
    }

    @Test
    void corruptFileIsCopiedAside() throws Exception {
        UUID id = UUID.randomUUID();
        Path f = file(id);
        Files.createDirectories(f.getParent());
        Files.writeString(f, "{\"version\": 1, \"records\": [");
        ScanStore s = ScanStore.load(dir, id);
        assertEquals(ScanStore.Choice.UNASKED, s.choice());
        s.choose(ScanStore.Choice.ON);
        assertTrue(s.save());
        try (var files = Files.list(f.getParent())) {
            assertTrue(files.anyMatch(p -> p.getFileName().toString().startsWith(id + ".json.corrupt-")));
        }
        assertEquals(ScanStore.Choice.ON, ScanStore.load(dir, id).choice());
    }

    private ScanStore seeded(UUID id) {
        ScanStore s = ScanStore.load(dir, id);
        s.choose(ScanStore.Choice.ON);
        s.putSource("k", source("A", Map.of("a.log.gz", file("fa"))));
        s.putRecord(rec("fa", "a.log.gz", 1, 0));
        s.putWorlds("g", Map.of(2026, Map.of("W#1", t(1, 1))));
        assertTrue(s.save());
        return s;
    }

    private static void assertNoHistory(ScanStore s) {
        assertTrue(s.record("fa").isEmpty());
        assertEquals(Map.of(), s.sources().get("k").files());
        assertEquals(Map.of(), s.worlds());
    }

    @Test
    void forgetInOneGameIsNotUndoneByAnother() {
        UUID id = UUID.randomUUID();
        seeded(id);
        ScanStore a = ScanStore.load(dir, id);
        ScanStore b = ScanStore.load(dir, id);
        a.forget();
        assertTrue(a.save());
        long before = b.generation();
        b.setToggle("k", true);
        assertTrue(b.save());
        assertEquals(before + 1, b.generation());
        assertNoHistory(b);
        assertNoHistory(ScanStore.load(dir, id));
        bump(id);
        assertTrue(a.reloadIfChanged());
        assertNoHistory(a);

        UUID other = UUID.randomUUID();
        seeded(other);
        ScanStore c = ScanStore.load(dir, other);
        ScanStore d = ScanStore.load(dir, other);
        c.forget();
        d.setToggle("k", true);
        assertTrue(d.save());
        bump(other);
        assertTrue(c.reloadIfChanged());
        assertNoHistory(c);
        assertEquals(Optional.of(true), c.toggle("k"));
        assertTrue(c.save());
        assertNoHistory(ScanStore.load(dir, other));
        d.setToggle("k", false);
        assertTrue(d.save());
        assertNoHistory(d);
        assertNoHistory(ScanStore.load(dir, other));
        bump(other);
        assertTrue(c.reloadIfChanged());
        assertNoHistory(c);
        assertEquals(Optional.of(false), c.toggle("k"));
    }

    private void bump(UUID id) {
        try {
            Path f = file(id);
            Files.setLastModifiedTime(f, FileTime.fromMillis(Files.getLastModifiedTime(f).toMillis() + 1000));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Test
    void recordsPutSinceAForgetElsewhereSurvive() {
        UUID id = UUID.randomUUID();
        seeded(id);
        ScanStore a = ScanStore.load(dir, id);
        ScanStore b = ScanStore.load(dir, id);
        a.forget();
        assertTrue(a.save());
        b.putSource("k", source("A", Map.of("b.log.gz", file("fb"))));
        assertTrue(b.putRecord(rec("fb", "b.log.gz", 1, 0)));
        assertTrue(b.save());
        ScanStore back = ScanStore.load(dir, id);
        assertTrue(back.record("fa").isEmpty());
        assertTrue(back.record("fb").isPresent());
        assertEquals(Map.of("b.log.gz", file("fb")), back.sources().get("k").files());
        assertEquals(Map.of(), back.worlds());
        bump(id);
        assertTrue(a.reloadIfChanged());
        assertTrue(a.record("fb").isPresent());
        assertTrue(a.save());
        assertTrue(ScanStore.load(dir, id).record("fb").isPresent());
    }

    @Test
    void removalInOneGameIsNotUndoneByAnother() {
        UUID id = UUID.randomUUID();
        ScanStore seed = ScanStore.load(dir, id);
        seed.putRecord(rec("orphan", "o.log.gz", 1, 0));
        seed.putRecord(rec("other", "x.log.gz", 1, 0));
        assertTrue(seed.save());

        ScanStore a = ScanStore.load(dir, id);
        ScanStore b = ScanStore.load(dir, id);
        a.removeRecord("orphan");
        assertTrue(a.save());
        b.putRecord(rec("new", "n.log.gz", 1, 0));
        assertTrue(b.save());
        ScanStore back = ScanStore.load(dir, id);
        assertTrue(back.record("orphan").isEmpty());
        assertTrue(back.record("other").isPresent());
        assertTrue(back.record("new").isPresent());

        ScanStore c = ScanStore.load(dir, id);
        ScanStore d = ScanStore.load(dir, id);
        c.removeRecord("other");
        d.putRecord(rec("newer", "m.log.gz", 1, 0));
        assertTrue(d.save());
        assertTrue(c.save());
        ScanStore again = ScanStore.load(dir, id);
        assertTrue(again.record("other").isEmpty());
        assertTrue(again.record("newer").isPresent());
    }

    private static void assertEveryEntryHasItsRecord(ScanStore s) {
        s.sources().values().forEach(source -> source.files().values()
                .forEach(entry -> assertTrue(s.record(entry.fingerprint()).isPresent(), entry.fingerprint())));
    }

    @Test
    void indexEntryIsNeverLeftWithoutItsRecord() {
        UUID id = UUID.randomUUID();
        ScanStore seed = ScanStore.load(dir, id);
        seed.putRecord(rec("fp", "a.log.gz", 1, 0));
        assertTrue(seed.save());

        ScanStore a = ScanStore.load(dir, id);
        ScanStore b = ScanStore.load(dir, id);
        a.removeRecord("fp");
        b.putSource("k", source("B", Map.of("a.log.gz", file("fp"))));
        assertFalse(b.putRecord(rec("fp", "a.log.gz", 1, 0)));
        assertTrue(b.save());
        assertTrue(a.save());
        ScanStore back = ScanStore.load(dir, id);
        assertEveryEntryHasItsRecord(back);
        assertTrue(back.record("fp").isPresent());

        ScanStore e = ScanStore.load(dir, id);
        e.putRecord(rec("gp", "g.log.gz", 1, 0));
        assertTrue(e.save());
        ScanStore d = ScanStore.load(dir, id);
        ScanStore f = ScanStore.load(dir, id);
        f.removeRecord("gp");
        assertTrue(f.save());
        d.putSource("q", source("Q", Map.of("g.log.gz", file("gp"))));
        assertTrue(d.save());
        ScanStore last = ScanStore.load(dir, id);
        assertEveryEntryHasItsRecord(last);
        assertTrue(last.record("gp").isPresent());
    }

    @Test
    void earlyLoadedGameDoesNotRevertNewerIndexEntries() {
        UUID id = UUID.randomUUID();
        ScanStore seed = ScanStore.load(dir, id);
        seed.putSource("k", source("A", Map.of("a.log.gz", file("f1"))));
        seed.putRecord(rec("f1", "a.log.gz", 1, 0));
        assertTrue(seed.save());

        ScanStore early = ScanStore.load(dir, id);
        ScanStore late = ScanStore.load(dir, id);
        late.putSource("k", new ScanStore.SourceEntry("prism", false, "L", "", "Renamed",
                Map.of("a.log.gz", file("f2"))));
        late.putRecord(rec("f2", "a.log.gz", 1, 0));
        assertTrue(late.save());
        early.setToggle("k", true);
        assertTrue(early.save());
        assertEquals(Map.of("a.log.gz", file("f2")), early.sources().get("k").files());
        ScanStore back = ScanStore.load(dir, id);
        assertEquals(Map.of("a.log.gz", file("f2")), back.sources().get("k").files());
        assertEquals("Renamed", back.sources().get("k").label());
        assertEveryEntryHasItsRecord(back);
    }

    @Test
    void saveDoesNotOverwriteANewerFormatWrittenMeanwhile() throws Exception {
        UUID id = UUID.randomUUID();
        ScanStore s = ScanStore.load(dir, id);
        s.choose(ScanStore.Choice.ON);
        assertTrue(s.save());
        String newer = "{\"version\": 2, \"choice\": \"OFF\"}";
        Files.writeString(file(id), newer);
        s.putRecord(rec("fa", "a.log.gz", 1, 0));
        assertFalse(s.save());
        assertEquals(newer, Files.readString(file(id)));
        s.addFolder("D:/logs");
        assertFalse(s.save());
        assertEquals(newer, Files.readString(file(id)));
    }

    @Test
    void saveCopiesAsideAFileCorruptedMeanwhile() throws Exception {
        UUID id = UUID.randomUUID();
        ScanStore s = ScanStore.load(dir, id);
        s.choose(ScanStore.Choice.ON);
        assertTrue(s.save());
        Files.writeString(file(id), "{\"version\": 1, \"records\": [");
        s.putRecord(rec("fa", "a.log.gz", 1, 0));
        assertTrue(s.save());
        try (var files = Files.list(file(id).getParent())) {
            assertTrue(files.anyMatch(p -> p.getFileName().toString().startsWith(id + ".json.corrupt-")));
        }
        ScanStore back = ScanStore.load(dir, id);
        assertEquals(ScanStore.Choice.ON, back.choice());
        assertTrue(back.record("fa").isPresent());
    }

    @Test
    void loadDropsUnstorableRecords() throws Exception {
        UUID id = UUID.randomUUID();
        Files.createDirectories(file(id).getParent());
        String body = "\"date\": \"2026-03-01\", \"sessions\": [], \"chat\": {}";
        Files.writeString(file(id), "{\"version\": 1, \"records\": {"
                + "\"live\": {\"fileName\": \"latest.log\", \"latest\": true, \"fingerprint\": \"live\", " + body + "},"
                + "\"blank\": {\"fileName\": \"b.log\", \"fingerprint\": \"  \", " + body + "},"
                + "\"none\": {\"fileName\": \"n.log\", " + body + "},"
                + "\"wrong\": {\"fileName\": \"w.log\", \"fingerprint\": \"other\", " + body + "},"
                + "\"good\": {\"fileName\": \"g.log\", \"fingerprint\": \"good\", " + body + "}}}");
        ScanStore s = ScanStore.load(dir, id);
        assertTrue(s.record("good").isPresent());
        assertTrue(s.record("live").isEmpty());
        assertTrue(s.record("blank").isEmpty());
        assertTrue(s.record("  ").isEmpty());
        assertTrue(s.record("none").isEmpty());
        assertTrue(s.record("wrong").isEmpty());
        assertTrue(s.record("other").isEmpty());
    }

    @Test
    void putRecordRejectsBlankFingerprints() {
        ScanStore s = ScanStore.load(dir, UUID.randomUUID());
        assertFalse(s.putRecord(rec("", "a.log.gz", 1, 0)));
        assertFalse(s.putRecord(rec("   ", "a.log.gz", 1, 0)));
        assertTrue(s.record("").isEmpty());
        assertTrue(s.record("   ").isEmpty());
    }

    @Test
    void usableIsFalseWheneverTheStoreIsReadOnly() throws Exception {
        assertTrue(ScanStore.load(dir, UUID.randomUUID()).usable());
        UUID newer = UUID.randomUUID();
        Files.createDirectories(file(newer).getParent());
        Files.writeString(file(newer), "{\"version\": 99, \"choice\": \"ON\"}");
        assertFalse(ScanStore.load(dir, newer).usable());
        UUID unreadable = UUID.randomUUID();
        Files.createDirectories(file(unreadable));
        assertFalse(ScanStore.load(dir, unreadable).usable());
        UUID corrupt = UUID.randomUUID();
        Files.writeString(file(corrupt), "{\"version\": 1, \"records\": [");
        assertTrue(ScanStore.load(dir, corrupt).usable());

        UUID saved = UUID.randomUUID();
        ScanStore s = ScanStore.load(dir, saved);
        s.choose(ScanStore.Choice.ON);
        assertTrue(s.save());
        Files.writeString(file(saved), "{\"version\": 2, \"choice\": \"OFF\"}");
        assertTrue(s.usable());
        assertFalse(s.save());
        assertFalse(s.usable());

        UUID reloaded = UUID.randomUUID();
        ScanStore r = ScanStore.load(dir, reloaded);
        r.choose(ScanStore.Choice.ON);
        assertTrue(r.save());
        Files.writeString(file(reloaded), "{\"version\": 2, \"choice\": \"OFF\"}");
        Files.setLastModifiedTime(file(reloaded), FileTime.fromMillis(1_000_000_000L));
        assertFalse(r.reloadIfChanged());
        assertFalse(r.usable());
    }

    @Test
    void failedReloadIsRetriedAtTheSameModifiedTime() throws Exception {
        UUID id = UUID.randomUUID();
        ScanStore here = ScanStore.load(dir, id);
        assertTrue(here.save());
        FileTime stamp = FileTime.fromMillis(1_000_000_000L);
        Files.writeString(file(id), "{\"version\": 1, \"choice\": [");
        Files.setLastModifiedTime(file(id), stamp);
        assertFalse(here.reloadIfChanged());
        Files.writeString(file(id), "{\"version\": 1, \"choice\": \"ON\"}");
        Files.setLastModifiedTime(file(id), stamp);
        assertTrue(here.reloadIfChanged());
        assertEquals(ScanStore.Choice.ON, here.choice());
        assertFalse(here.reloadIfChanged());
    }

    @Test
    void choiceChangedElsewhereIsPickedUpByReloadIfChanged() {
        UUID id = UUID.randomUUID();
        ScanStore here = ScanStore.load(dir, id);
        ScanStore there = ScanStore.load(dir, id);
        here.setToggle("mine", true);
        there.choose(ScanStore.Choice.ON);
        there.setToggle("theirs", false);
        there.addFolder("D:/logs");
        assertTrue(there.save());
        assertTrue(here.reloadIfChanged());
        assertEquals(ScanStore.Choice.ON, here.choice());
        assertEquals(Optional.of(false), here.toggle("theirs"));
        assertEquals(Optional.of(true), here.toggle("mine"));
        assertEquals(List.of("D:/logs"), here.added());
        assertFalse(here.reloadIfChanged());
    }
}
