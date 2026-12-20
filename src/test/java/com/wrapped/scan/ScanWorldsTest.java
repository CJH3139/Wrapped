package com.wrapped.scan;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.wrapped.TestModels;
import com.wrapped.WrappedModel;
import com.wrapped.cards.Card;
import com.wrapped.sessions.Session;
import com.wrapped.stats.FileRecord;
import com.wrapped.store.ScanStore;
import com.wrapped.store.TotalStore;
import com.wrapped.world.WorldTally;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.UserPrincipal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ScanWorldsTest {
    private static final String NAME = "iCJH";
    private static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final LocalDate TODAY = LocalDate.of(2026, 10, 27);
    private static final int YEAR = TODAY.getYear();
    private static final long OLD_PLAY = 20L * 3600 * 1000;
    private static final long PATIENT_MS = 120_000;
    private static final LocalDateTime MADE = LocalDateTime.of(YEAR, 6, 1, 10, 0);
    private static final LocalDateTime PLAYED = LocalDateTime.of(YEAR, 6, 1, 12, 0);
    private static final LocalDateTime LATER = LocalDateTime.of(YEAR, 6, 2, 12, 0);

    private record Op(String operation, Path path) {}

    @TempDir
    Path home;

    private Path game;
    private Path data;
    private ScanStore store;
    private WrappedModel model;
    private final List<Op> trace = Collections.synchronizedList(new ArrayList<>());

    @BeforeEach
    void setUp() {
        game = home.resolve("running").resolve("game");
        Tree.at(game).log("logs", YEAR + "-01-01-1.log.gz", play("here"));
        data = home.resolve("data");
        store = ScanStore.load(data, ID);
    }

    private static String[] play(String host) {
        return new String[] {
                "[10:00:00] [main/INFO]: Setting user: " + NAME,
                "[10:00:05] [Render thread/INFO]: Connecting to " + host + ", 25565",
                "[11:30:00] [Render thread/INFO]: Stopping!"};
    }

    private WrappedModel model() {
        if (model == null) {
            model = TestModels.load(game, data, NAME, ID, TODAY);
        }
        return model;
    }

    private Source source(String name) {
        return source(name, YEAR + "-01-02-1.log.gz");
    }

    private Source source(String name, String log) {
        Path dir = home.resolve("insts").resolve(name);
        Tree.at(dir).log("logs", log, play(name));
        return new Source("Test Launcher", false, dir.resolve("logs"), Optional.of(dir), name);
    }

    private static Path gameDir(Source source) {
        return source.gameDir().orElseThrow();
    }

    private static String key(Source source) {
        return TotalStore.key(gameDir(source));
    }

    private static String stats(int mined, long playTicks) {
        return "{\"stats\":{\"minecraft:mined\":{\"minecraft:stone\":" + mined
                + "},\"minecraft:used\":{\"minecraft:stone\":5,\"minecraft:diamond_sword\":2}"
                + ",\"minecraft:custom\":{\"minecraft:play_time\":" + playTicks + "}}}";
    }

    private static Path world(Path gameDir, String name, int mined, long playTicks) throws IOException {
        Path world = gameDir.resolve("saves").resolve(name);
        Path file = Files.createDirectories(world.resolve("stats")).resolve(ID + ".json");
        Files.writeString(file, stats(mined, playTicks));
        Files.getFileAttributeView(file, BasicFileAttributeView.class).setTimes(at(PLAYED), null, at(MADE));
        Files.getFileAttributeView(world, BasicFileAttributeView.class).setTimes(null, null, at(MADE));
        return file;
    }

    private static WorldTally tally(int mined, long playTicks) {
        return new WorldTally(mined, 5, 0, 0, 0, 0, Map.of(), playTicks);
    }

    private static FileTime at(LocalDateTime time) {
        return FileTime.from(time.atZone(ZoneId.systemDefault()).toInstant());
    }

    private static Locator fixed(List<Source> sources) {
        return new Locator() {
            @Override
            public String name() {
                return "Test Launcher";
            }

            @Override
            public List<Path> defaultRoots(Env env) {
                return List.of();
            }

            @Override
            public List<Source> find(Env env, ScanFiles files) {
                return sources;
            }
        };
    }

    private ScanService service(Source... sources) {
        return service(new ScanFiles(env()), sources);
    }

    private Env env() {
        return new Env(Env.Os.LINUX, home, Map.of(), game, game, Optional.empty());
    }

    private ScanService service(ScanFiles files, Source... sources) {
        return service(files, true, PATIENT_MS, sources);
    }

    private ScanService service(ScanFiles files, boolean worldsStage, long timeoutMs, Source... sources) {
        BiConsumer<String, Path> previous = files.trace;
        files.trace = (operation, path) -> {
            trace.add(new Op(operation, path));
            previous.accept(operation, path);
        };
        return traced(files, worldsStage, timeoutMs, sources);
    }

    private ScanService traced(ScanFiles files, boolean worldsStage, long timeoutMs, Source... sources) {
        return new ScanService(env(), files, store, List.of(fixed(List.of(sources))), model(), NAME, ID,
                id -> id.equals("minecraft:stone"), worldsStage, timeoutMs);
    }

    private ScanSnapshot run(ScanService service) {
        return service.run(TODAY, true, progress -> {
        }).orElseThrow();
    }

    private Set<Path> worldReads() {
        synchronized (trace) {
            return trace.stream().filter(op -> op.operation().equals("worlds"))
                    .map(op -> op.path().toAbsolutePath().normalize()).collect(Collectors.toSet());
        }
    }

    private static long mined(List<Card> deck) {
        return deck.stream().filter(c -> c instanceof Card.Blocks).mapToLong(c -> ((Card.Blocks) c).mined())
                .findFirst().orElse(0);
    }

    private static Map<String, String> state(Path root) throws IOException {
        Map<String, String> out = new TreeMap<>();
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path path : walk.toList()) {
                BasicFileAttributes attrs = Files.readAttributes(path, BasicFileAttributes.class,
                        LinkOption.NOFOLLOW_LINKS);
                out.put(path.toString(), attrs.isDirectory() + " " + attrs.size() + " "
                        + attrs.lastModifiedTime().toMillis());
            }
        }
        return out;
    }

    @Test
    void worldWhollyInsideYearIsCounted() throws IOException {
        Source a = source("A");
        world(gameDir(a), "Fresh", 30, 100);
        ScanService service = service(a);
        store.choose(ScanStore.Choice.ON);
        ScanSnapshot snapshot = run(service);
        assertEquals(Map.of(YEAR, List.of(Map.of("Fresh", tally(30, 100)))), snapshot.worlds());
        assertEquals(snapshot, service.snapshot());
        assertEquals(Map.of(key(a), Map.of(YEAR, Map.of("Fresh", tally(30, 100)))), ScanStore.load(data, ID).worlds());
        assertFalse(Files.exists(data.resolve("scan").resolve("no-snapshots")));
    }

    @Test
    void worldOlderThanTheYearIsLeftOut() throws IOException {
        Source a = source("A");
        world(gameDir(a), "Copied", 5000, OLD_PLAY);
        Path last = world(gameDir(a), "LastYear", 40, 100);
        Files.setLastModifiedTime(last, at(LocalDateTime.of(YEAR - 1, 6, 1, 12, 0)));
        ScanService service = service(a);
        store.choose(ScanStore.Choice.ON);
        assertEquals(Map.of(), run(service).worlds());
        assertEquals(Map.of(key(a), Map.of()), store.worlds());
    }

    @Test
    void gameDirWithEntryInTotalIsSkipped() throws IOException {
        Source a = source("A");
        Source b = source("B");
        world(gameDir(a), "WA", 10, 100);
        world(gameDir(b), "WB", 20, 100);
        ScanService service = service(a, b);
        store.choose(ScanStore.Choice.ON);
        run(service);
        assertEquals(Set.of(key(a), key(b)), store.worlds().keySet());
        TestModels.load(gameDir(b), data, NAME, ID, TODAY).answerMerge(true);
        model().refresh(TODAY);
        assertTrue(model().hasWorlds(key(b)));
        assertEquals(Map.of(YEAR, List.of(Map.of("WA", tally(10, 100)))), service.snapshot().worlds());
        trace.clear();
        ScanSnapshot second = run(service);
        assertEquals(Map.of(YEAR, List.of(Map.of("WA", tally(10, 100)))), second.worlds());
        assertEquals(Set.of(gameDir(a).toAbsolutePath().normalize()), worldReads());
    }

    @Test
    void runningGameDirIsSkipped() throws IOException {
        world(game, "Home", 10, 100);
        Path lunar = home.resolve("lunar").resolve("logs");
        Tree.at(lunar).log("", YEAR + "-01-03-1.log.gz", play("lunar"));
        Source shared = new Source("Test Launcher", false, lunar, Optional.of(game), "Lunar");
        Source a = source("A");
        world(gameDir(a), "WA", 30, 100);
        ScanService service = service(shared, a);
        store.choose(ScanStore.Choice.ON);
        ScanSnapshot snapshot = run(service);
        assertEquals(Map.of(YEAR, List.of(Map.of("WA", tally(30, 100)))), snapshot.worlds());
        assertFalse(store.worlds().containsKey(TotalStore.key(game)));
        assertFalse(worldReads().contains(game.toAbsolutePath().normalize()));
        store.putWorlds(TotalStore.key(game), Map.of(YEAR, Map.of("Home", tally(10, 100))));
        assertEquals(snapshot.worlds(), service.snapshot().worlds());
    }

    @Test
    void copiedWorldCountsOnceWithLargerPlayTime() throws IOException {
        world(game, "Home", 10, 100);
        Source a = source("A");
        Source b = source("B");
        world(gameDir(a), "Copy", 25, 300);
        world(gameDir(b), "Copy", 99, 50);
        world(gameDir(b), "OnlyB", 7, 100);
        WrappedModel m = model();
        assertEquals(10, mined(m.deck(YEAR, true)));
        ScanService service = service(a, b);
        store.choose(ScanStore.Choice.ON);
        ScanSnapshot snapshot = run(service);
        assertEquals(Map.of(YEAR, List.of(Map.of("OnlyB", tally(7, 100)))), snapshot.worlds());
        assertEquals(Map.of(key(a), Map.of(), key(b), Map.of(YEAR, Map.of("OnlyB", tally(7, 100)))), store.worlds());
        assertTrue(m.applyScan(snapshot));
        assertEquals(17, mined(m.deck(YEAR, true)));
        assertEquals(10, mined(m.deck(YEAR, false)));
    }

    @Test
    void copyOfAWorldInATotalDirContributesNothing() throws IOException {
        Source d = source("D");
        Source a = source("A");
        world(gameDir(d), "Old", 900, OLD_PLAY);
        world(gameDir(a), "Old", 900, 100);
        world(gameDir(a), "Mine", 3, 100);
        TestModels.load(gameDir(d), data, NAME, ID, TODAY).answerMerge(true);
        assertTrue(model().hasWorlds(key(d)));
        assertEquals(List.of(), TotalStore.load(data, ID).worldsExcept(game, YEAR));
        ScanService service = service(d, a);
        store.choose(ScanStore.Choice.ON);
        ScanSnapshot snapshot = run(service);
        assertEquals(Map.of(YEAR, List.of(Map.of("Mine", tally(3, 100)))), snapshot.worlds());
        assertEquals(Map.of(key(a), Map.of(YEAR, Map.of("Mine", tally(3, 100)))), store.worlds());
        assertTrue(worldIdentityReads().contains(gameDir(d).toAbsolutePath().normalize()));
        assertFalse(worldReads().contains(gameDir(d).toAbsolutePath().normalize()));
    }

    private Set<Path> worldIdentityReads() {
        synchronized (trace) {
            return trace.stream().filter(op -> op.operation().equals("worldIdentities"))
                    .map(op -> op.path().toAbsolutePath().normalize()).collect(Collectors.toSet());
        }
    }

    @Test
    void unlistableRunningSavesDoNotStopOtherDirs() throws IOException {
        world(game, "Home", 10, 100);
        Source a = source("A");
        world(gameDir(a), "Fresh", 30, 100);
        Path running = game.toAbsolutePath().normalize();
        ScanFiles files = new ScanFiles(env(), ScanFiles.LIST_CAP, path -> path.toAbsolutePath().normalize()
                .startsWith(running) && path.getFileName().toString().equals(ID + ".json"));
        assertEquals(Optional.empty(), files.worldIdentities(game, ID));
        ScanService service = service(files, a);
        store.choose(ScanStore.Choice.ON);
        ScanSnapshot snapshot = run(service);
        assertEquals(Map.of(YEAR, List.of(Map.of("Fresh", tally(30, 100)))), snapshot.worlds());
        assertEquals(Map.of(key(a), Map.of(YEAR, Map.of("Fresh", tally(30, 100)))), store.worlds());
    }

    @Test
    void missingLogFolderSkipsWorldsButEmptyOneDoesNot() throws IOException {
        Source a = source("A");
        Source b = source("B");
        Path statsA = world(gameDir(a), "WA", 10, 100);
        Path statsB = world(gameDir(b), "WB", 20, 100);
        ScanService service = service(a, b);
        store.choose(ScanStore.Choice.ON);
        run(service);
        assertEquals(Map.of(key(a), Map.of(YEAR, Map.of("WA", tally(10, 100))),
                key(b), Map.of(YEAR, Map.of("WB", tally(20, 100)))), store.worlds());
        try (Stream<Path> logs = Files.list(a.logDir())) {
            for (Path log : logs.toList()) {
                Files.delete(log);
            }
        }
        Files.delete(a.logDir());
        Files.writeString(a.logDir(), "not a folder");
        try (Stream<Path> logs = Files.list(b.logDir())) {
            for (Path log : logs.toList()) {
                Files.delete(log);
            }
        }
        Files.writeString(statsA, stats(11, 100));
        Files.writeString(statsB, stats(21, 100));
        Files.setLastModifiedTime(statsA, at(LATER));
        Files.setLastModifiedTime(statsB, at(LATER));
        trace.clear();
        run(service);
        assertEquals(Map.of(key(a), Map.of(YEAR, Map.of("WA", tally(10, 100))),
                key(b), Map.of(YEAR, Map.of("WB", tally(21, 100)))), store.worlds());
        assertEquals(Set.of(gameDir(b).toAbsolutePath().normalize()), worldReads());
    }

    @Test
    void worldInRunningSavesAndOneScannedDirContributesNothing() throws IOException {
        world(game, "Shared", 10, 100);
        world(game, "OldHere", 1, OLD_PLAY);
        Source a = source("A");
        world(gameDir(a), "Shared", 500, 200);
        world(gameDir(a), "OldHere", 600, 200);
        world(gameDir(a), "Mine", 3, 100);
        WrappedModel m = model();
        ScanService service = service(a);
        store.choose(ScanStore.Choice.ON);
        ScanSnapshot snapshot = run(service);
        assertEquals(Map.of(YEAR, List.of(Map.of("Mine", tally(3, 100)))), snapshot.worlds());
        m.applyScan(snapshot);
        assertEquals(13, mined(m.deck(YEAR, true)));
    }

    @Test
    void offlineWorldFilesSkipTheGameDir() throws IOException {
        Source a = source("A");
        Path stats = world(gameDir(a), "Fresh", 30, 100);
        Path worldDir = stats.getParent().getParent();
        Path inA = gameDir(a).toAbsolutePath().normalize();
        AtomicReference<String> offlineName = new AtomicReference<>("");
        ScanFiles files = new ScanFiles(env(), ScanFiles.LIST_CAP, path -> path.toAbsolutePath().normalize()
                .startsWith(inA) && path.getFileName().toString().equals(offlineName.get()));
        ScanService service = service(files, a);
        store.choose(ScanStore.Choice.ON);
        run(service);
        assertEquals(Map.of(key(a), Map.of(YEAR, Map.of("Fresh", tally(30, 100)))), store.worlds());
        Tree.at(worldDir).file("level.dat", "x").file("data/minecraft/world_gen_settings.dat", "x");
        Path newer = Files.createDirectories(worldDir.resolve("players").resolve("stats")).resolve(ID + ".json");
        int mined = 30;
        for (String name : List.of("level.dat", "world_gen_settings.dat", ID + ".json")) {
            mined++;
            Files.writeString(newer, stats(mined, 100));
            Files.setLastModifiedTime(newer, at(LATER));
            offlineName.set(name);
            run(service);
            assertEquals(Map.of(key(a), Map.of(YEAR, Map.of("Fresh", tally(mined - 1, 100)))), store.worlds(), name);
            offlineName.set("");
            run(service);
            assertEquals(Map.of(key(a), Map.of(YEAR, Map.of("Fresh", tally(mined, 100)))), store.worlds(), name);
        }
    }

    @Test
    void worldsStageOffCarriesNoWorlds() throws IOException {
        Source a = source("A");
        world(gameDir(a), "Fresh", 30, 100);
        ScanService service = service(new ScanFiles(env()), false, PATIENT_MS, a);
        store.choose(ScanStore.Choice.ON);
        store.putWorlds(key(a), Map.of(YEAR, Map.of("Fresh", tally(30, 100))));
        ScanSnapshot snapshot = run(service);
        assertEquals(Map.of(), snapshot.worlds());
        assertEquals(Map.of(), service.snapshot().worlds());
        assertEquals(1, snapshot.records().size());
        assertEquals(Set.of(), worldReads());
        assertTrue(ScanService.WORLDS_STAGE);
    }

    @Test
    void failedLogListingSkipsWorldsForThatGameDir() throws IOException {
        Source a = source("A");
        Path stats = world(gameDir(a), "Fresh", 30, 100);
        ScanFiles files = new ScanFiles(env());
        AtomicBoolean hang = new AtomicBoolean();
        CountDownLatch release = new CountDownLatch(1);
        Path logs = a.logDir().toAbsolutePath().normalize();
        files.trace = (operation, path) -> {
            if (hang.get() && operation.equals("list") && path.toAbsolutePath().normalize().equals(logs)) {
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        };
        ScanService patient = service(files, a);
        store.choose(ScanStore.Choice.ON);
        run(patient);
        assertEquals(Map.of(key(a), Map.of(YEAR, Map.of("Fresh", tally(30, 100)))), store.worlds());
        Files.writeString(stats, stats(77, 100));
        Files.setLastModifiedTime(stats, at(LATER));
        ScanService service = traced(files, true, 2_000, a);
        hang.set(true);
        trace.clear();
        try {
            run(service);
            assertEquals(Map.of(key(a), Map.of(YEAR, Map.of("Fresh", tally(30, 100)))), store.worlds());
            assertEquals(Set.of(), worldReads());
        } finally {
            release.countDown();
        }
    }

    @Test
    void absurdRecordDateAddsOneYearNotARange() {
        Session s = new Session(NAME, Session.Target.server("old.example.net"), LocalDateTime.of(1980, 5, 1, 10, 0),
                LocalDateTime.of(1980, 5, 1, 12, 0), false, 25565);
        FileRecord old = new FileRecord("1980-05-01-1.log.gz", false, "f1980", LocalDate.of(1980, 5, 1), List.of(s),
                Map.of());
        FileRecord future = new FileRecord("2999-01-01-1.log.gz", false, "f2999", LocalDate.of(2999, 1, 1), List.of(),
                Map.of());
        assertEquals(new TreeSet<>(Set.of(1980, 2024, YEAR)),
                ScanService.worldYears(Set.of(2024), List.of(old, future), TODAY));
    }

    @Test
    void failedSavesReadKeepsStoredTallies() throws IOException {
        Source a = source("A");
        Path stats = world(gameDir(a), "Fresh", 30, 100);
        ScanService service = service(a);
        store.choose(ScanStore.Choice.ON);
        run(service);
        Map<String, Map<Integer, Map<String, WorldTally>>> stored = store.worlds();
        assertEquals(Map.of(key(a), Map.of(YEAR, Map.of("Fresh", tally(30, 100)))), stored);
        Files.delete(stats);
        Path saves = gameDir(a).resolve("saves");
        Runnable restore = unlistable(saves);
        try {
            ScanSnapshot second = run(service);
            assertEquals(stored, store.worlds());
            assertEquals(stored, ScanStore.load(data, ID).worlds());
            assertEquals(Map.of(YEAR, List.of(Map.of("Fresh", tally(30, 100)))), second.worlds());
        } finally {
            restore.run();
        }
        run(service);
        assertEquals(Map.of(key(a), Map.of()), store.worlds());
    }

    private Runnable unlistable(Path dir) throws IOException {
        PosixFileAttributeView posix = Files.getFileAttributeView(dir, PosixFileAttributeView.class);
        Runnable restore;
        if (posix != null) {
            Set<PosixFilePermission> before = posix.readAttributes().permissions();
            posix.setPermissions(Set.of(PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE));
            restore = () -> {
                try {
                    posix.setPermissions(before);
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
            };
        } else {
            AclFileAttributeView acl = Files.getFileAttributeView(dir, AclFileAttributeView.class);
            assumeTrue(acl != null);
            List<AclEntry> before = acl.getAcl();
            UserPrincipal user = dir.getFileSystem().getUserPrincipalLookupService()
                    .lookupPrincipalByName(System.getProperty("user.name"));
            List<AclEntry> denied = new ArrayList<>();
            denied.add(AclEntry.newBuilder().setType(AclEntryType.DENY).setPrincipal(user)
                    .setPermissions(AclEntryPermission.LIST_DIRECTORY).build());
            denied.addAll(before);
            acl.setAcl(denied);
            restore = () -> {
                try {
                    acl.setAcl(before);
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
            };
        }
        boolean listable;
        try (Stream<Path> listed = Files.list(dir)) {
            listed.count();
            listable = true;
        } catch (IOException e) {
            listable = false;
        }
        if (listable || !Files.isDirectory(dir)) {
            restore.run();
        }
        assumeTrue(!listable && Files.isDirectory(dir));
        return restore;
    }

    @Test
    void scanOffRemovesWorldNumbers() throws IOException {
        Source a = source("A");
        world(gameDir(a), "Fresh", 30, 100);
        WrappedModel m = model();
        ScanService service = service(a);
        store.choose(ScanStore.Choice.ON);
        m.applyScan(run(service));
        assertEquals(30, mined(m.deck(YEAR, true)));
        store.choose(ScanStore.Choice.OFF);
        assertEquals(ScanSnapshot.EMPTY, service.snapshot());
        m.applyScan(service.snapshot());
        assertEquals(0, mined(m.deck(YEAR, true)));
        store.choose(ScanStore.Choice.ON);
        m.applyScan(service.snapshot());
        assertEquals(30, mined(m.deck(YEAR, true)));
        store.forget();
        assertEquals(Map.of(), service.snapshot().worlds());
        m.applyScan(service.snapshot());
        assertEquals(0, mined(m.deck(YEAR, true)));
    }

    @Test
    void nothingIsWrittenToTotalWorldsByInstance() throws IOException {
        world(game, "Home", 10, 100);
        Source a = source("A");
        world(gameDir(a), "Fresh", 30, 100);
        WrappedModel m = model();
        m.answerMerge(true);
        Path totalFile = data.resolve("total").resolve(ID + ".json");
        FileTime old = FileTime.fromMillis(1_000_000_000L);
        Files.setLastModifiedTime(totalFile, old);
        byte[] bytes = Files.readAllBytes(totalFile);
        ScanService service = service(a);
        store.choose(ScanStore.Choice.ON);
        m.applyScan(run(service));
        assertEquals(40, mined(m.deck(YEAR, true)));
        m.refresh(TODAY);
        m.applyScan(run(service));
        assertEquals(40, mined(m.deck(YEAR, true)));
        assertArrayEquals(bytes, Files.readAllBytes(totalFile));
        assertEquals(old, Files.getLastModifiedTime(totalFile));
        assertFalse(TotalStore.load(data, ID).hasWorlds(gameDir(a)));
    }

    @Test
    void nothingIsWrittenInsideScannedInstances() throws IOException {
        Source a = source("A");
        world(gameDir(a), "Fresh", 30, 100);
        world(gameDir(a), "Copied", 5000, OLD_PLAY);
        Source b = source("B");
        Path insts = home.resolve("insts");
        Map<String, String> before = state(insts);
        ScanService service = service(a, b);
        store.choose(ScanStore.Choice.ON);
        model().applyScan(run(service));
        model().applyScan(run(service));
        store.choose(ScanStore.Choice.OFF);
        model().applyScan(service.snapshot());
        assertEquals(before, state(insts));
    }

    @Test
    void disabledSourcesContributeNoWorlds() throws IOException {
        Source a = source("A");
        Source b = source("B");
        world(gameDir(a), "WA", 10, 100);
        world(gameDir(b), "WB", 20, 100);
        ScanService service = service(a, b);
        store.choose(ScanStore.Choice.ON);
        run(service);
        store.setToggle(a.key(), false);
        assertEquals(Map.of(YEAR, List.of(Map.of("WB", tally(20, 100)))), service.snapshot().worlds());
        assertTrue(store.worlds().containsKey(key(a)));
        trace.clear();
        run(service);
        assertEquals(Set.of(gameDir(b).toAbsolutePath().normalize()), worldReads());
    }

    @Test
    void staleRunStoresNoWorlds() throws Exception {
        Source a = source("A");
        world(gameDir(a), "Fresh", 30, 100);
        ScanFiles files = new ScanFiles(env());
        CountDownLatch blocked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        files.trace = (operation, path) -> {
            if (operation.equals("worlds") && blocked.getCount() > 0) {
                blocked.countDown();
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        };
        ScanService service = service(files, a);
        store.choose(ScanStore.Choice.ON);
        store.save();
        CompletableFuture<Optional<ScanSnapshot>> result = CompletableFuture.supplyAsync(
                () -> service.run(TODAY, true, progress -> {
                }));
        try {
            assertTrue(blocked.await(10, TimeUnit.SECONDS));
            store.choose(ScanStore.Choice.OFF);
        } finally {
            release.countDown();
        }
        assertEquals(Optional.of(ScanSnapshot.EMPTY), result.get(20, TimeUnit.SECONDS));
        assertEquals(Map.of(), store.worlds());
        assertEquals(Map.of(), ScanStore.load(data, ID).worlds());
        assertEquals(ScanStore.Choice.ON, ScanStore.load(data, ID).choice());
    }

    @Test
    void hangingSavesFolderIsSkipped() throws IOException {
        Source a = source("A");
        Source b = source("B");
        world(gameDir(a), "WA", 10, 100);
        world(gameDir(b), "WB", 20, 100);
        ScanFiles files = new ScanFiles(env());
        CountDownLatch release = new CountDownLatch(1);
        Path hung = gameDir(a).toAbsolutePath().normalize();
        files.trace = (operation, path) -> {
            if (operation.equals("worlds") && path.toAbsolutePath().normalize().equals(hung)) {
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        };
        ScanService service = service(files, true, 2_000, a, b);
        store.choose(ScanStore.Choice.ON);
        try {
            ScanSnapshot snapshot = run(service);
            assertEquals(Map.of(YEAR, List.of(Map.of("WB", tally(20, 100)))), snapshot.worlds());
            assertEquals(Set.of(key(b)), store.worlds().keySet());
        } finally {
            release.countDown();
        }
    }

    private static void crowd(Path gameDir) throws IOException {
        for (int i = 0; i < ScanFiles.MAX_WORLDS; i++) {
            Files.createDirectories(gameDir.resolve("saves").resolve("Empty" + i));
        }
    }

    private long savesListings(Path gameDir) {
        Path saves = gameDir.resolve("saves").toAbsolutePath().normalize();
        synchronized (trace) {
            return trace.stream().filter(op -> op.operation().equals("list")
                    && op.path().toAbsolutePath().normalize().equals(saves)).count();
        }
    }

    @Test
    void crowdedSavesFolderIsSkippedForTheWholeSession() throws IOException {
        Source a = source("A");
        Source b = source("B");
        world(gameDir(a), "WA", 10, 100);
        world(gameDir(b), "WB", 20, 100);
        crowd(gameDir(a));
        ScanService service = service(a, b);
        store.choose(ScanStore.Choice.ON);
        ScanSnapshot snapshot = run(service);
        assertEquals(Map.of(YEAR, List.of(Map.of("WB", tally(20, 100)))), snapshot.worlds());
        assertEquals(Set.of(key(b)), store.worlds().keySet());
        assertEquals(Set.of(gameDir(b).toAbsolutePath().normalize()), worldReads());
        assertEquals(1, savesListings(gameDir(a)));
        run(service);
        assertEquals(1, savesListings(gameDir(a)));
        assertEquals(Set.of(key(b)), store.worlds().keySet());
    }

    @Test
    void saveFolderAtTheCapIsStillRead() throws IOException {
        Source a = source("A");
        world(gameDir(a), "WA", 10, 100);
        for (int i = 0; i < ScanFiles.MAX_WORLDS - 1; i++) {
            Files.createDirectories(gameDir(a).resolve("saves").resolve("Empty" + i));
        }
        ScanService service = service(a);
        store.choose(ScanStore.Choice.ON);
        assertEquals(Map.of(YEAR, List.of(Map.of("WA", tally(10, 100)))), run(service).worlds());
    }

    @Test
    void crowdedRunningSavesAreLeftOutOfTheIdentities() throws IOException {
        world(game, "Shared", 10, 100);
        crowd(game);
        Source a = source("A");
        world(gameDir(a), "Shared", 500, 200);
        ScanService service = service(a);
        store.choose(ScanStore.Choice.ON);
        assertEquals(Map.of(YEAR, List.of(Map.of("Shared", tally(500, 200)))), run(service).worlds());
        assertEquals(Set.of(), worldIdentityReads());
    }

    @Test
    void cancelledWorldReadStopsAtTheNextWorld() throws IOException {
        Source a = source("A");
        for (String name : List.of("W1", "W2", "W3")) {
            world(gameDir(a), name, 10, 100);
        }
        Path saves = gameDir(a).resolve("saves").toAbsolutePath().normalize();
        ScanFiles files = new ScanFiles(env());
        AtomicBoolean cancelled = new AtomicBoolean();
        List<Path> worldsListed = Collections.synchronizedList(new ArrayList<>());
        files.trace = (operation, path) -> {
            Path parent = path.toAbsolutePath().normalize().getParent();
            if (operation.equals("list") && saves.equals(parent)) {
                worldsListed.add(path);
                cancelled.set(true);
            }
        };
        assertEquals(Optional.empty(), files.worlds(gameDir(a), data, Set.of(YEAR), ID, id -> true, cancelled::get));
        assertEquals(1, worldsListed.size());
        worldsListed.clear();
        cancelled.set(false);
        assertEquals(Optional.empty(), files.worldIdentities(gameDir(a), ID, () -> true));
        assertEquals(List.of(), worldsListed);
        assertEquals(Optional.of(Set.of("W1", "W2", "W3")), files.worldIdentities(gameDir(a), ID, () -> false));
    }

    @Test
    void yearOnlyInScannedLogsIsCovered() throws IOException {
        Source a = source("A", (YEAR - 1) + "-06-01-1.log.gz");
        Path stats = world(gameDir(a), "Old", 40, 100);
        Path worldDir = stats.getParent().getParent();
        FileTime made = at(LocalDateTime.of(YEAR - 1, 6, 1, 10, 0));
        try {
            Files.setAttribute(worldDir, "basic:creationTime", made);
            Files.setAttribute(stats, "basic:creationTime", made);
        } catch (IOException | UnsupportedOperationException e) {
            assumeTrue(false);
        }
        Files.setLastModifiedTime(stats, at(LocalDateTime.of(YEAR - 1, 6, 1, 12, 0)));
        assumeTrue(made.equals(Files.readAttributes(worldDir, BasicFileAttributes.class).creationTime())
                && made.equals(Files.readAttributes(stats, BasicFileAttributes.class).creationTime()));
        assertFalse(model().years().contains(YEAR - 1));
        ScanService service = service(a);
        store.choose(ScanStore.Choice.ON);
        ScanSnapshot snapshot = run(service);
        assertEquals(Map.of(YEAR - 1, List.of(Map.of("Old", tally(40, 100)))), snapshot.worlds());
    }
}
