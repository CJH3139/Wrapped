package com.wrapped;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wrapped.cards.Card;
import com.wrapped.gui.WrappedData;
import com.wrapped.scan.ScanSnapshot;
import com.wrapped.sessions.Session;
import com.wrapped.stats.FileRecord;
import com.wrapped.store.Json;
import com.wrapped.store.LogDirs;
import com.wrapped.store.NameStore;
import com.wrapped.store.ScanStore;
import com.wrapped.store.TotalStore;
import com.wrapped.world.WorldTally;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WrappedModelScanTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 10, 27);
    private static final String NAME = "iCJH";
    private static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID ONLINE = UUID.fromString("6f1c2a3b-4d5e-4f60-8a7b-9c0d1e2f3a4b");

    static final class OldData {
        int version = 2;
        Map<String, FileRecord> records = new TreeMap<>();
        Set<String> mergedInstances = new TreeSet<>();
        Set<String> declinedInstances = new TreeSet<>();
        Map<String, Map<Integer, Map<String, WorldTally>>> worldsByInstance = new TreeMap<>();
    }

    @TempDir
    Path dir;

    private Path instance(String name) throws IOException {
        return Files.createDirectories(dir.resolve(name).resolve("logs")).getParent();
    }

    private Path data() {
        return dir.resolve("data");
    }

    private Path totalFile() {
        return data().resolve("total").resolve(ID + ".json");
    }

    private OldData totalOnDisk() throws IOException {
        return Json.readStrict(totalFile(), OldData.class);
    }

    private static void log(Path gameDir, String date, String host) throws IOException {
        log(gameDir, date, host, NAME);
    }

    private static void log(Path gameDir, String date, String host, String account) throws IOException {
        List<String> lines = List.of(
                "[10:00:00] [main/INFO]: Setting user: " + account,
                "[10:00:05] [Render thread/INFO]: Connecting to " + host + ", 25565",
                "[10:01:00] [Render thread/INFO]: [CHAT] <" + account + "> hello " + date,
                "[13:30:05] [Render thread/INFO]: Stopping!");
        Path f = gameDir.resolve("logs").resolve(date + "-1.log.gz");
        try (OutputStream out = new GZIPOutputStream(Files.newOutputStream(f))) {
            out.write((String.join("\n", lines) + "\n").getBytes(StandardCharsets.UTF_8));
        }
    }

    private static String stats(int mined) {
        return "{\"stats\":{\"minecraft:mined\":{\"minecraft:stone\":" + mined + "}}}";
    }

    private static FileTime at(LocalDateTime time) {
        return FileTime.from(time.atZone(ZoneId.systemDefault()).toInstant());
    }

    private static void world(Path gameDir, String name, int mined, int year) throws IOException {
        Path file = Files.createDirectories(gameDir.resolve("saves").resolve(name).resolve("stats"))
                .resolve(ID + ".json");
        Files.writeString(file, stats(mined));
        Files.setLastModifiedTime(file, at(LocalDateTime.of(year, 6, 1, 12, 0)));
        Path snapshot = Files.createDirectories(gameDir.resolve("wrapped").resolve("snapshots").resolve(name))
                .resolve((year - 1) + "-12-31T12-00-00.json");
        Files.writeString(snapshot, stats(0));
    }

    private static void serverList(Path gameDir, String ip) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeByte(10);
        out.writeUTF("");
        out.writeByte(9);
        out.writeUTF("servers");
        out.writeByte(10);
        out.writeInt(1);
        out.writeByte(8);
        out.writeUTF("ip");
        out.writeUTF(ip);
        out.writeByte(0);
        out.writeByte(0);
        Files.write(gameDir.resolve("servers.dat"), bytes.toByteArray());
    }

    private WrappedModel load(Path gameDir) {
        return load(gameDir, data(), ID);
    }

    private static WrappedModel load(Path gameDir, Path dataDir, UUID uuid) {
        return WrappedModel.load(gameDir, dataDir, NAME, uuid, k -> false, TODAY, LogDirs::only);
    }

    private static FileRecord record(String fingerprint, String account, LocalDateTime start, int hours) {
        return record(fingerprint, account, "hypixel.net", start, hours);
    }

    private static FileRecord record(String fingerprint, String account, String host, LocalDateTime start,
            int hours) {
        Session s = new Session(account, Session.Target.server(host), start, start.plusHours(hours), false, 25565);
        return new FileRecord(start.toLocalDate() + "-1.log.gz", false, fingerprint, start.toLocalDate(), List.of(s),
                Map.of());
    }

    private static ScanSnapshot records(FileRecord... records) {
        return new ScanSnapshot(List.of(records), Map.of(), Set.of());
    }

    private static Map<String, Object> decks(WrappedModel model) {
        WrappedData data = model.data();
        Map<String, Object> out = new HashMap<>();
        for (int year : data.years()) {
            out.put("instance " + year, plain(data.instanceDeck().apply(year)));
            out.put("total " + year, plain(data.totalDeck().apply(year)));
        }
        return out;
    }

    private static Object plain(Object o) {
        if (o instanceof Record r) {
            List<Object> out = new ArrayList<>();
            out.add(r.getClass().getName());
            for (RecordComponent c : r.getClass().getRecordComponents()) {
                try {
                    out.add(plain(c.getAccessor().invoke(r)));
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
            }
            return out;
        }
        if (o instanceof long[] a) {
            return Arrays.stream(a).boxed().toList();
        }
        if (o instanceof Optional<?> op) {
            return op.map(WrappedModelScanTest::plain);
        }
        if (o instanceof Set<?> s) {
            return s.stream().map(WrappedModelScanTest::plain).collect(Collectors.toSet());
        }
        if (o instanceof Collection<?> c) {
            return c.stream().map(WrappedModelScanTest::plain).toList();
        }
        if (o instanceof Map<?, ?> m) {
            Map<Object, Object> out = new HashMap<>();
            m.forEach((k, v) -> out.put(plain(k), plain(v)));
            return out;
        }
        return o;
    }

    private static void assertSameModel(WrappedModel expected, WrappedModel actual) {
        assertEquals(expected.years(), actual.years());
        assertEquals(expected.data().instanceYears(), actual.data().instanceYears());
        assertEquals(decks(expected), decks(actual));
    }

    private static long hours(List<Card> deck) {
        return deck.stream().filter(c -> c instanceof Card.HoursReveal)
                .map(c -> ((Card.HoursReveal) c).hours()).findFirst().orElse(-1L);
    }

    private static long mined(List<Card> deck) {
        return deck.stream().filter(c -> c instanceof Card.Blocks).mapToLong(c -> ((Card.Blocks) c).mined())
                .findFirst().orElse(0);
    }

    private static Map<String, FileRecord> byFingerprint(TotalStore store) {
        return store.records().stream().collect(Collectors.toMap(FileRecord::fingerprint, Function.identity()));
    }

    private Path mergedFixture() throws IOException {
        Path other = instance("other");
        log(other, "2024-05-01", "hypixel.net");
        load(other).answerMerge(true);
        Path here = instance("here");
        log(here, "2025-03-01", "minehut.com");
        log(here, "2026-03-01", "minehut.com");
        load(here).answerMerge(true);
        return here;
    }

    private static ScanSnapshot fullSnapshot() {
        return new ScanSnapshot(
                List.of(record("scan-2019", NAME, LocalDateTime.of(2019, 6, 1, 10, 0), 3),
                        record("scan-2026", NAME, LocalDateTime.of(2026, 4, 1, 10, 0), 5)),
                Map.of(2026, List.of(Map.of("Elsewhere#7", new WorldTally(9, 0, 0, 0, 0, 0, Map.of(), 50)))),
                Set.of());
    }

    @Test
    void emptySnapshotMatchesAModelThatNeverScanned() throws IOException {
        Path here = mergedFixture();
        byte[] bytes = Files.readAllBytes(totalFile());
        WrappedModel scanned = load(here);
        WrappedModel control = load(here);
        assertFalse(scanned.applyScan(ScanSnapshot.EMPTY));
        assertFalse(scanned.applyScan(null));
        assertSameModel(control, scanned);
        assertArrayEquals(bytes, Files.readAllBytes(totalFile()));
        assertTrue(scanned.applyScan(fullSnapshot()));
        assertTrue(scanned.years().contains(2019));
        assertTrue(scanned.applyScan(ScanSnapshot.EMPTY));
        scanned.refresh(TODAY);
        assertSameModel(control, scanned);
        assertArrayEquals(bytes, Files.readAllBytes(totalFile()));
    }

    @Test
    void scanRecordsAppearInTotalOnly() throws IOException {
        Path here = instance("here");
        log(here, "2026-03-01", "minehut.com");
        WrappedModel model = load(here);
        assertTrue(model.applyScan(records(record("scan-2019", NAME, LocalDateTime.of(2019, 6, 1, 10, 0), 3))));
        assertTrue(model.years().contains(2019));
        assertEquals(Set.of(2026), model.data().instanceYears());
        assertTrue(model.built(2019, true).isPresent());
        assertTrue(model.built(2019, false).isEmpty());
        assertEquals(3, hours(model.deck(2019, true)));
        model.refresh(TODAY);
        assertTrue(model.years().contains(2019));
        assertTrue(model.built(2019, true).isPresent());
        assertEquals(Set.of(2026), model.data().instanceYears());
        model.answerMerge(true);
        assertTrue(model.years().contains(2019));
        assertTrue(model.built(2019, true).isPresent());
        assertEquals(3, hours(model.deck(2019, true)));
        assertEquals(Set.of(2026), model.data().instanceYears());
        assertFalse(byFingerprint(TotalStore.load(data(), ID)).containsKey("scan-2019"));
    }

    @Test
    void totalRecordBeatsScanRecordWithSameFingerprint() throws IOException {
        Path other = instance("other");
        log(other, "2024-05-01", "hypixel.net");
        load(other).answerMerge(true);
        String fingerprint = TotalStore.load(data(), ID).records().iterator().next().fingerprint();
        Path here = instance("here");
        log(here, "2026-03-01", "minehut.com");
        WrappedModel model = load(here);
        Map<String, Object> before = decks(model);
        model.applyScan(records(record(fingerprint, NAME, LocalDateTime.of(2024, 5, 1, 0, 0), 20)));
        assertEquals(before, decks(model));
        assertEquals(4, hours(model.deck(2024, true)));
    }

    @Test
    void instanceRecordBeatsScanRecordWithSameFingerprint() throws IOException {
        Path here = instance("here");
        log(here, "2026-03-01", "minehut.com");
        Path probe = dir.resolve("probe");
        load(here, probe, ID).answerMerge(true);
        String fingerprint = TotalStore.load(probe, ID).records().iterator().next().fingerprint();
        WrappedModel model = load(here);
        Map<String, Object> before = decks(model);
        model.applyScan(records(record(fingerprint, NAME, LocalDateTime.of(2026, 3, 1, 0, 0), 20)));
        assertEquals(before, decks(model));
        assertEquals(4, hours(model.deck(2026, true)));
    }

    @Test
    void applyScanNeverWritesTotal() throws IOException {
        Path here = instance("here");
        log(here, "2024-03-01", "minehut.com");
        world(here, "Survival", 40, 2025);
        load(here).answerMerge(true);
        String key = TotalStore.key(here);
        assertNotNull(totalOnDisk().worldsByInstance.get(key));
        assertFalse(totalOnDisk().worldsByInstance.get(key).containsKey(2025));
        WrappedModel model = load(here);
        assertFalse(model.years().contains(2025));
        FileTime old = FileTime.fromMillis(1_000_000_000L);
        Files.setLastModifiedTime(totalFile(), old);
        byte[] bytes = Files.readAllBytes(totalFile());
        assertTrue(model.applyScan(new ScanSnapshot(
                List.of(record("scan-2025", NAME, LocalDateTime.of(2025, 7, 1, 10, 0), 3)),
                Map.of(2025, List.of(Map.of("Elsewhere#7", new WorldTally(9, 0, 0, 0, 0, 0, Map.of(), 50)))),
                Set.of())));
        assertTrue(model.years().contains(2025));
        assertEquals(49, mined(model.deck(2025, true)));
        model.refresh(TODAY);
        assertArrayEquals(bytes, Files.readAllBytes(totalFile()));
        assertEquals(old, Files.getLastModifiedTime(totalFile()));
        model.answerMerge(true);
        OldData stored = totalOnDisk();
        assertNotNull(stored.worldsByInstance.get(key));
        assertFalse(stored.worldsByInstance.get(key).containsKey(2025));
        assertFalse(stored.records.containsKey("scan-2025"));
        assertTrue(model.years().contains(2025));
    }

    @Test
    void removingScanShrinksTotalBackExactly() throws IOException {
        Path here = mergedFixture();
        WrappedModel model = load(here);
        Map<String, Object> before = decks(model);
        Set<Integer> years = Set.copyOf(model.years());
        Set<Integer> instanceYears = Set.copyOf(model.data().instanceYears());
        assertTrue(model.applyScan(fullSnapshot()));
        assertTrue(model.years().contains(2019));
        assertFalse(before.equals(decks(model)));
        assertTrue(model.applyScan(ScanSnapshot.EMPTY));
        assertEquals(years, model.years());
        assertEquals(instanceYears, model.data().instanceYears());
        assertEquals(before, decks(model));
        assertTrue(model.built(2019, true).isEmpty());
    }

    @Test
    void scannedNamesStayAfterTheScanIsRemoved() throws IOException {
        Path here = instance("here");
        log(here, "2026-03-01", "minehut.com");
        log(here, "2025-03-01", "minehut.com", "OldName");
        WrappedModel model = load(here);
        assertEquals(Set.of(2026), model.data().instanceYears());
        assertTrue(model.applyScan(new ScanSnapshot(List.of(), Map.of(), Set.of("OldName"))));
        assertEquals(Set.of(2025, 2026), model.data().instanceYears());
        assertTrue(model.applyScan(ScanSnapshot.EMPTY));
        assertEquals(Set.of(2025, 2026), model.data().instanceYears());
        assertEquals(4, hours(model.deck(2025, false)));
        assertTrue(NameStore.load(data(), ID).names().contains("OldName"));
        assertEquals(Set.of(2025, 2026), load(here).data().instanceYears());
    }

    @Test
    void scannedNamesCountPlayUnderAnEarlierName() throws IOException {
        Path here = instance("here");
        log(here, "2026-03-01", "minehut.com");
        WrappedModel model = load(here);
        FileRecord old = record("scan-2019", "OldName", LocalDateTime.of(2019, 6, 1, 10, 0), 3);
        assertTrue(model.applyScan(records(old)));
        assertFalse(model.years().contains(2019));
        assertTrue(model.built(2019, true).isEmpty());
        assertTrue(model.applyScan(new ScanSnapshot(List.of(old), Map.of(), Set.of("OldName"))));
        assertTrue(model.years().contains(2019));
        assertEquals(3, hours(model.deck(2019, true)));
        assertTrue(NameStore.load(data(), ID).names().contains("OldName"));
        assertFalse(model.applyScan(new ScanSnapshot(List.of(old), Map.of(), Set.of("OldName"))));
    }

    @Test
    void scannedRecordsCanMakeNameLookupDue() throws IOException {
        Path here = instance("here");
        log(here, "2026-03-01", "minehut.com");
        WrappedModel model = load(here, data(), ONLINE);
        assertFalse(model.nameLookupDue(TODAY));
        model.applyScan(records(record("scan-2019", "Stranger", LocalDateTime.of(2019, 6, 1, 10, 0), 3)));
        assertTrue(model.nameLookupDue(TODAY));
        model.applyScan(ScanSnapshot.EMPTY);
        assertFalse(model.nameLookupDue(TODAY));
    }

    @Test
    void scannedServersDoNotMakeSrvLookupsDue() throws IOException {
        Path here = instance("here");
        serverList(here, "minehut.com");
        log(here, "2026-03-01", "minehut.com");
        WrappedModel model = load(here);
        assertEquals(List.of(), model.srvLookupsDue(TODAY));
        assertTrue(model.applyScan(records(
                record("scan-2026", NAME, "play.example.net", LocalDateTime.of(2026, 5, 1, 10, 0), 3))));
        assertEquals(List.of(), model.srvLookupsDue(TODAY));
    }

    @Test
    void scanWorldsJoinKeepLargest() throws IOException {
        Path other = instance("other");
        log(other, "2025-01-02", "minehut.com");
        world(other, "Survival", 40, 2025);
        load(other).answerMerge(true);
        Path here = instance("here");
        log(here, "2025-01-03", "minehut.com");
        WrappedModel model = load(here);
        assertEquals(40, mined(model.deck(2025, true)));
        List<Map<String, WorldTally>> stored = TotalStore.load(data(), ID).worldsExcept(here, 2025);
        assertEquals(1, stored.size());
        String identity = stored.get(0).keySet().iterator().next();
        WorldTally longer = new WorldTally(70, 0, 0, 0, 0, 0, Map.of(), stored.get(0).get(identity).playTicks() + 100);
        model.applyScan(new ScanSnapshot(List.of(), Map.of(2025, List.of(Map.of(identity, longer))), Set.of()));
        assertEquals(40, mined(model.deck(2025, true)));
        WorldTally shorter = new WorldTally(10, 0, 0, 0, 0, 0, Map.of(), 0);
        model.applyScan(new ScanSnapshot(List.of(), Map.of(2025, List.of(Map.of(identity, shorter))), Set.of()));
        assertEquals(40, mined(model.deck(2025, true)));
        assertEquals(0, mined(model.deck(2025, false)));
        WorldTally small = new WorldTally(9, 0, 0, 0, 0, 0, Map.of(), 50);
        WorldTally large = new WorldTally(30, 0, 0, 0, 0, 0, Map.of(), 80);
        model.applyScan(new ScanSnapshot(List.of(), Map.of(2025, List.of(Map.of("Elsewhere#7", small),
                Map.of("Elsewhere#7", large, identity, longer))), Set.of()));
        assertEquals(70, mined(model.deck(2025, true)));
    }

    @Test
    void scannedWorldNeverReplacesThisInstancesOwnWorld() throws IOException {
        Path here = instance("here");
        log(here, "2025-01-03", "minehut.com");
        world(here, "Survival", 40, 2025);
        WrappedModel model = load(here);
        assertEquals(40, mined(model.deck(2025, true)));
        WorldTally huge = new WorldTally(9000, 0, 0, 0, 0, 0, Map.of(), 1_000_000);
        WorldTally fresh = new WorldTally(9, 0, 0, 0, 0, 0, Map.of(), 50);
        assertTrue(model.applyScan(new ScanSnapshot(List.of(),
                Map.of(2025, List.of(Map.of("Survival", huge, "Elsewhere#7", fresh))), Set.of())));
        assertEquals(49, mined(model.deck(2025, true)));
        assertEquals(40, mined(model.deck(2025, false)));
    }

    @Test
    void answersAndOwnFoldersAreLookedUpByKey() throws IOException {
        Path other = instance("other");
        log(other, "2026-01-02", "minehut.com");
        load(other).answerMerge(false);
        Path here = instance("here");
        log(here, "2026-01-03", "minehut.com");
        WrappedModel model = load(here);
        model.answerMerge(true);
        assertEquals(here, model.gameDir());
        assertTrue(model.isDeclined(TotalStore.key(other)));
        assertFalse(model.isMerged(TotalStore.key(other)));
        assertTrue(model.isMerged(TotalStore.key(here)));
        assertFalse(model.isDeclined(TotalStore.key(here)));
        assertFalse(model.isDeclined(""));
        assertFalse(model.isMerged(""));
        assertFalse(model.isDeclined(null));
        assertEquals(Set.of(TotalStore.key(here.resolve("logs"))), model.ownLogDirKeys());
    }

    @Test
    void olderVersionSaveLosesNothing() throws IOException {
        Path third = instance("third");
        log(third, "2025-01-02", "hypixel.net");
        world(third, "Survival", 40, 2025);
        load(third).answerMerge(true);
        Path here = mergedFixture();
        ScanStore scanStore = ScanStore.load(data(), ID);
        assertTrue(scanStore.save());
        Path scanFile = data().resolve("scan").resolve(ID + ".json");
        FileTime scanTime = FileTime.fromMillis(1_000_000_000L);
        Files.setLastModifiedTime(scanFile, scanTime);
        byte[] scanBytes = Files.readAllBytes(scanFile);
        WrappedModel model = load(here);
        model.applyScan(new ScanSnapshot(
                List.of(record("scan-2019", NAME, LocalDateTime.of(2019, 6, 1, 10, 0), 3)),
                Map.of(2025, List.of(Map.of("Elsewhere#7", new WorldTally(9, 0, 0, 0, 0, 0, Map.of(), 50)))),
                Set.of("OldName")));
        model.refresh(TODAY);
        TotalStore before = TotalStore.load(data(), ID);
        Map<String, FileRecord> records = byFingerprint(before);
        List<Map<String, WorldTally>> worlds = before.worldsExcept(here, 2025);
        assertEquals(1, worlds.size());
        OldData old = totalOnDisk();
        assertEquals(2, old.version);
        Json.write(totalFile(), old, true);
        load(here).refresh(TODAY);
        TotalStore after = TotalStore.load(data(), ID);
        assertEquals(records, byFingerprint(after));
        assertFalse(records.containsKey("scan-2019"));
        assertEquals(worlds, after.worldsExcept(here, 2025));
        assertTrue(after.isMerged(here));
        assertTrue(after.isMerged(third));
        assertArrayEquals(scanBytes, Files.readAllBytes(scanFile));
        assertEquals(scanTime, Files.getLastModifiedTime(scanFile));
    }
}
