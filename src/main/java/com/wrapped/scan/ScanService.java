package com.wrapped.scan;

import com.wrapped.WrappedModel;
import com.wrapped.sessions.Session;
import com.wrapped.stats.FileRecord;
import com.wrapped.store.ScanStore;
import com.wrapped.store.TotalStore;
import com.wrapped.world.WorldTally;
import java.lang.System.Logger.Level;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

public final class ScanService {
    public static final long RELIST_MS = 5 * 60 * 1000;
    static final boolean WORLDS_STAGE = true;
    private static final System.Logger LOGGER = System.getLogger("wrapped");

    public record Progress(int done, int total) {}

    private record Last(long generation, Map<String, Map<String, FileRecord>> fresh, Set<String> names) {
    }

    private final Env env;
    private final ScanFiles files;
    private final ScanStore store;
    private final Discovery discovery;
    private final Discovery probe;
    private final WrappedModel model;
    private final String accountName;
    private final UUID uuid;
    private final Supplier<Set<String>> ownLogDirKeys;
    private final Set<String> crowded = ConcurrentHashMap.newKeySet();
    private final Predicate<String> isBlockItem;
    private final String runningKey;
    private final boolean worldsStage;
    private final long listTimeoutMs;
    private final AtomicBoolean running = new AtomicBoolean();
    private final AtomicBoolean rerun = new AtomicBoolean();
    private volatile boolean ran;
    private volatile long lastStart;
    private volatile Last last = new Last(-1, Map.of(), Set.of());

    public ScanService(Env env, ScanFiles files, ScanStore store, List<Locator> locators, WrappedModel model,
            String accountName, UUID uuid, Predicate<String> isBlockItem) {
        this(env, files, store, locators, model, accountName, uuid, isBlockItem, WORLDS_STAGE,
                ScanReader.LIST_TIMEOUT_MS);
    }

    public static ScanService withListTimeout(Env env, ScanFiles files, ScanStore store, List<Locator> locators,
            WrappedModel model, String accountName, UUID uuid, Predicate<String> isBlockItem, long listTimeoutMs) {
        return new ScanService(env, files, store, locators, model, accountName, uuid, isBlockItem, WORLDS_STAGE,
                listTimeoutMs);
    }

    ScanService(Env env, ScanFiles files, ScanStore store, List<Locator> locators, WrappedModel model,
            String accountName, UUID uuid, Predicate<String> isBlockItem, boolean worldsStage, long listTimeoutMs) {
        this.env = env;
        this.isBlockItem = isBlockItem;
        this.worldsStage = worldsStage;
        this.listTimeoutMs = listTimeoutMs;
        this.runningKey = TotalStore.key(model.gameDir());
        this.files = files;
        this.store = store;
        this.model = model;
        this.accountName = accountName;
        this.uuid = uuid;
        this.discovery = new Discovery(env, files, locators);
        this.probe = new Discovery(env, files, locators.stream().map(this::unprotected).toList());
        this.ownLogDirKeys = model::ownLogDirKeys;
    }

    private Locator unprotected(Locator locator) {
        return new Locator() {
            @Override
            public String name() {
                return locator.name();
            }

            @Override
            public boolean bestEffort() {
                return locator.bestEffort();
            }

            @Override
            public List<Path> defaultRoots(Env current) {
                List<Path> roots = new ArrayList<>();
                for (Path root : locator.defaultRoots(current)) {
                    if (!files.blocked(root)) {
                        roots.add(root);
                    }
                }
                return roots;
            }

            @Override
            public List<Source> find(Env current, ScanFiles unused) {
                return List.of();
            }
        };
    }

    public List<String> launchersPresent() {
        return probe.launchersPresent();
    }

    public boolean sandboxed() {
        return env.sandboxed();
    }

    public ScanStore store() {
        return store;
    }

    private ScanView view() {
        return view(ownLogDirKeys.get());
    }

    private ScanView view(Set<String> own) {
        return new ScanView(store, model::isDeclined, model::isMerged, own);
    }

    private boolean on() {
        return store.usable() && store.choice() == ScanStore.Choice.ON;
    }

    public ScanSnapshot snapshot() {
        if (!on()) {
            return ScanSnapshot.EMPTY;
        }
        Last kept = last;
        if (kept.generation() != store.generation()) {
            kept = new Last(kept.generation(), Map.of(), Set.of());
        }
        ScanView view = view();
        Map<Integer, List<Map<String, WorldTally>>> worlds = worldsStage ? worlds(view) : Map.of();
        return new ScanSnapshot(view.records(kept.fresh()), worlds, kept.names());
    }

    private boolean keepsWorlds(String gameDirKey) {
        return !gameDirKey.equals(runningKey) && !model.hasWorlds(gameDirKey);
    }

    private Map<Integer, List<Map<String, WorldTally>>> worlds(ScanView view) {
        Map<String, Map<Integer, Map<String, WorldTally>>> stored = store.worlds();
        Map<Integer, List<Map<String, WorldTally>>> out = new TreeMap<>();
        for (String key : view.enabledGameDirs()) {
            Map<Integer, Map<String, WorldTally>> years = stored.get(key);
            if (years == null || !keepsWorlds(key)) {
                continue;
            }
            years.forEach((year, byWorld) -> {
                if (!byWorld.isEmpty()) {
                    out.computeIfAbsent(year, y -> new ArrayList<>()).add(byWorld);
                }
            });
        }
        return out;
    }

    static SortedSet<Integer> worldYears(Collection<Integer> shown, Collection<FileRecord> records, LocalDate today) {
        int current = today.getYear();
        SortedSet<Integer> out = new TreeSet<>(shown);
        out.add(current);
        for (FileRecord record : records) {
            if (record.date() != null) {
                out.add(record.date().getYear());
            }
            for (Session session : record.sessions()) {
                if (session.start() != null) {
                    out.add(session.start().getYear());
                }
                if (session.end() != null) {
                    out.add(session.end().getYear());
                }
            }
        }
        out.removeIf(year -> year > current);
        return out;
    }

    private boolean crowded(String key, Path gameDir) {
        if (crowded.contains(key)) {
            return true;
        }
        int count = guarded(gameDir, cancelled -> Optional.of(files.worldFolders(gameDir))).orElse(0);
        if (count <= ScanFiles.MAX_WORLDS) {
            return false;
        }
        if (crowded.add(key)) {
            LOGGER.log(Level.WARNING, "Skipped worlds in " + gameDir + ": its saves folder holds " + count
                    + " worlds, more than " + ScanFiles.MAX_WORLDS);
        }
        return true;
    }

    private void readWorlds(Map<String, Path> gameDirs, Set<Integer> years, BooleanSupplier stale) {
        Path own = model.gameDir();
        Map<String, Integer> folders = new HashMap<>();
        if (!crowded(runningKey, own)) {
            guarded(own, cancelled -> files.worldIdentities(own, uuid, cancelled))
                    .ifPresent(identities -> identities.forEach(identity -> folders.merge(identity, 1, Integer::sum)));
        }
        Path dataDir = store.dataDir();
        Map<String, ScanFiles.Worlds> found = new LinkedHashMap<>();
        for (Map.Entry<String, Path> dir : gameDirs.entrySet()) {
            if (stale.getAsBoolean()) {
                return;
            }
            if (dir.getKey().equals(runningKey) || crowded(dir.getKey(), dir.getValue())) {
                continue;
            }
            if (!keepsWorlds(dir.getKey())) {
                guarded(dir.getValue(), cancelled -> files.worldIdentities(dir.getValue(), uuid, cancelled)).ifPresent(
                        identities -> identities.forEach(identity -> folders.merge(identity, 1, Integer::sum)));
                continue;
            }
            guarded(dir.getValue(), cancelled -> files.worlds(dir.getValue(), dataDir, years, uuid, isBlockItem,
                    cancelled)).ifPresent(worlds -> {
                        found.put(dir.getKey(), worlds);
                        worlds.identities().forEach(identity -> folders.merge(identity, 1, Integer::sum));
                    });
        }
        synchronized (store) {
            if (stale.getAsBoolean()) {
                return;
            }
            found.forEach((key, worlds) -> store.putWorlds(key, single(worlds.byYear(), folders)));
        }
    }

    private static Map<Integer, Map<String, WorldTally>> single(Map<Integer, Map<String, WorldTally>> byYear,
            Map<String, Integer> folders) {
        Map<Integer, Map<String, WorldTally>> out = new TreeMap<>();
        byYear.forEach((year, byWorld) -> {
            Map<String, WorldTally> kept = new TreeMap<>();
            byWorld.forEach((identity, tally) -> {
                if (folders.getOrDefault(identity, 0) <= 1) {
                    kept.put(identity, tally);
                }
            });
            if (!kept.isEmpty()) {
                out.put(year, kept);
            }
        });
        return out;
    }

    private <T> Optional<T> guarded(Path gameDir, Function<BooleanSupplier, Optional<T>> work) {
        AtomicBoolean cancelled = new AtomicBoolean();
        FutureTask<Optional<T>> task = new FutureTask<>(() -> work.apply(cancelled::get));
        Thread thread = new Thread(task, "Wrapped scan worlds");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.start();
        try {
            Optional<T> result = task.get(listTimeoutMs, TimeUnit.MILLISECONDS);
            return result == null ? Optional.empty() : result;
        } catch (TimeoutException e) {
            cancelled.set(true);
            task.cancel(true);
            LOGGER.log(Level.WARNING, "Skipped worlds in " + gameDir + " for now: reading them took over "
                    + listTimeoutMs + " ms");
            return Optional.empty();
        } catch (ExecutionException e) {
            LOGGER.log(Level.WARNING, "Could not read worlds in " + gameDir, e.getCause());
            return Optional.empty();
        } catch (InterruptedException e) {
            cancelled.set(true);
            task.cancel(true);
            Thread.currentThread().interrupt();
            return Optional.empty();
        }
    }

    public List<ScanView.Row> rows() {
        return view().rows();
    }

    private List<Path> added() {
        List<Path> out = new ArrayList<>();
        for (String folder : store.added()) {
            try {
                out.add(Path.of(folder));
            } catch (InvalidPathException e) {
                continue;
            }
        }
        return out;
    }

    public Optional<ScanSnapshot> run(LocalDate today, boolean force, Consumer<Progress> progress) {
        if (!running.compareAndSet(false, true)) {
            if (!force) {
                return Optional.empty();
            }
            rerun.set(true);
            if (!running.compareAndSet(false, true)) {
                return Optional.empty();
            }
            rerun.set(false);
        }
        Optional<ScanSnapshot> result = Optional.empty();
        boolean forced = force;
        while (true) {
            try {
                Optional<ScanSnapshot> once = once(today, forced, progress);
                if (once.isPresent()) {
                    result = once;
                }
            } finally {
                running.set(false);
            }
            if (!rerun.getAndSet(false)) {
                return result;
            }
            if (!running.compareAndSet(false, true)) {
                rerun.set(true);
                return result;
            }
            forced = true;
        }
    }

    private Optional<ScanSnapshot> once(LocalDate today, boolean force, Consumer<Progress> progress) {
        store.reloadIfChanged();
        if (!on()) {
            return Optional.empty();
        }
        long now = System.currentTimeMillis();
        if (!force && ran && now - lastStart < RELIST_MS) {
            return Optional.empty();
        }
        ran = true;
        lastStart = now;
        long generation = store.generation();
        BooleanSupplier stale = () -> store.generation() != generation || !on();
        files.allowProtected(true);
        List<Source> sources = discovery.run(added());
        for (Source source : sources) {
            store.putSource(source.key(), ScanReader.describe(source, Map.of()));
        }
        Set<String> own = ownLogDirKeys.get();
        ScanView view = view(own);
        List<Source> enabled = sources.stream().filter(source -> view.enabled(source.key())).toList();
        int total = enabled.size();
        progress.accept(new Progress(0, total));
        ScanReader reader = new ScanReader(files, store, accountName, ScanFiles.MAX_LOG, ScanFiles.MAX_GZ,
                listTimeoutMs, ScanReader.READ_TIMEOUT_MS, files::list);
        Map<String, Map<String, FileRecord>> read = new LinkedHashMap<>();
        Set<Path> gameDirs = new LinkedHashSet<>();
        Map<String, Path> worldDirs = new LinkedHashMap<>();
        Set<String> skipWorlds = new HashSet<>();
        int done = 0;
        for (Source source : enabled) {
            if (stale.getAsBoolean()) {
                break;
            }
            read.put(source.key(), Map.copyOf(reader.read(source, () -> {
            }, stale)));
            boolean unlisted = reader.listFailed(source.key());
            source.gameDir().ifPresent(dir -> {
                gameDirs.add(dir.toAbsolutePath().normalize());
                String key = TotalStore.key(dir);
                if (unlisted) {
                    skipWorlds.add(key);
                }
                worldDirs.putIfAbsent(key, dir);
            });
            progress.accept(new Progress(++done, total));
        }
        Set<String> found = new TreeSet<>();
        for (Path dir : gameDirs) {
            if (stale.getAsBoolean()) {
                break;
            }
            found.addAll(files.userCacheNames(dir, uuid));
        }
        worldDirs.keySet().removeAll(skipWorlds);
        if (worldsStage && !worldDirs.isEmpty() && !stale.getAsBoolean()) {
            readWorlds(worldDirs, worldYears(model.years(), view(own).records(read), today), stale);
        }
        if (stale.getAsBoolean()) {
            return discarded(generation);
        }
        store.save();
        if (stale.getAsBoolean()) {
            return discarded(generation);
        }
        last = new Last(generation, Map.copyOf(read), Set.copyOf(found));
        return Optional.of(snapshot());
    }

    private Optional<ScanSnapshot> discarded(long generation) {
        last = new Last(generation, Map.of(), Set.of());
        return Optional.of(ScanSnapshot.EMPTY);
    }
}
