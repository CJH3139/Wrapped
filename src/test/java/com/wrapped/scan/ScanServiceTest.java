package com.wrapped.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wrapped.TestModels;
import com.wrapped.WrappedModel;
import com.wrapped.stats.FileRecord;
import com.wrapped.store.ScanStore;
import com.wrapped.store.TotalStore;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ScanServiceTest {
    private static final String NAME = "iCJH";
    private static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final LocalDate TODAY = LocalDate.of(2026, 10, 27);
    private static final long PATIENT_MS = 120_000;

    @TempDir
    Path home;

    private Path game;
    private Path data;
    private ScanStore store;
    private WrappedModel model;
    private final List<String> opened = Collections.synchronizedList(new ArrayList<>());

    @BeforeEach
    void setUp() throws IOException {
        game = Files.createDirectories(home.resolve("a/b/c/d/game/logs")).getParent();
        data = home.resolve("data");
        model = TestModels.load(game, data, NAME, ID, TODAY);
        store = ScanStore.load(data, ID);
    }

    private static String[] play(String host) {
        return new String[] {
                "[10:00:00] [main/INFO]: Setting user: " + NAME,
                "[10:00:05] [Render thread/INFO]: Connecting to " + host + ", 25565",
                "[11:00:00] [Render thread/INFO]: [CHAT] <" + NAME + "> hello " + host,
                "[11:30:00] [Render thread/INFO]: Stopping!"};
    }

    private Source source(String name) {
        Path dir = home.resolve("insts").resolve(name);
        return new Source("Test Launcher", false, dir.resolve("logs"), Optional.of(dir), name);
    }

    private Source withLogs(String name, String... files) {
        Source source = source(name);
        Tree tree = Tree.at(source.logDir()).dir("");
        for (String file : files) {
            tree.log("", file, play(name + "-" + file));
        }
        return source;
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

    private Env env() {
        return new Env(Env.Os.LINUX, home, Map.of(), game, game, Optional.empty());
    }

    private ScanFiles files(Env env) {
        ScanFiles files = new ScanFiles(env);
        files.trace = (operation, path) -> {
            if (operation.equals("readLog")) {
                opened.add(home.relativize(path).toString().replace('\\', '/'));
            }
        };
        return files;
    }

    private ScanService service(Env env, ScanFiles files, List<Source> sources) {
        return new ScanService(env, files, store, List.of(fixed(sources)), model, NAME, ID, id -> false,
                ScanService.WORLDS_STAGE, PATIENT_MS);
    }

    private ScanService service(Source... sources) {
        Env env = env();
        return service(env, files(env), List.of(sources));
    }

    private static Consumer<ScanService.Progress> ignore() {
        return p -> {
        };
    }

    private static Set<String> fingerprints(ScanSnapshot snapshot) {
        return snapshot.records().stream().map(FileRecord::fingerprint).collect(Collectors.toSet());
    }

    private Set<String> storedFingerprints(Source source) {
        return store.sources().get(source.key()).files().values().stream().map(ScanStore.FileEntry::fingerprint)
                .collect(Collectors.toSet());
    }

    @Test
    void runDoesNothingUntilChoiceIsOn() {
        ScanService service = service(withLogs("A", "2026-03-01-1.log.gz"));
        assertEquals(Optional.empty(), service.run(TODAY, true, ignore()));
        assertEquals(ScanSnapshot.EMPTY, service.snapshot());
        store.choose(ScanStore.Choice.OFF);
        assertEquals(Optional.empty(), service.run(TODAY, true, ignore()));
        assertEquals(ScanSnapshot.EMPTY, service.snapshot());
        assertEquals(List.of(), opened);
        assertEquals(Map.of(), store.sources());
    }

    @Test
    void yesRunReadsEverySourceOnce() {
        Source a = withLogs("A", "2026-03-01-1.log.gz", "2026-03-02-1.log.gz");
        Source b = withLogs("B", "2026-04-01-1.log.gz");
        Source c = withLogs("C", "latest.log");
        ScanService service = service(a, b, c);
        store.choose(ScanStore.Choice.ON);
        List<ScanService.Progress> progress = new ArrayList<>();
        Optional<ScanSnapshot> result = service.run(TODAY, false, progress::add);
        assertTrue(result.isPresent());
        assertEquals(List.of("insts/A/logs/2026-03-01-1.log.gz", "insts/A/logs/2026-03-02-1.log.gz",
                "insts/B/logs/2026-04-01-1.log.gz", "insts/C/logs/latest.log"), opened.stream().sorted().toList());
        assertEquals(List.of(new ScanService.Progress(0, 3), new ScanService.Progress(1, 3),
                new ScanService.Progress(2, 3), new ScanService.Progress(3, 3)), progress);
        assertEquals(4, result.get().records().size());
        assertEquals(result.get(), service.snapshot());
        assertEquals(Set.of(a.key(), b.key(), c.key()), store.sources().keySet());
        ScanStore reloaded = ScanStore.load(data, ID);
        assertEquals(Set.of(a.key(), b.key(), c.key()), reloaded.sources().keySet());
        assertEquals(3, reloaded.sources().get(a.key()).files().size() + reloaded.sources().get(b.key()).files().size());
    }

    @Test
    void folderWithOnlyLatestIsCountedAfterARun() {
        Source only = withLogs("Only", "latest.log");
        ScanService service = service(only);
        store.choose(ScanStore.Choice.ON);
        ScanSnapshot snapshot = service.run(TODAY, true, ignore()).orElseThrow();
        assertEquals(1, snapshot.records().size());
        assertEquals("latest.log", snapshot.records().get(0).fileName());
        assertTrue(store.sources().containsKey(only.key()));
        assertEquals(Map.of(), store.sources().get(only.key()).files());
        assertEquals(snapshot, service.snapshot());
    }

    @Test
    void freshLatestFromAnEarlierRunDoesNotLinger() throws IOException {
        Source a = withLogs("A", "2026-03-01-1.log.gz", "latest.log");
        ScanService service = service(a);
        store.choose(ScanStore.Choice.ON);
        assertEquals(2, service.run(TODAY, true, ignore()).orElseThrow().records().size());
        Files.delete(a.logDir().resolve("latest.log"));
        ScanSnapshot second = service.run(TODAY, true, ignore()).orElseThrow();
        assertEquals(storedFingerprints(a), fingerprints(second));
        assertEquals(1, second.records().size());
        assertEquals(second, service.snapshot());
    }

    @Test
    void secondRunWithinIntervalIsSkippedUnlessForced() {
        ScanService service = service(withLogs("A", "2026-03-01-1.log.gz"));
        store.choose(ScanStore.Choice.ON);
        assertTrue(service.run(TODAY, false, ignore()).isPresent());
        opened.clear();
        assertEquals(Optional.empty(), service.run(TODAY, false, ignore()));
        assertTrue(service.run(TODAY, true, ignore()).isPresent());
        assertEquals(1, service.snapshot().records().size());
        assertEquals(List.of(), opened);
    }

    private ScanSnapshot interrupted(Runnable whileBlocked) throws Exception {
        Source a = withLogs("A", "2026-03-01-1.log.gz");
        Source b = withLogs("B", "2026-04-01-1.log.gz");
        Env env = env();
        ScanFiles files = new ScanFiles(env);
        CountDownLatch blocked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        files.trace = (operation, path) -> {
            if (operation.equals("list") && path.equals(b.logDir())) {
                blocked.countDown();
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        };
        ScanService service = service(env, files, List.of(b, a));
        store.choose(ScanStore.Choice.ON);
        CompletableFuture<Optional<ScanSnapshot>> run = CompletableFuture.supplyAsync(
                () -> service.run(TODAY, true, ignore()));
        try {
            assertTrue(blocked.await(10, TimeUnit.SECONDS));
            assertEquals(Optional.empty(), service.run(TODAY, false, ignore()));
            whileBlocked.run();
        } finally {
            release.countDown();
        }
        Optional<ScanSnapshot> result = run.get(20, TimeUnit.SECONDS);
        assertTrue(result.isPresent());
        files.trace = (operation, path) -> {
        };
        return result.get();
    }

    @Test
    void turningOffMidRunDiscardsResult() throws Exception {
        assertEquals(ScanSnapshot.EMPTY, interrupted(() -> store.choose(ScanStore.Choice.OFF)));
        assertEquals(ScanStore.Choice.OFF, store.choice());
    }

    @Test
    void forgetMidRunDiscardsResult() throws Exception {
        assertEquals(ScanSnapshot.EMPTY, interrupted(store::forget));
        assertEquals(ScanStore.Choice.ON, store.choice());
    }

    @Test
    void protectedMacFoldersAreNotTouchedBeforeRun() {
        Tree.at(home).file("Documents/curseforge/minecraft/Instances/P/minecraftinstance.json", "{}")
                .dir("Documents/curseforge/minecraft/Instances/P/logs").dir("Desktop/MultiMC/instances")
                .dir("Downloads/MultiMC/instances").dir("Library/Application Support/minecraft");
        Env mac = new Env(Env.Os.MAC, home, Map.of(), game, game, Optional.empty());
        ScanFiles files = new ScanFiles(mac);
        List<Path> touched = Collections.synchronizedList(new ArrayList<>());
        files.trace = (operation, path) -> touched.add(path.toAbsolutePath().normalize());
        ScanService service = new ScanService(mac, files, store, Locators.all(), model, NAME, ID, id -> false);
        List<String> launchers = service.launchersPresent();
        assertEquals(List.of("Minecraft Launcher"), launchers);
        assertFalse(launchers.contains("CurseForge"), launchers.toString());
        assertFalse(touched.isEmpty());
        for (String folder : List.of("Documents", "Desktop", "Downloads")) {
            Path root = home.resolve(folder).toAbsolutePath().normalize();
            for (Path path : touched) {
                assertFalse(path.startsWith(root), path.toString());
            }
        }
        assertEquals(Optional.empty(), service.run(TODAY, true, ignore()));
        for (String folder : List.of("Documents", "Desktop", "Downloads")) {
            Path root = home.resolve(folder).toAbsolutePath().normalize();
            for (Path path : touched) {
                assertFalse(path.startsWith(root), path.toString());
            }
        }
    }

    @Test
    void sandboxRunsOnlyAddedFolders() {
        Source a = withLogs("A", "2026-03-01-1.log.gz");
        Path added = home.resolve("added");
        Tree.at(added).log("logs", "2026-05-01-1.log.gz", play("added"));
        Env sandbox = new Env(Env.Os.LINUX, home, Map.of("INSIDE_MODRINTH_SANDBOX", "1"), game, game, Optional.empty());
        ScanService service = service(sandbox, files(sandbox), List.of(a));
        assertTrue(service.sandboxed());
        assertEquals(List.of(), service.launchersPresent());
        store.addFolder(added.toString());
        store.choose(ScanStore.Choice.ON);
        ScanSnapshot snapshot = service.run(TODAY, true, ignore()).orElseThrow();
        assertEquals(List.of("added/logs/2026-05-01-1.log.gz"), opened);
        assertEquals(Set.of(TotalStore.key(added.resolve("logs"))), store.sources().keySet());
        assertEquals(1, snapshot.records().size());
        assertEquals("2026-05-01-1.log.gz", snapshot.records().get(0).fileName());
    }

    @Test
    void namesFromScannedUserCachesAreInSnapshot() {
        Source a = withLogs("A", "2026-03-01-1.log.gz");
        Source b = withLogs("B", "2026-04-01-1.log.gz");
        Tree.at(a.gameDir().orElseThrow()).file("usercache.json", "[{\"name\":\"OldName\",\"uuid\":\"" + ID
                + "\",\"expiresOn\":\"x\"},{\"name\":\"Someone\",\"uuid\":\"" + UUID.randomUUID() + "\"}]");
        Tree.at(b.gameDir().orElseThrow()).file("usercache.json", "[{\"name\":\"Older\",\"uuid\":\"" + ID + "\"}]");
        ScanService service = service(a, b);
        store.choose(ScanStore.Choice.ON);
        ScanSnapshot snapshot = service.run(TODAY, true, ignore()).orElseThrow();
        assertEquals(Set.of("OldName", "Older"), snapshot.names());
        assertEquals(new HashSet<>(snapshot.names()), service.snapshot().names());
    }

    @Test
    void snapshotIsEmptyAfterOffOrForgetEvenAfterACompletedRun() {
        ScanService service = service(withLogs("A", "2026-03-01-1.log.gz", "latest.log"));
        store.choose(ScanStore.Choice.ON);
        assertEquals(2, service.run(TODAY, true, ignore()).orElseThrow().records().size());
        store.forget();
        assertEquals(ScanSnapshot.EMPTY, service.snapshot());
        assertEquals(2, service.run(TODAY, true, ignore()).orElseThrow().records().size());
        store.choose(ScanStore.Choice.OFF);
        assertEquals(ScanSnapshot.EMPTY, service.snapshot());
    }

    @Test
    void forgetDuringAParseLeavesNoRecords() throws Exception {
        Source a = withLogs("A", "2026-03-01-1.log.gz", "2026-03-02-1.log.gz");
        Env env = env();
        List<String> prints = new ArrayList<>();
        for (String name : List.of("2026-03-01-1.log.gz", "2026-03-02-1.log.gz")) {
            prints.add(new ScanFiles(env).readLog(a.logDir().resolve(name), line -> {
            }).orElseThrow());
        }
        ScanFiles files = new ScanFiles(env);
        CountDownLatch blocked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        files.trace = (operation, path) -> {
            if (operation.equals("readLog") && path.getFileName().toString().equals("2026-03-01-1.log.gz")) {
                blocked.countDown();
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        };
        ScanService service = service(env, files, List.of(a));
        store.choose(ScanStore.Choice.ON);
        CompletableFuture<Optional<ScanSnapshot>> run = CompletableFuture.supplyAsync(
                () -> service.run(TODAY, true, ignore()));
        try {
            assertTrue(blocked.await(10, TimeUnit.SECONDS));
            store.forget();
        } finally {
            release.countDown();
        }
        assertEquals(Optional.of(ScanSnapshot.EMPTY), run.get(20, TimeUnit.SECONDS));
        assertEquals(Map.of(), store.sources().get(a.key()).files());
        for (String print : prints) {
            assertEquals(Optional.empty(), store.record(print));
        }
        assertTrue(store.save());
        ScanStore reloaded = ScanStore.load(data, ID);
        assertEquals(Map.of(), reloaded.sources().get(a.key()).files());
        for (String print : prints) {
            assertEquals(Optional.empty(), reloaded.record(print));
        }
        assertEquals(ScanSnapshot.EMPTY, service.snapshot());
    }

    @Test
    void unusableStoreGivesNoSnapshotAndNoRun() throws IOException {
        ScanService service = service(withLogs("A", "2026-03-01-1.log.gz"));
        store.choose(ScanStore.Choice.ON);
        assertEquals(1, service.run(TODAY, true, ignore()).orElseThrow().records().size());
        Files.writeString(data.resolve("scan").resolve(ID + ".json"), "{\"version\": 99, \"choice\": \"ON\"}");
        assertFalse(store.save());
        assertFalse(store.usable());
        assertEquals(ScanStore.Choice.ON, store.choice());
        assertEquals(ScanSnapshot.EMPTY, service.snapshot());
        opened.clear();
        assertEquals(Optional.empty(), service.run(TODAY, true, ignore()));
        assertEquals(List.of(), opened);
    }

    @Test
    void ownLogFoldersAreLookedUpForEveryRunAndView() {
        Source a = withLogs("A", "2026-03-01-1.log.gz");
        Source b = withLogs("B", "2026-04-01-1.log.gz");
        List<Path> own = new java.util.concurrent.CopyOnWriteArrayList<>(List.of(game.resolve("logs")));
        model = TestModels.load(game, data, NAME, ID, TODAY,
                dir -> new com.wrapped.store.LogDirs(dir.resolve("logs"), own, Optional.empty()));
        ScanService service = service(a, b);
        store.choose(ScanStore.Choice.ON);
        assertEquals(2, service.run(TODAY, true, ignore()).orElseThrow().records().size());
        own.add(a.logDir());
        assertEquals(storedFingerprints(b), fingerprints(service.snapshot()));
        assertEquals(ScanView.State.THIS_INSTANCE, service.rows().stream().filter(row -> row.key().equals(a.key()))
                .findFirst().orElseThrow().state());
        opened.clear();
        assertEquals(storedFingerprints(b), fingerprints(service.run(TODAY, true, ignore()).orElseThrow()));
        assertFalse(opened.stream().anyMatch(path -> path.startsWith("insts/A/")), opened.toString());
    }

    @Test
    void forcedRunDuringARunHappensOnceAfterwards() throws Exception {
        Source a = withLogs("A", "2026-03-01-1.log.gz");
        Source b = withLogs("B", "2026-04-01-1.log.gz");
        Env env = env();
        ScanFiles files = new ScanFiles(env);
        CountDownLatch blocked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        List<Path> listed = Collections.synchronizedList(new ArrayList<>());
        files.trace = (operation, path) -> {
            if (!operation.equals("list") || !(path.equals(a.logDir()) || path.equals(b.logDir()))) {
                return;
            }
            listed.add(path);
            if (path.equals(b.logDir()) && blocked.getCount() > 0) {
                blocked.countDown();
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        };
        ScanService service = service(env, files, List.of(b, a));
        store.choose(ScanStore.Choice.ON);
        CompletableFuture<Optional<ScanSnapshot>> run = CompletableFuture.supplyAsync(
                () -> service.run(TODAY, false, ignore()));
        try {
            assertTrue(blocked.await(10, TimeUnit.SECONDS));
            assertEquals(Optional.empty(), service.run(TODAY, true, ignore()));
            assertEquals(Optional.empty(), service.run(TODAY, true, ignore()));
        } finally {
            release.countDown();
        }
        assertEquals(2, run.get(20, TimeUnit.SECONDS).orElseThrow().records().size());
        assertEquals(List.of(b.logDir(), a.logDir(), b.logDir(), a.logDir()), listed);
        assertEquals(Optional.empty(), service.run(TODAY, false, ignore()));
        assertEquals(4, listed.size());
    }
}
