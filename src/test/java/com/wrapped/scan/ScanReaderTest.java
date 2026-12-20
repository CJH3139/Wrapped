package com.wrapped.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wrapped.stats.FileRecord;
import com.wrapped.store.HistoryLoader;
import com.wrapped.store.InstanceCache;
import com.wrapped.store.LogDirs;
import com.wrapped.store.ScanStore;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ScanReaderTest {
    private static final String NAME = "iCJH";
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 10);
    private static final long NOW = LocalDateTime.of(2026, 3, 10, 12, 0).atZone(ZoneId.systemDefault()).toInstant()
            .toEpochMilli();
    private static final long HOUR = 60L * 60 * 1000;
    private static final long DAY = 24 * HOUR;
    private static final String[] PLAY = {
            "[10:00:00] [main/INFO]: Setting user: iCJH",
            "[10:00:05] [Render thread/INFO]: Connecting to minehut.com, 25565",
            "[11:00:00] [Render thread/INFO]: [CHAT] <iCJH> hello there",
            "[11:30:00] [Render thread/INFO]: Stopping!"};
    private static final String[] HEADERLESS = {
            "[00:00:00] [Render thread/INFO]: [CHAT] <iCJH> still here",
            "[00:30:00] [Render thread/INFO]: Stopping!"};

    @TempDir
    Path home;

    private Path logs;
    private ScanStore store;
    private ScanFiles files;
    private Source source;
    private final List<String> opened = Collections.synchronizedList(new ArrayList<>());

    @BeforeEach
    void setUp() throws IOException {
        logs = Files.createDirectories(home.resolve("inst/logs"));
        store = ScanStore.load(home.resolve("data"), UUID.randomUUID());
        Env env = new Env(Env.Os.LINUX, home, Map.of(), home.resolve("game"), home.resolve("game"), Optional.empty());
        files = new ScanFiles(env);
        files.trace = (operation, path) -> {
            if (operation.equals("readLog")) {
                opened.add(path.getFileName().toString());
            }
        };
        source = new Source("Prism Launcher", false, logs, Optional.of(home.resolve("inst")), "inst");
    }

    private ScanReader reader(String name) {
        return new ScanReader(files, store, name);
    }

    private Map<String, FileRecord> read() {
        return reader(NAME).read(source, () -> {
        }, () -> false);
    }

    private Path log(String name, long modified, String... lines) throws IOException {
        Tree.at(logs).log("", name, lines);
        Path file = logs.resolve(name);
        Files.setLastModifiedTime(file, FileTime.fromMillis(modified));
        return file;
    }

    private Map<String, ScanStore.FileEntry> index() {
        ScanStore.SourceEntry entry = store.sources().get(source.key());
        return entry == null ? Map.of() : entry.files();
    }

    private static LocalDate dateOf(long millis) {
        return LocalDate.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault());
    }

    @Test
    void secondReadOfUnchangedFolderOpensNoLog() throws IOException {
        log("2026-03-01-1.log.gz", NOW - 9 * DAY, PLAY);
        log("2026-03-02-1.log", NOW - 8 * DAY, PLAY[0], PLAY[3]);
        assertEquals(Map.of(), read());
        assertEquals(Set.of("2026-03-01-1.log.gz", "2026-03-02-1.log"), new HashSet<>(opened));
        assertEquals(Set.of("2026-03-01-1.log.gz", "2026-03-02-1.log"), index().keySet());
        for (ScanStore.FileEntry entry : index().values()) {
            assertTrue(store.record(entry.fingerprint()).isPresent());
        }
        opened.clear();
        AtomicInteger handled = new AtomicInteger();
        assertEquals(Map.of(), reader(NAME).read(source, handled::incrementAndGet, () -> false));
        assertEquals(List.of(), opened);
        assertEquals(2, handled.get());
    }

    @Test
    void unchangedFilesAreNotRereadAfterANameChange() throws IOException {
        log("2026-03-01-1.log.gz", NOW - 9 * DAY, PLAY);
        log("2026-03-02-1.log.gz", NOW - 8 * DAY, HEADERLESS);
        read();
        FileRecord headerless = store.record(index().get("2026-03-02-1.log.gz").fingerprint()).orElseThrow();
        assertTrue(headerless.edges().leadingUnknown());
        opened.clear();
        reader("NewName").read(source, () -> {
        }, () -> false);
        assertEquals(List.of(), opened);
        assertEquals(headerless, store.record(headerless.fingerprint()).orElseThrow());
    }

    @Test
    void freshLatestIsReturnedButNeverStored() throws IOException {
        long modified = NOW - HOUR;
        log("latest.log", modified, PLAY);
        Map<String, FileRecord> fresh = read();
        assertEquals(Set.of("latest.log"), fresh.keySet());
        FileRecord record = fresh.get("latest.log");
        assertFalse(record.latest());
        assertEquals(dateOf(modified), record.date());
        assertEquals(1, record.sessions().size());
        assertEquals(NAME, record.sessions().get(0).account());
        assertEquals(Optional.empty(), store.record(record.fingerprint()));
        assertFalse(index().containsKey("latest.log"));
        opened.clear();
        assertEquals(fresh, read());
        assertEquals(List.of("latest.log"), opened);
    }

    @Test
    void growingForeignLatestReadTenTimesStoresNothing() throws IOException {
        Path latest = logs.resolve("latest.log");
        Files.writeString(latest, PLAY[0] + "\n", StandardCharsets.UTF_8);
        List<String> fingerprints = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            Files.writeString(latest, String.format("[10:%02d:00] [Render thread/INFO]: [CHAT] <iCJH> line %d%n", i, i),
                    StandardCharsets.UTF_8, StandardOpenOption.APPEND);
            Files.setLastModifiedTime(latest, FileTime.fromMillis(NOW - 60_000));
            Map<String, FileRecord> fresh = read();
            assertEquals(1, fresh.size());
            fingerprints.add(fresh.get("latest.log").fingerprint());
        }
        assertEquals(10, new HashSet<>(fingerprints).size());
        for (String fingerprint : fingerprints) {
            assertEquals(Optional.empty(), store.record(fingerprint));
        }
        assertEquals(Map.of(), index());
        store.save();
        ScanStore reloaded = ScanStore.load(home.resolve("data"), UUID.randomUUID());
        for (String fingerprint : fingerprints) {
            assertEquals(Optional.empty(), reloaded.record(fingerprint));
        }
    }

    private List<FileRecord> view(Map<String, FileRecord> fresh) {
        return new ScanView(store, k -> false, k -> false, Set.of()).records(Map.of(source.key(), fresh));
    }

    private void described() {
        store.putSource(source.key(), ScanReader.describe(source, Map.of()));
    }

    @Test
    void oldLatestIsNeverStored() throws IOException {
        long modified = NOW - 10 * DAY;
        log("latest.log", modified, PLAY);
        Map<String, FileRecord> fresh = read();
        assertEquals(Set.of("latest.log"), fresh.keySet());
        FileRecord record = fresh.get("latest.log");
        assertFalse(record.latest());
        assertEquals(dateOf(modified), record.date());
        assertEquals(Optional.empty(), store.record(record.fingerprint()));
        assertEquals(Map.of(), index());
        opened.clear();
        assertEquals(fresh, read());
        assertEquals(List.of("latest.log"), opened);
        assertEquals(Map.of(), index());
    }

    @Test
    void latestThatGrowsAfterDaysCountsOnce() throws IOException {
        described();
        log("latest.log", NOW - 10 * DAY, PLAY[0], PLAY[1], PLAY[2]);
        List<FileRecord> first = view(read());
        assertEquals(1, first.size());
        log("latest.log", NOW - 9 * DAY, PLAY);
        Map<String, FileRecord> grown = read();
        List<FileRecord> second = view(grown);
        assertEquals(1, second.size());
        assertEquals(grown.get("latest.log").fingerprint(), second.get(0).fingerprint());
        assertFalse(first.get(0).fingerprint().equals(second.get(0).fingerprint()));
        assertEquals(java.time.LocalTime.of(11, 0), first.get(0).sessions().get(0).end().toLocalTime());
        assertEquals(java.time.LocalTime.of(11, 30), second.get(0).sessions().get(0).end().toLocalTime());
        assertEquals(Optional.empty(), store.record(first.get(0).fingerprint()));
        assertEquals(Optional.empty(), store.record(second.get(0).fingerprint()));
    }

    @Test
    void rotatedCopyOfLatestCountsOnce() throws IOException {
        described();
        log("latest.log", NOW - 10 * DAY, PLAY);
        List<FileRecord> first = view(read());
        assertEquals(1, first.size());
        String old = first.get(0).fingerprint();
        Files.move(logs.resolve("latest.log"), logs.resolve("2026-02-28-1.log"));
        log("latest.log", NOW - HOUR, "[09:00:00] [main/INFO]: Setting user: iCJH",
                "[09:00:05] [Render thread/INFO]: Connecting to hypixel.net, 25565",
                "[09:30:00] [Render thread/INFO]: Stopping!");
        Map<String, FileRecord> fresh = read();
        List<FileRecord> second = view(fresh);
        assertEquals(2, second.size());
        assertEquals(old, second.get(0).fingerprint());
        assertEquals("2026-02-28-1.log", second.get(0).fileName());
        assertEquals(fresh.get("latest.log").fingerprint(), second.get(1).fingerprint());
        assertEquals(Set.of("2026-02-28-1.log"), index().keySet());
        assertTrue(store.record(old).isPresent());
    }

    private static boolean inTask(Thread thread) {
        for (StackTraceElement frame : thread.getStackTrace()) {
            if (frame.getClassName().equals(FutureTask.class.getName()) && frame.getMethodName().equals("run")) {
                return true;
            }
        }
        return false;
    }

    private static void awaitParsed(String name, Map<String, Thread> parsers, Map<Thread, String> current) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (System.nanoTime() < deadline) {
            Thread parser = parsers.get(name);
            if (parser != null && (!name.equals(current.get(parser)) || !inTask(parser))) {
                return;
            }
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
        }
    }

    private List<LogRecord> readWithBlocked(Set<String> blocked, AtomicInteger handled) throws Exception {
        List<String> names = new ArrayList<>();
        for (int i = 1; i <= 4; i++) {
            String name = "2026-03-0" + i + "-1.log.gz";
            names.add(name);
            log(name, NOW - (10 - i) * DAY, PLAY[0], String.format(
                    "[10:00:0%d] [Render thread/INFO]: Connecting to s%d.net, 25565", i, i), PLAY[3]);
        }
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        Map<String, Thread> parsers = new ConcurrentHashMap<>();
        Map<Thread, String> current = new ConcurrentHashMap<>();
        files.trace = (operation, path) -> {
            if (!operation.equals("readLog")) {
                return;
            }
            String name = path.getFileName().toString();
            current.put(Thread.currentThread(), name);
            parsers.put(name, Thread.currentThread());
            if (blocked.contains(name)) {
                try {
                    release.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        };
        BooleanSupplier healthyDone = () -> {
            int index = handled.get();
            if (index < names.size() && !blocked.contains(names.get(index))) {
                awaitParsed(names.get(index), parsers, current);
            }
            return false;
        };
        ScanReader reader = new ScanReader(files, store, NAME, ScanFiles.MAX_LOG, ScanFiles.MAX_GZ,
                ScanReader.LIST_TIMEOUT_MS, 300, files::list);
        long start = System.nanoTime();
        try {
            return capture(() -> reader.read(source, handled::incrementAndGet, healthyDone));
        } finally {
            release.countDown();
            assertTrue((System.nanoTime() - start) / 1_000_000 < 5_000);
        }
    }

    @Test
    void readWatchdogSkipsABlockedFileAndKeepsReading() throws Exception {
        AtomicInteger handled = new AtomicInteger();
        List<LogRecord> records = readWithBlocked(Set.of("2026-03-02-1.log.gz"), handled);
        assertEquals(4, handled.get());
        assertEquals(Set.of("2026-03-01-1.log.gz", "2026-03-03-1.log.gz", "2026-03-04-1.log.gz"), index().keySet());
        for (ScanStore.FileEntry entry : index().values()) {
            assertTrue(store.record(entry.fingerprint()).isPresent());
        }
        assertEquals(1, records.size());
        assertEquals(Level.WARNING, records.get(0).getLevel());
        assertTrue(records.get(0).getMessage().contains("2026-03-02-1.log.gz"), records.get(0).getMessage());
    }

    @Test
    void readWatchdogStopsTheSourceAtASecondBlockedFileAndKeepsWhatIsDone() throws Exception {
        AtomicInteger handled = new AtomicInteger();
        List<LogRecord> records = readWithBlocked(Set.of("2026-03-02-1.log.gz", "2026-03-03-1.log.gz"), handled);
        assertEquals(2, handled.get());
        assertEquals(Set.of("2026-03-01-1.log.gz"), index().keySet());
        assertTrue(store.record(index().get("2026-03-01-1.log.gz").fingerprint()).isPresent());
        assertEquals(2, records.size());
        assertTrue(records.get(0).getMessage().contains("2026-03-02-1.log.gz"), records.get(0).getMessage());
        assertTrue(records.get(1).getMessage().contains("2026-03-03-1.log.gz"), records.get(1).getMessage());
        assertTrue(records.get(1).getMessage().startsWith("Stopped"), records.get(1).getMessage());
    }

    @Test
    void throwingListerIsLoggedOnce() throws IOException {
        log("2026-03-01-1.log.gz", NOW - 9 * DAY, PLAY);
        ScanReader reader = new ScanReader(files, store, NAME, ScanFiles.MAX_LOG, ScanFiles.MAX_GZ,
                ScanReader.LIST_TIMEOUT_MS, ScanReader.READ_TIMEOUT_MS, dir -> {
                    throw new IllegalStateException("broken listing");
                });
        List<LogRecord> records = capture(() -> assertEquals(Map.of(), reader.read(source, () -> {
        }, () -> false)));
        assertEquals(1, records.size());
        assertEquals(Level.WARNING, records.get(0).getLevel());
        assertEquals(List.of(), opened);
        assertEquals(Map.of(), store.sources());
    }

    @Test
    void oversizedLogIsSkippedWhole() throws IOException {
        String[] many = new String[40];
        for (int i = 0; i < many.length; i++) {
            many[i] = String.format("[10:%02d:00] [Render thread/INFO]: [CHAT] <Bob> filler text number %d", i, i);
        }
        log("2026-03-01-1.log", NOW - 9 * DAY, many);
        log("latest.log", NOW - 3 * DAY, many);
        log("2026-03-02-1.log.gz", NOW - 8 * DAY, many);
        log("2026-03-03-1.log.gz", NOW - 7 * DAY, PLAY);
        long smallGz = Files.size(logs.resolve("2026-03-03-1.log.gz"));
        assertTrue(Files.size(logs.resolve("2026-03-02-1.log.gz")) > smallGz);
        long maxLog = Files.size(logs.resolve("2026-03-01-1.log")) - 1;
        ScanReader small = new ScanReader(files, store, NAME, maxLog, smallGz, ScanReader.LIST_TIMEOUT_MS,
                ScanReader.READ_TIMEOUT_MS, files::list);
        List<LogRecord> records = capture(() -> small.read(source, () -> {
        }, () -> false));
        assertEquals(List.of("2026-03-03-1.log.gz"), opened);
        assertEquals(Set.of("2026-03-03-1.log.gz"), index().keySet());
        assertEquals(1, records.size());
        assertEquals(Level.WARNING, records.get(0).getLevel());
        for (String name : List.of("2026-03-01-1.log", "latest.log", "2026-03-02-1.log.gz")) {
            assertTrue(records.get(0).getMessage().contains(name), records.get(0).getMessage());
        }
    }

    @Test
    void offlinePlaceholderIsSkipped() throws IOException {
        log("2026-03-01-1.log.gz", NOW - 9 * DAY, PLAY);
        log("2026-03-02-1.log.gz", NOW - 8 * DAY, PLAY[0], PLAY[3]);
        Function<Path, List<ScanFiles.Entry>> lister = dir -> files.list(dir).stream()
                .map(e -> e.name().equals("2026-03-01-1.log.gz")
                        ? new ScanFiles.Entry(e.path(), e.name(), e.directory(), e.size(), e.modified(), true) : e)
                .toList();
        ScanReader reader = new ScanReader(files, store, NAME, ScanFiles.MAX_LOG, ScanFiles.MAX_GZ,
                ScanReader.LIST_TIMEOUT_MS, ScanReader.READ_TIMEOUT_MS, lister);
        capture(() -> reader.read(source, () -> {
        }, () -> false));
        assertEquals(List.of("2026-03-02-1.log.gz"), opened);
        assertEquals(Set.of("2026-03-02-1.log.gz"), index().keySet());
    }

    @Test
    void otherFileNamesAreNeverOpened() throws IOException {
        Tree.at(logs).file("launcher_log.txt", PLAY[0]).file("console.log", PLAY[0]).file("debug.log", PLAY[0])
                .file("latest.log.txt", PLAY[0]).dir("2026-03-04-1.log");
        log("2026-03-01-1.log.gz", NOW - 9 * DAY, PLAY);
        read();
        assertEquals(List.of("2026-03-01-1.log.gz"), opened);
        assertEquals(Set.of("2026-03-01-1.log.gz"), index().keySet());
    }

    @Test
    void unlistableFolderLeavesStoreUntouched() throws IOException {
        log("2026-03-01-1.log.gz", NOW - 9 * DAY, PLAY);
        log("latest.log", NOW - 3 * DAY, PLAY[0], PLAY[3]);
        read();
        Map<String, ScanStore.SourceEntry> before = store.sources();
        Files.move(logs, home.resolve("moved"));
        AtomicInteger handled = new AtomicInteger();
        assertEquals(Map.of(), reader(NAME).read(source, handled::incrementAndGet, () -> false));
        assertEquals(0, handled.get());
        assertEquals(before, store.sources());
        for (ScanStore.FileEntry entry : index().values()) {
            assertTrue(store.record(entry.fingerprint()).isPresent());
        }
        assertEquals(1, index().size());
    }

    @Test
    void listTimeoutSkipsSource() throws IOException {
        log("2026-03-01-1.log.gz", NOW - 9 * DAY, PLAY);
        CountDownLatch release = new CountDownLatch(1);
        files.trace = (operation, path) -> {
            if (operation.equals("list")) {
                try {
                    release.await(60, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            if (operation.equals("readLog")) {
                opened.add(path.getFileName().toString());
            }
        };
        ScanReader reader = new ScanReader(files, store, NAME, ScanFiles.MAX_LOG, ScanFiles.MAX_GZ, 100,
                ScanReader.READ_TIMEOUT_MS, files::list);
        List<LogRecord> records;
        try {
            records = capture(() -> assertEquals(Map.of(), reader.read(source, () -> {
            }, () -> false)));
        } finally {
            release.countDown();
        }
        assertEquals(List.of(), opened);
        assertEquals(Map.of(), store.sources());
        assertEquals(1, records.size());
        assertTrue(records.get(0).getMessage().contains("listing it took over 100 ms"), records.get(0).getMessage());
    }

    @Test
    void cancelStopsBetweenFiles() throws IOException {
        for (int i = 1; i <= 6; i++) {
            log("2026-03-0" + i + "-1.log.gz", NOW - (10 - i) * DAY, PLAY[0], String.format(
                    "[10:00:0%d] [Render thread/INFO]: Connecting to s%d.net, 25565", i, i), PLAY[3]);
        }
        AtomicInteger handled = new AtomicInteger();
        reader(NAME).read(source, handled::incrementAndGet, () -> handled.get() >= 2);
        assertEquals(2, handled.get());
        assertEquals(Set.of("2026-03-01-1.log.gz", "2026-03-02-1.log.gz"), index().keySet());
        opened.clear();
        handled.set(0);
        reader(NAME).read(source, handled::incrementAndGet, () -> false);
        assertEquals(6, handled.get());
        assertEquals(4, opened.size());
        assertEquals(6, index().size());
    }

    @Test
    void parsePoolThreadsAreDaemonAndStopAfterRead() throws Exception {
        for (int i = 1; i <= 9; i++) {
            log("2026-03-0" + i + "-1.log.gz", NOW - 20 * DAY + i, PLAY);
        }
        Set<Thread> threads = Collections.synchronizedSet(new HashSet<>());
        files.trace = (operation, path) -> {
            if (operation.equals("readLog") || operation.equals("list")) {
                threads.add(Thread.currentThread());
            }
        };
        read();
        assertFalse(threads.isEmpty());
        for (Thread thread : threads) {
            assertTrue(thread.isDaemon(), thread.getName());
            assertFalse(thread == Thread.currentThread());
            thread.join(2_000);
            assertFalse(thread.isAlive(), thread.getName());
        }
        assertTrue(threads.stream().anyMatch(t -> t.getPriority() == Thread.MIN_PRIORITY));
    }

    @Test
    void recordsMatchWhatHistoryLoaderBuilds() throws IOException {
        log("2026-03-01-1.log.gz", NOW - 9 * DAY, PLAY);
        log("latest.log", NOW - 3 * DAY, HEADERLESS);
        Map<String, FileRecord> fresh = read();
        Path copy = Files.createDirectories(home.resolve("copy/logs"));
        for (String name : List.of("2026-03-01-1.log.gz", "latest.log")) {
            Files.copy(logs.resolve(name), copy.resolve(name), StandardCopyOption.COPY_ATTRIBUTES);
        }
        LogDirs dirs = new LogDirs(copy, List.of(copy), Optional.of(home.resolve("elsewhere/latest.log")));
        List<FileRecord> loaded = HistoryLoader.load(dirs, InstanceCache.load(home.resolve("copy")), TODAY, NAME);
        assertEquals(2, loaded.size());
        Map<String, FileRecord> byName = new java.util.HashMap<>();
        loaded.forEach(r -> byName.put(r.fileName(), r));
        String rotated = index().get("2026-03-01-1.log.gz").fingerprint();
        assertEquals(byName.get("2026-03-01-1.log.gz"), store.record(rotated).orElseThrow());
        assertEquals(byName.get("latest.log"), fresh.get("latest.log"));
        assertTrue(fresh.get("latest.log").edges().leadingUnknown());
    }

    private static List<LogRecord> capture(Runnable action) {
        List<LogRecord> records = Collections.synchronizedList(new ArrayList<>());
        Handler handler = new Handler() {
            @Override
            public void publish(LogRecord record) {
                records.add(record);
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        Logger logger = Logger.getLogger("wrapped");
        boolean parents = logger.getUseParentHandlers();
        logger.addHandler(handler);
        logger.setUseParentHandlers(false);
        try {
            action.run();
        } finally {
            logger.removeHandler(handler);
            logger.setUseParentHandlers(parents);
        }
        return records;
    }
}
