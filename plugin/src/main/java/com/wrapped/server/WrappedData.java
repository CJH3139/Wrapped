package com.wrapped.server;

import com.wrapped.server.config.WrappedConfig;
import com.wrapped.server.data.DataYears;
import com.wrapped.server.data.History;
import com.wrapped.server.data.HistoryStore;
import com.wrapped.server.data.LogIngest;
import com.wrapped.server.data.ServerYear;
import com.wrapped.server.data.ServerYearBuilder;
import com.wrapped.server.data.Session;
import com.wrapped.server.data.Snapshot;
import com.wrapped.server.data.SnapshotStore;
import com.wrapped.server.data.StatFile;
import com.wrapped.server.data.StatValues;
import com.wrapped.server.data.StatWindow;
import com.wrapped.server.data.UserCache;
import com.wrapped.server.data.YearCache;
import com.wrapped.server.pack.Pack;
import com.wrapped.server.pack.PackExport;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;

final class WrappedData {
    private final Logger log;
    private final Path root;
    private final Path dataFolder;
    private final Path statsDir;
    private final Supplier<WrappedConfig> config;
    private final Consumer<Runnable> onMain;
    private final Runnable savePlayers;
    private final ExecutorService async;
    private final SnapshotStore snapshots;
    private final YearCache years;
    private final AtomicBoolean snapshotBusy = new AtomicBoolean();
    private volatile boolean closing;
    private volatile SortedSet<Integer> knownYears = new TreeSet<>();
    private HistoryStore history;
    private boolean historyWarned;

    WrappedData(Logger log, Path root, Path dataFolder, Path statsDir, Supplier<WrappedConfig> config,
            Consumer<Runnable> onMain, Runnable savePlayers) {
        this.log = log;
        this.root = root;
        this.dataFolder = dataFolder;
        this.statsDir = statsDir;
        this.config = config;
        this.onMain = onMain;
        this.savePlayers = savePlayers;
        this.async = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "Wrapped data");
            t.setDaemon(true);
            return t;
        });
        this.snapshots = new SnapshotStore(dataFolder.resolve("snapshots"));
        this.years = new YearCache(this::buildOnData, this::build);
    }

    YearCache years() {
        return years;
    }

    SortedSet<Integer> knownYears() {
        return knownYears;
    }

    void start() {
        submit(this::openHistory);
        checkSnapshot();
        submit(this::ingestLogs);
    }

    void recordSession(Session s) {
        submit(() -> withHistory(h -> h.recordSession(s)));
    }

    void recordChat(UUID id, String name, LocalDate day) {
        submit(() -> withHistory(h -> h.recordChat(id, name, day)));
    }

    void flushAsync() {
        submit(this::flush);
    }

    void refresh() {
        years.refresh();
        submit(this::recomputeYears);
    }

    void checkSnapshot() {
        if (closing || !snapshotBusy.compareAndSet(false, true)) {
            return;
        }
        if (!submit(this::snapshotIfNeeded)) {
            snapshotBusy.set(false);
        }
    }

    void close(List<Session> openSessions) {
        closing = true;
        for (Session s : openSessions) {
            recordSession(s);
        }
        submit(this::flush);
        async.shutdown();
        try {
            if (!async.awaitTermination(30, TimeUnit.SECONDS)) {
                log.warning("Wrapped data thread did not finish in time; recent live records may be lost");
                async.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private boolean submit(Runnable task) {
        try {
            async.execute(() -> {
                try {
                    task.run();
                } catch (RuntimeException | LinkageError e) {
                    log.log(Level.WARNING, "Wrapped background task failed", e);
                }
            });
            return true;
        } catch (RejectedExecutionException e) {
            return false;
        }
    }

    private void openHistory() {
        try {
            history = new HistoryStore(dataFolder.resolve("history"), Clock.systemDefaultZone());
        } catch (RuntimeException e) {
            log.log(Level.SEVERE, "Could not open Wrapped history in " + dataFolder.resolve("history")
                    + "; live records are not kept until this is fixed", e);
        }
        recomputeYears();
    }

    private void withHistory(Consumer<HistoryStore> action) {
        if (history != null) {
            action.accept(history);
        } else if (!historyWarned) {
            historyWarned = true;
            log.warning("Wrapped history is unavailable; a live record was dropped");
        }
    }

    private void flush() {
        if (history != null) {
            history.flush();
        }
    }

    private void recomputeYears() {
        History h = history == null ? null : history.load();
        knownYears = DataYears.of(h, safeSnapshots());
    }

    private List<Snapshot> safeSnapshots() {
        try {
            return snapshots.all();
        } catch (RuntimeException e) {
            log.log(Level.WARNING, "Could not read Wrapped snapshots", e);
            return List.of();
        }
    }

    private void ingestLogs() {
        if (history == null) {
            return;
        }
        Path logs = root.resolve("logs");
        if (!Files.isDirectory(logs)) {
            return;
        }
        List<String> names;
        try (Stream<Path> files = Files.list(logs)) {
            names = LogIngest.order(files.map(p -> p.getFileName().toString()).toList());
        } catch (IOException e) {
            log.log(Level.WARNING, "Could not list server logs in " + logs, e);
            return;
        }
        Set<String> known = new HashSet<>(readUserCache().values());
        int read = 0;
        for (String name : names) {
            if (closing) {
                return;
            }
            Path file = logs.resolve(name);
            try {
                long size = Files.size(file);
                if (history.hasFile(name, size)) {
                    continue;
                }
                LocalDate modified = Files.getLastModifiedTime(file).toInstant().atZone(ZoneId.systemDefault())
                        .toLocalDate();
                LocalDate date = LogIngest.dateOf(name, modified);
                LogIngest.Result r = LogIngest.ingest(date,
                        LogIngest.readLines(file, LogIngest.Limits.DEFAULT, () -> closing), known);
                history.putFile(name, size, date, r.sessions(), r.chat(), r.chatRecognised(), r.openAtEnd(),
                        r.danglingCloses());
                read++;
            } catch (LogIngest.CancelledException e) {
                return;
            } catch (LogIngest.TooLargeException e) {
                log.warning("Skipped server log " + name + " as too large (" + e.getMessage()
                        + "); it will not be read again");
                recordSkipped(file, name);
            } catch (IOException | RuntimeException e) {
                log.log(Level.WARNING, "Skipped server log " + name + ": " + e.getMessage());
            }
        }
        if (read > 0) {
            log.info("Read " + read + " server log file(s) into the Wrapped history");
            flush();
        }
        years.refresh();
        recomputeYears();
    }

    private void recordSkipped(Path file, String name) {
        try {
            LocalDate modified = Files.getLastModifiedTime(file).toInstant().atZone(ZoneId.systemDefault())
                    .toLocalDate();
            history.putFile(name, Files.size(file), LogIngest.dateOf(name, modified), List.of(), Map.of(), false);
        } catch (IOException | RuntimeException e) {
            log.log(Level.WARNING, "Could not mark server log " + name + " as skipped", e);
        }
    }

    private void buildOnData(Runnable task) {
        async.execute(task);
    }

    void exportPack(Path target, Consumer<String> done, Consumer<String> failed) {
        boolean queued = submit(() -> {
            try {
                Pack pack = PackExport.write(target, serverIcon());
                done.accept(pack.sha1Hex());
            } catch (IOException | RuntimeException e) {
                log.log(Level.WARNING, "Could not export the Wrapped resource pack", e);
                failed.accept(String.valueOf(e.getMessage()));
            }
        });
        if (!queued) {
            failed.accept("the plugin is disabling");
        }
    }

    Optional<byte[]> serverIcon() {
        Path icon = root.resolve("server-icon.png");
        if (!Files.isRegularFile(icon)) {
            return Optional.empty();
        }
        try {
            return Optional.of(Files.readAllBytes(icon));
        } catch (IOException e) {
            log.log(Level.WARNING, "Could not read server-icon.png; the pack has no icon", e);
            return Optional.empty();
        }
    }

    private void snapshotIfNeeded() {
        boolean handedOff = false;
        try {
            LocalDate today = LocalDate.now();
            if (closing || !(snapshots.all().isEmpty() || snapshots.needsYearStart(today))) {
                return;
            }
            onMain.accept(() -> {
                try {
                    savePlayers.run();
                } catch (RuntimeException | LinkageError e) {
                    log.log(Level.WARNING, "Could not save players before the Wrapped snapshot", e);
                }
                if (!submit(() -> takeSnapshot(today))) {
                    snapshotBusy.set(false);
                }
            });
            handedOff = true;
        } finally {
            if (!handedOff) {
                snapshotBusy.set(false);
            }
        }
    }

    private void takeSnapshot(LocalDate today) {
        try {
            if (closing) {
                return;
            }
            snapshots.save(new Snapshot(today, readStats()));
            log.info("Saved the Wrapped stats snapshot for " + today);
            years.refresh();
            recomputeYears();
        } finally {
            snapshotBusy.set(false);
        }
    }

    private ServerYear build(int year) {
        if (closing) {
            throw new CancellationException("plugin is disabling");
        }
        if (history == null) {
            throw new IllegalStateException("Wrapped history is unavailable");
        }
        WrappedConfig cfg = config.get();
        LocalDate today = LocalDate.now();
        History h = history.load();
        Map<UUID, String> names = readUserCache();
        StatWindow window = StatWindow.resolve(year, safeSnapshots(), readStats(), today);
        return ServerYearBuilder.build(year, h, window, names, cfg.excludedNames(), cfg.excludedUuids(), today);
    }

    private Map<UUID, String> readUserCache() {
        Path file = root.resolve("usercache.json");
        if (!Files.isRegularFile(file)) {
            return Map.of();
        }
        try {
            return UserCache.read(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException e) {
            log.log(Level.WARNING, "Could not read usercache.json; player names may be missing", e);
            return Map.of();
        }
    }

    private Map<UUID, StatValues> readStats() {
        Map<UUID, StatValues> out = new HashMap<>();
        if (statsDir == null || !Files.isDirectory(statsDir)) {
            return out;
        }
        List<Path> files = new ArrayList<>();
        try (Stream<Path> list = Files.list(statsDir)) {
            list.filter(p -> p.getFileName().toString().endsWith(".json")).forEach(files::add);
        } catch (IOException e) {
            log.log(Level.WARNING, "Could not list player stats in " + statsDir, e);
            return out;
        }
        for (Path p : files) {
            String name = p.getFileName().toString();
            try {
                UUID id = UUID.fromString(name.substring(0, name.length() - ".json".length()));
                out.put(id, StatFile.read(Files.readString(p, StandardCharsets.UTF_8)));
            } catch (IOException | RuntimeException e) {
                log.log(Level.FINE, "Skipped stats file " + name, e);
            }
        }
        return out;
    }
}
