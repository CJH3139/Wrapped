package com.wrapped;

import com.wrapped.cards.Card;
import com.wrapped.cards.CardDeck;
import com.wrapped.gui.WrappedData;
import com.wrapped.scan.ScanSnapshot;
import com.wrapped.sessions.HostAliases;
import com.wrapped.sessions.HostNormalizer;
import com.wrapped.sessions.ServerList;
import com.wrapped.sessions.Session;
import com.wrapped.stats.Account;
import com.wrapped.stats.Coverage;
import com.wrapped.stats.FileRecord;
import com.wrapped.stats.YearStatsBuilder;
import com.wrapped.store.AliasStore;
import com.wrapped.store.HistoryLoader;
import com.wrapped.store.InstanceCache;
import com.wrapped.store.LogDirs;
import com.wrapped.store.NameStore;
import com.wrapped.store.TotalStore;
import com.wrapped.world.WorldStats;
import com.wrapped.world.WorldTally;
import com.wrapped.world.WorldYearStats;
import java.lang.System.Logger.Level;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;

public final class WrappedModel {
    private static final System.Logger LOGGER = System.getLogger("wrapped");

    private record Key(int year, boolean total) {
    }

    private final Path gameDir;
    private final String name;
    private final UUID uuid;
    private final Predicate<String> isBlockItem;
    private final InstanceCache cache;
    private final TotalStore total;
    private final List<ServerList.Entry> serverList;
    private final AliasStore aliasStore;
    private final NameStore names;
    private final Function<Path, LogDirs> logDirs;
    private volatile Account account;
    private volatile HostAliases aliases;
    private volatile List<FileRecord> instanceRecords;
    private volatile LocalDate today;
    private final Map<Integer, Optional<Map<String, WorldTally>>> worlds = new ConcurrentHashMap<>();
    private volatile Map<Key, List<Card>> decks = Map.of();
    private volatile SortedSet<Integer> years;
    private volatile SortedSet<Integer> instanceYears;
    private volatile SortedSet<Integer> storedYears;
    private volatile ScanSnapshot scan = ScanSnapshot.EMPTY;

    private WrappedModel(Path gameDir, String name, UUID uuid, Predicate<String> isBlockItem, InstanceCache cache,
            List<FileRecord> instanceRecords, TotalStore total, List<ServerList.Entry> serverList, AliasStore aliasStore,
            NameStore names, Function<Path, LogDirs> logDirs, LocalDate today) {
        this.gameDir = gameDir;
        this.name = name;
        this.uuid = uuid;
        this.isBlockItem = isBlockItem;
        this.cache = cache;
        this.instanceRecords = instanceRecords;
        this.total = total;
        this.serverList = serverList;
        this.aliasStore = aliasStore;
        this.names = names;
        this.logDirs = logDirs;
        this.account = Account.of(name, names.names());
        this.aliases = HostAliases.fromSrv(serverList, aliasStore.targets());
        this.today = today;
    }

    public static WrappedModel load(Path gameDir, Path dataDir, String name, UUID uuid,
            Predicate<String> isBlockItem, LocalDate today) {
        return load(gameDir, dataDir, name, uuid, isBlockItem, today, LogDirs::find);
    }

    static WrappedModel load(Path gameDir, Path dataDir, String name, UUID uuid, Predicate<String> isBlockItem,
            LocalDate today, Function<Path, LogDirs> logDirs) {
        InstanceCache cache = InstanceCache.load(gameDir);
        List<FileRecord> records = List.copyOf(HistoryLoader.load(logDirs.apply(gameDir), cache, today, name));
        NameStore names = NameStore.load(dataDir, uuid);
        List<String> known = new ArrayList<>(NameStore.fromUserCache(gameDir, uuid));
        known.add(name);
        if (names.add(known)) {
            names.save();
        }
        TotalStore total = TotalStore.load(dataDir, uuid);
        if (total.isMerged(gameDir) && total.merge(gameDir, records)) {
            total.save();
        }
        WrappedModel model = new WrappedModel(gameDir, name, uuid, isBlockItem, cache, records, total,
                ServerList.read(gameDir), AliasStore.load(gameDir), names, logDirs, today);
        Collection<FileRecord> view = model.totalView();
        model.computeYears(view, view);
        model.syncWorlds(model.storedYears);
        model.decks = Map.copyOf(model.buildAll(model.years, true, view));
        return model;
    }

    public void refresh(LocalDate now) {
        List<FileRecord> records = List.copyOf(HistoryLoader.load(logDirs.apply(gameDir), cache, now, name));
        Collection<FileRecord> base;
        Collection<FileRecord> view;
        boolean save;
        int previousYear = today.getYear();
        boolean othersChanged = total.reloadIfChanged();
        synchronized (this) {
            today = now;
            instanceRecords = records;
            save = total.isMerged(gameDir) && total.merge(gameDir, records);
            base = total.view(records);
            view = withScan(base);
        }
        if (save) {
            total.save();
        }
        int year = now.getYear();
        worlds.remove(year);
        worlds.remove(previousYear);
        computeYears(base, view);
        SortedSet<Integer> ys = years;
        syncWorlds(storedYears);
        Map<Key, List<Card>> next = new HashMap<>();
        for (int y : ys) {
            boolean stale = y == year || y == previousYear;
            Key own = new Key(y, false);
            if (instanceYears.contains(y)) {
                if (stale || !decks.containsKey(own)) {
                    build(y, records, false).ifPresent(d -> next.put(own, d));
                } else {
                    next.put(own, decks.get(own));
                }
            }
            Key all = new Key(y, true);
            if (stale || othersChanged || !decks.containsKey(all)) {
                build(y, view, true).ifPresent(d -> next.put(all, d));
            } else {
                next.put(all, decks.get(all));
            }
        }
        decks = Map.copyOf(next);
    }

    public static Optional<WrappedModel> tryLoad(Callable<WrappedModel> loader) {
        try {
            return Optional.ofNullable(loader.call());
        } catch (Exception | LinkageError e) {
            LOGGER.log(Level.WARNING, "Could not load Wrapped history", e);
            return Optional.empty();
        }
    }

    public static WrappedData empty() {
        SortedSet<Integer> none = Collections.unmodifiableSortedSet(new TreeSet<>());
        return new WrappedData(none, none, y -> List.of(), y -> List.of());
    }

    private synchronized Collection<FileRecord> storedView() {
        return total.view(instanceRecords);
    }

    private synchronized Collection<FileRecord> totalView() {
        return withScan(storedView());
    }

    private Collection<FileRecord> withScan(Collection<FileRecord> base) {
        List<FileRecord> extra = scan.records();
        if (extra.isEmpty()) {
            return base;
        }
        Map<String, FileRecord> out = new LinkedHashMap<>();
        for (FileRecord r : base) {
            out.putIfAbsent(r.fingerprint(), r);
        }
        for (FileRecord r : extra) {
            out.putIfAbsent(r.fingerprint(), r);
        }
        return new ArrayList<>(out.values());
    }

    private void computeYears(Collection<FileRecord> base, Collection<FileRecord> view) {
        Account a = account;
        SortedSet<Integer> own = YearStatsBuilder.years(a, instanceRecords);
        SortedSet<Integer> stored = new TreeSet<>(own);
        stored.addAll(YearStatsBuilder.years(a, base));
        SortedSet<Integer> out = new TreeSet<>(stored);
        if (view != base) {
            out.addAll(YearStatsBuilder.years(a, view));
        }
        instanceYears = Collections.unmodifiableSortedSet(own);
        storedYears = Collections.unmodifiableSortedSet(stored);
        years = Collections.unmodifiableSortedSet(out);
    }

    private Map<Key, List<Card>> buildAll(SortedSet<Integer> ys, boolean withInstance, Collection<FileRecord> view) {
        Map<Key, List<Card>> out = new HashMap<>();
        List<FileRecord> records = instanceRecords;
        for (int year : ys) {
            if (withInstance && instanceYears.contains(year)) {
                build(year, records, false).ifPresent(d -> out.put(new Key(year, false), d));
            }
            build(year, view, true).ifPresent(d -> out.put(new Key(year, true), d));
        }
        return out;
    }

    public SortedSet<Integer> years() {
        return years;
    }

    public synchronized boolean shouldAskMerge() {
        return total.shouldAsk(gameDir);
    }

    public void answerMerge(boolean yes) {
        Collection<FileRecord> base;
        Collection<FileRecord> view;
        synchronized (this) {
            if (yes) {
                total.merge(gameDir, instanceRecords);
            } else {
                total.decline(gameDir);
            }
            base = total.view(instanceRecords);
            view = withScan(base);
        }
        total.save();
        computeYears(base, view);
        SortedSet<Integer> ys = years;
        syncWorlds(storedYears);
        Map<Key, List<Card>> rebuilt = buildAll(ys, false, view);
        Map<Key, List<Card>> next = new HashMap<>(decks);
        next.putAll(rebuilt);
        for (int year : instanceYears) {
            if (!next.containsKey(new Key(year, false))) {
                build(year, instanceRecords, false).ifPresent(d -> next.put(new Key(year, false), d));
            }
        }
        decks = Map.copyOf(next);
    }

    public List<String> srvLookupsDue(LocalDate now) {
        Set<String> listed = new HashSet<>();
        for (ServerList.Entry e : serverList) {
            listed.add(e.host());
        }
        HostAliases current = aliases;
        boolean unknown = false;
        for (FileRecord r : storedView()) {
            for (Session s : r.sessions()) {
                if (s.target().kind() == Session.Kind.SERVER && s.port() > 0 && !listed.contains(s.target().id())
                        && !HostNormalizer.isLocal(s.target().id()) && current.apply(s).target().equals(s.target())) {
                    unknown = true;
                    break;
                }
            }
            if (unknown) {
                break;
            }
        }
        if (!unknown) {
            return List.of();
        }
        List<String> eligible = new ArrayList<>();
        for (String host : listed) {
            if (HostAliases.srvEligible(host, serverList)) {
                eligible.add(host);
            }
        }
        return aliasStore.due(eligible, now);
    }

    public boolean nameLookupDue(LocalDate now) {
        if (uuid.version() != 4 || !names.due(now)) {
            return false;
        }
        Account a = account;
        for (FileRecord r : totalView()) {
            for (Session s : r.sessions()) {
                if (!s.account().isEmpty() && !a.matches(s.account())) {
                    return true;
                }
            }
        }
        return false;
    }

    public UUID uuid() {
        return uuid;
    }

    public boolean applyNames(Set<String> found, LocalDate now) {
        boolean added = names.add(found);
        names.checked(now);
        names.save();
        if (!added) {
            return false;
        }
        account = Account.of(name, names.names());
        Collection<FileRecord> base;
        Collection<FileRecord> view;
        synchronized (this) {
            base = total.view(instanceRecords);
            view = withScan(base);
        }
        computeYears(base, view);
        SortedSet<Integer> ys = years;
        syncWorlds(storedYears);
        decks = Map.copyOf(buildAll(ys, true, view));
        return true;
    }

    public boolean applyScan(ScanSnapshot snapshot) {
        ScanSnapshot next = snapshot == null ? ScanSnapshot.EMPTY : snapshot;
        boolean added = names.add(next.names());
        if (added) {
            names.save();
            account = Account.of(name, names.names());
        }
        Collection<FileRecord> base;
        Collection<FileRecord> view;
        boolean changed;
        synchronized (this) {
            changed = !next.equals(scan);
            if (!changed && !added) {
                return false;
            }
            scan = next;
            base = total.view(instanceRecords);
            view = withScan(base);
        }
        computeYears(base, view);
        SortedSet<Integer> ys = years;
        List<FileRecord> records = instanceRecords;
        Map<Key, List<Card>> current = decks;
        Map<Key, List<Card>> built = new HashMap<>();
        for (int y : ys) {
            Key own = new Key(y, false);
            if (instanceYears.contains(y)) {
                List<Card> kept = added ? null : current.get(own);
                if (kept != null) {
                    built.put(own, kept);
                } else {
                    build(y, records, false).ifPresent(d -> built.put(own, d));
                }
            }
            build(y, view, true).ifPresent(d -> built.put(new Key(y, true), d));
        }
        decks = Map.copyOf(built);
        return true;
    }

    public Path gameDir() {
        return gameDir;
    }

    public boolean isDeclined(String gameDirKey) {
        return total.isDeclinedKey(gameDirKey);
    }

    public boolean isMerged(String gameDirKey) {
        return total.isMergedKey(gameDirKey);
    }

    public boolean hasWorlds(String gameDirKey) {
        return total.hasWorldsKey(gameDirKey);
    }

    public Set<String> ownLogDirKeys() {
        Set<String> out = new LinkedHashSet<>();
        for (Path d : logDirs.apply(gameDir).dirs()) {
            out.add(TotalStore.key(d));
        }
        return Collections.unmodifiableSet(out);
    }

    public boolean applySrv(Map<String, Set<HostAliases.Endpoint>> found, LocalDate now) {
        found.forEach((host, targets) -> aliasStore.record(host, targets, now));
        aliasStore.save();
        HostAliases next = HostAliases.fromSrv(serverList, aliasStore.targets());
        if (next.equals(aliases)) {
            return false;
        }
        aliases = next;
        decks = Map.copyOf(buildAll(years, true, totalView()));
        return true;
    }

    public Optional<List<Card>> built(int year, boolean useTotal) {
        return Optional.ofNullable(decks.get(new Key(year, useTotal)));
    }

    public List<Card> deck(int year, boolean useTotal) {
        return built(year, useTotal).orElseGet(() -> List.of(new Card.Title(year)));
    }

    private Optional<Map<String, WorldTally>> instanceWorlds(int year) {
        return worlds.computeIfAbsent(year, y -> WorldYearStats.perWorld(y, gameDir.resolve("saves"),
                gameDir.resolve("wrapped").resolve("snapshots"), uuid, isBlockItem));
    }

    private void syncWorlds(Collection<Integer> ys) {
        if (!total.isMerged(gameDir)) {
            return;
        }
        Map<Integer, Map<String, WorldTally>> byYear = new HashMap<>();
        for (int y : ys) {
            Optional<Map<String, WorldTally>> mine;
            try {
                mine = instanceWorlds(y);
            } catch (RuntimeException e) {
                LOGGER.log(Level.WARNING, "Could not read worlds for " + y, e);
                return;
            }
            if (mine.isEmpty()) {
                return;
            }
            if (!mine.get().isEmpty()) {
                byYear.put(y, mine.get());
            }
        }
        if (total.putWorlds(gameDir, byYear)) {
            total.save();
        }
    }

    private Optional<List<Card>> build(int year, Collection<FileRecord> source, boolean useTotal) {
        try {
            Map<String, WorldTally> mine = instanceWorlds(year).orElse(Map.of());
            Map<String, WorldTally> combined = mine;
            if (useTotal) {
                List<Map<String, WorldTally>> sources = new ArrayList<>(total.worldsExcept(gameDir, year));
                sources.add(mine);
                Set<String> reported = new HashSet<>();
                for (Map<String, WorldTally> known : sources) {
                    reported.addAll(known.keySet());
                }
                for (Map<String, WorldTally> scanned : scan.worlds().getOrDefault(year, List.of())) {
                    Map<String, WorldTally> added = new HashMap<>(scanned);
                    added.keySet().removeAll(reported);
                    sources.add(added);
                }
                combined = WorldTally.keepLargest(sources);
            }
            Optional<WorldStats> world = combined.isEmpty() ? Optional.empty()
                    : Optional.of(WorldTally.sum(combined.values()).toStats());
            long seed = (long) year * 31 + uuid.hashCode();
            return Optional.of(List.copyOf(CardDeck.build(YearStatsBuilder.build(year, account, source, today, aliases),
                    world, seed, Coverage.of(year, source))));
        } catch (RuntimeException e) {
            LOGGER.log(Level.WARNING, "Could not build Wrapped deck for " + year, e);
            return Optional.empty();
        }
    }

    public WrappedData data() {
        return new WrappedData(years, instanceYears, y -> deck(y, false), y -> deck(y, true));
    }
}
