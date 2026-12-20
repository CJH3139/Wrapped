package com.wrapped;

import com.wrapped.compat.Compat;
import com.wrapped.gui.ScanUi;
import com.wrapped.gui.WrappedData;
import com.wrapped.scan.Env;
import com.wrapped.scan.Locators;
import com.wrapped.scan.ScanFiles;
import com.wrapped.scan.ScanService;
import com.wrapped.scan.ScanView;
import com.wrapped.sessions.HostAliases;
import com.wrapped.sessions.SrvLookup;
import com.wrapped.store.AppDirs;
import com.wrapped.store.LogDirs;
import com.wrapped.store.NameLookup;
import com.wrapped.store.ScanStore;
import com.wrapped.world.WorldSnapshots;
import java.lang.System.Logger.Level;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;

public final class WrappedState {
    private static final System.Logger LOGGER = System.getLogger("wrapped");
    private static final long STOP_WAIT_MS = 30_000;
    private static final long STOP_POLL_MS = 100;
    private static final int BOUNDARY_CHECK_TICKS = 20;
    private static final int DNS_MAX_FAILURES = 3;
    private static final String USER_AGENT = "Wrapped (Minecraft mod; https://modrinth.com/mod/wrapped)";

    private record World(Path dir, BooleanSupplier stopped) {
    }

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Wrapped");
        t.setDaemon(true);
        return t;
    });

    private static final AtomicBoolean REFRESHING = new AtomicBoolean();
    private static volatile boolean started;
    private static volatile WrappedData data;
    private static volatile WrappedModel model;
    private static volatile boolean mergeAnswered;
    private static volatile Path gameDir;
    private static volatile UUID uuid;
    private static volatile World world;
    private static YearBoundary boundary;
    private static volatile String accountName;
    private static volatile ScanFlow scan;
    private static volatile boolean scanPending = true;
    private static volatile boolean firstScanDone;
    private static final AtomicBoolean NAMES_ASKED = new AtomicBoolean();
    private static final AtomicReference<ScanService.Progress> SCAN_PROGRESS = new AtomicReference<>();

    private WrappedState() {
    }

    public static void startLoading(Minecraft client) {
        if (started) {
            return;
        }
        started = true;
        EXECUTOR.execute(() -> load(client));
    }

    private static void load(Minecraft client) {
        WrappedData result = null;
        try {
            Optional<WrappedModel> loaded = WrappedModel.tryLoad(() -> {
                Path dir = client.gameDirectory.toPath();
                String name = Compat.accountName(client);
                UUID id = Compat.accountId(client);
                gameDir = dir;
                uuid = id;
                accountName = name;
                return WrappedModel.load(dir, AppDirs.dataDir(), name, id, Compat::isBlockItem, LocalDate.now());
            });
            model = loaded.orElse(null);
            result = loaded.map(WrappedModel::data).orElse(null);
        } finally {
            data = result != null ? result : WrappedModel.empty();
        }
        WrappedModel m = model;
        try {
            if (m != null) {
                setUpScan(m);
            }
        } finally {
            scanPending = false;
        }
        if (m != null) {
            resolveAliases(m);
            resolveNames(m);
            startScan(false);
        }
    }

    private static void setUpScan(WrappedModel m) {
        try {
            ScanStore store = ScanStore.load(AppDirs.dataDir(), m.uuid());
            Env env = Env.current(m.gameDir(), LogDirs.activeLog());
            ScanService service = new ScanService(env, new ScanFiles(env), store, Locators.all(), m, accountName,
                    m.uuid(), Compat::isBlockItem);
            ScanFlow flow = new ScanFlow(m, service, env, EXECUTOR, WrappedState::startScan, next -> data = next,
                    () -> resolveNames(m), () -> mergeAnswered = true);
            scan = flow.setUp() ? flow : null;
        } catch (Exception | LinkageError e) {
            scan = null;
            LOGGER.log(Level.WARNING, "Could not set up the instance scan", e);
        }
    }

    private static void startScan(boolean force) {
        ScanFlow flow = scan;
        if (flow == null) {
            return;
        }
        try {
            Thread t = new Thread(() -> scanNow(flow, force), "Wrapped scan");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            t.start();
        } catch (RuntimeException | LinkageError e) {
            flow.failed();
            LOGGER.log(Level.WARNING, "Could not start the instance scan", e);
        }
    }

    private static void scanNow(ScanFlow flow, boolean force) {
        AtomicReference<ScanService.Progress> mine = new AtomicReference<>();
        try {
            flow.scan(force, p -> {
                mine.set(p);
                SCAN_PROGRESS.set(p);
            });
        } finally {
            ScanService.Progress p = mine.get();
            if (p != null) {
                firstScanDone = true;
                SCAN_PROGRESS.compareAndSet(p, null);
            }
        }
    }

    public static Optional<String> scanStatus() {
        ScanService.Progress p = SCAN_PROGRESS.get();
        if (firstScanDone || p == null || p.total() <= 0) {
            return Optional.empty();
        }
        return Optional.of("Reading other instances... " + p.done() + " of " + p.total());
    }

    private static Optional<ScanFlow> flow() {
        ScanFlow flow = scan;
        return flow != null && flow.available() ? Optional.of(flow) : Optional.empty();
    }

    public static Optional<ScanUi.Prompt> scanPrompt() {
        if (scanPending) {
            return Optional.empty();
        }
        return flow().flatMap(ScanFlow::prompt);
    }

    public static ScanUi scanUi() {
        return new ScanUi() {
            @Override
            public Optional<Prompt> prompt() {
                return scanPrompt();
            }

            @Override
            public void answer(Answer answer) {
                flow().ifPresent(flow -> flow.answer(answer));
            }

            @Override
            public void dismiss() {
                flow().ifPresent(ScanFlow::dismiss);
            }

            @Override
            public Optional<String> status() {
                return scanStatus();
            }

            @Override
            public boolean pending() {
                return scanPending;
            }

            @Override
            public boolean available() {
                return flow().isPresent();
            }

            @Override
            public boolean sandboxed() {
                return flow().map(ScanFlow::sandboxed).orElse(false);
            }

            @Override
            public boolean on() {
                return flow().map(ScanFlow::on).orElse(false);
            }

            @Override
            public void setOn(boolean on) {
                flow().ifPresent(flow -> flow.setOn(on));
            }

            @Override
            public List<ScanView.Row> rows() {
                return flow().map(ScanFlow::rows).orElse(List.of());
            }

            @Override
            public void setSource(String key, boolean on) {
                flow().ifPresent(flow -> flow.setSource(key, on));
            }

            @Override
            public void addFolder(Path folder, Consumer<Added> result) {
                flow().ifPresent(flow -> flow.addFolder(folder, result));
            }

            @Override
            public void scanAgain() {
                startScan(true);
            }

            @Override
            public void forget() {
                flow().ifPresent(ScanFlow::forget);
            }

            @Override
            public int failures() {
                ScanFlow flow = scan;
                return flow == null ? 0 : flow.failures();
            }
        };
    }

    private static void resolveNames(WrappedModel m) {
        try {
            if (!m.nameLookupDue(LocalDate.now())) {
                return;
            }
        } catch (RuntimeException e) {
            LOGGER.log(Level.WARNING, "Could not check earlier names", e);
            return;
        }
        if (!NAMES_ASKED.compareAndSet(false, true)) {
            return;
        }
        Thread t = new Thread(() -> {
            Optional<Set<String>> found = NameLookup.history(m.uuid(), USER_AGENT);
            if (found.isEmpty()) {
                return;
            }
            EXECUTOR.execute(() -> {
                try {
                    if (m.applyNames(found.get(), LocalDate.now())) {
                        data = m.data();
                    }
                } catch (RuntimeException e) {
                    LOGGER.log(Level.WARNING, "Could not apply earlier names", e);
                }
            });
        }, "Wrapped names");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    private static void resolveAliases(WrappedModel m) {
        List<String> due;
        try {
            due = m.srvLookupsDue(LocalDate.now());
        } catch (RuntimeException e) {
            LOGGER.log(Level.WARNING, "Could not check server aliases", e);
            return;
        }
        if (due.isEmpty()) {
            return;
        }
        Thread t = new Thread(() -> {
            Map<String, Set<HostAliases.Endpoint>> found = new HashMap<>();
            int failures = 0;
            for (String host : due) {
                Optional<Set<HostAliases.Endpoint>> result = SrvLookup.lookup(host);
                if (result.isPresent()) {
                    found.put(host, result.get());
                } else if (++failures >= DNS_MAX_FAILURES) {
                    break;
                }
            }
            if (found.isEmpty()) {
                return;
            }
            EXECUTOR.execute(() -> {
                try {
                    if (m.applySrv(found, LocalDate.now())) {
                        data = m.data();
                    }
                } catch (RuntimeException e) {
                    LOGGER.log(Level.WARNING, "Could not apply server aliases", e);
                }
            });
        }, "Wrapped DNS");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    public static void refresh() {
        WrappedModel m = model;
        if (m == null || !REFRESHING.compareAndSet(false, true)) {
            return;
        }
        try {
            EXECUTOR.execute(() -> {
                try {
                    m.refresh(LocalDate.now());
                    data = m.data();
                } catch (RuntimeException | OutOfMemoryError e) {
                    LOGGER.log(Level.WARNING, "Could not refresh Wrapped history", e);
                } finally {
                    REFRESHING.set(false);
                }
                refreshScan();
            });
        } catch (RuntimeException e) {
            REFRESHING.set(false);
            LOGGER.log(Level.WARNING, "Could not refresh Wrapped history", e);
        }
    }

    private static void refreshScan() {
        flow().ifPresent(ScanFlow::refresh);
    }

    public static Optional<WrappedData> data() {
        return Optional.ofNullable(data);
    }

    private static boolean scanCoversMerge() {
        try {
            return flow().map(ScanFlow::coversMerge).orElse(false);
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }

    public static boolean shouldAskMerge() {
        WrappedModel m = model;
        if (m == null || mergeAnswered || scanPending || scanCoversMerge()) {
            return false;
        }
        try {
            return m.shouldAskMerge();
        } catch (RuntimeException e) {
            LOGGER.log(Level.WARNING, "Could not check Total merge state", e);
            return false;
        }
    }

    public static void answerMerge(boolean yes) {
        WrappedModel m = model;
        if (m == null || mergeAnswered) {
            return;
        }
        mergeAnswered = true;
        EXECUTOR.execute(() -> {
            try {
                m.answerMerge(yes);
                data = m.data();
            } catch (RuntimeException e) {
                LOGGER.log(Level.WARNING, "Could not update Total", e);
            }
        });
    }

    public static void onJoin(Minecraft client) {
        Optional<Path> dir = client.isLocalServer() ? Compat.singleplayerWorld(client) : Optional.empty();
        if (dir.isEmpty()) {
            world = null;
            return;
        }
        World w = new World(dir.get(), Compat.singleplayerStopped(client));
        world = w;
        synchronized (WrappedState.class) {
            boundary = new YearBoundary(LocalDate.now().getYear());
        }
        snapshot(w.dir(), () -> true);
    }

    public static void onDisconnect() {
        World w = world;
        world = null;
        if (w != null) {
            snapshot(w.dir(), w.stopped());
        }
    }

    public static void onTick(long tick) {
        World w = world;
        if (w == null || tick % BOUNDARY_CHECK_TICKS != 0) {
            return;
        }
        OptionalInt old;
        synchronized (WrappedState.class) {
            old = boundary == null ? OptionalInt.empty() : boundary.crossed(LocalDate.now().getYear());
        }
        if (old.isPresent()) {
            snapshot(w.dir(), () -> true, Optional.of(YearBoundary.stamp(old.getAsInt())));
        }
    }

    private static void snapshot(Path worldDir, BooleanSupplier ready) {
        snapshot(worldDir, ready, Optional.empty());
    }

    private static void snapshot(Path worldDir, BooleanSupplier ready, Optional<LocalDateTime> stamp) {
        EXECUTOR.execute(() -> {
            Path dir = gameDir;
            UUID id = uuid;
            if (dir == null || id == null) {
                return;
            }
            try {
                long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(STOP_WAIT_MS);
                while (!ready.getAsBoolean() && System.nanoTime() < deadline) {
                    Thread.sleep(STOP_POLL_MS);
                }
                new WorldSnapshots(dir.resolve("wrapped").resolve("snapshots"))
                        .snapshot(worldDir, id, stamp.orElseGet(LocalDateTime::now));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (RuntimeException e) {
                LOGGER.log(Level.WARNING, "Could not snapshot " + worldDir, e);
            }
        });
    }
}
