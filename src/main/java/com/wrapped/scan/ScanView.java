package com.wrapped.scan;

import com.wrapped.logs.LogFileName;
import com.wrapped.stats.FileRecord;
import com.wrapped.stats.FileRecords;
import com.wrapped.store.HistoryLoader;
import com.wrapped.store.ScanStore;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;

public final class ScanView {
    public enum State { NORMAL, DECLINED, IN_TOTAL, THIS_INSTANCE }

    public record Row(String key, String launcher, boolean bestEffort, String label, String path, int logs,
            boolean on, State state) {}

    private static final String LATEST = "latest.log";

    private record Item(String name, LogFileName order, FileRecord record) {
        boolean rotated() {
            return !name.equals(LATEST);
        }
    }

    private final ScanStore store;
    private final Predicate<String> declinedGameDirKey;
    private final Predicate<String> mergedGameDirKey;
    private final Set<String> ownLogDirKeys;

    public ScanView(ScanStore store, Predicate<String> declinedGameDirKey, Predicate<String> mergedGameDirKey,
            Set<String> ownLogDirKeys) {
        this.store = store;
        this.declinedGameDirKey = declinedGameDirKey;
        this.mergedGameDirKey = mergedGameDirKey;
        this.ownLogDirKeys = Set.copyOf(ownLogDirKeys);
    }

    public boolean enabled(String sourceKey) {
        return enabled(sourceKey, store.sources().get(sourceKey));
    }

    private boolean enabled(String key, ScanStore.SourceEntry entry) {
        if (entry == null || ownLogDirKeys.contains(key)) {
            return false;
        }
        Optional<Boolean> toggle = store.toggle(key);
        if (toggle.isPresent()) {
            return toggle.get();
        }
        return !declined(entry);
    }

    public Set<String> enabledGameDirs() {
        Set<String> out = new TreeSet<>();
        store.sources().forEach((key, entry) -> {
            if (!entry.gameDir().isEmpty() && enabled(key, entry)) {
                out.add(entry.gameDir());
            }
        });
        return out;
    }

    private boolean declined(ScanStore.SourceEntry entry) {
        return !entry.gameDir().isEmpty() && declinedGameDirKey.test(entry.gameDir());
    }

    private boolean merged(ScanStore.SourceEntry entry) {
        return !entry.gameDir().isEmpty() && mergedGameDirKey.test(entry.gameDir());
    }

    public List<FileRecord> records(Map<String, Map<String, FileRecord>> freshBySource) {
        Map<String, FileRecord> out = new LinkedHashMap<>();
        store.sources().forEach((key, entry) -> {
            if (!enabled(key, entry)) {
                return;
            }
            List<Item> items = new ArrayList<>();
            entry.files().forEach((name, file) -> {
                Optional<LogFileName> rotated = LogFileName.parse(name);
                if (rotated.isPresent()) {
                    store.record(file.fingerprint()).ifPresent(record -> items.add(new Item(name, rotated.get(), record)));
                }
            });
            freshBySource.getOrDefault(key, Map.of()).forEach((name, record) -> {
                if (name != null && record != null && record.fingerprint() != null) {
                    items.add(new Item(name, order(name, record), record));
                }
            });
            for (FileRecord record : FileRecords.stitchAll(ordered(items))) {
                if (record.sessions().isEmpty() && record.chat().isEmpty()) {
                    continue;
                }
                FileRecord existing = out.get(record.fingerprint());
                if (existing == null || ScanStore.richer(record, existing)) {
                    out.put(record.fingerprint(), record);
                }
            }
        });
        return new ArrayList<>(out.values());
    }

    private static List<FileRecord> ordered(List<Item> items) {
        Map<String, Item> byFingerprint = new LinkedHashMap<>();
        for (Item item : items) {
            Item kept = byFingerprint.get(item.record().fingerprint());
            if (kept == null || (item.rotated() && !kept.rotated())) {
                byFingerprint.put(item.record().fingerprint(), item);
            }
        }
        return byFingerprint.values().stream()
                .sorted(Comparator.comparing(Item::order, HistoryLoader.ORDER).thenComparing(Item::name))
                .map(Item::record)
                .toList();
    }

    private static LogFileName order(String name, FileRecord record) {
        return LogFileName.parse(name).orElseGet(() -> new LogFileName(
                record.date() == null ? LocalDate.MIN : record.date(), Integer.MAX_VALUE, false));
    }

    public List<Row> rows() {
        Map<String, ScanStore.SourceEntry> sources = store.sources();
        Map<String, Integer> launchers = new HashMap<>();
        List<Row> rows = new ArrayList<>();
        sources.forEach((key, entry) -> {
            launchers.putIfAbsent(entry.launcher(), launchers.size());
            State state;
            if (ownLogDirKeys.contains(key)) {
                state = State.THIS_INSTANCE;
            } else if (merged(entry)) {
                state = State.IN_TOTAL;
            } else if (declined(entry) && store.toggle(key).isEmpty()) {
                state = State.DECLINED;
            } else {
                state = State.NORMAL;
            }
            boolean on = state == State.IN_TOTAL || enabled(key, entry);
            rows.add(new Row(key, entry.launcher(), entry.bestEffort(), entry.label(), entry.logDir(),
                    entry.files().size(), on, state));
        });
        rows.sort(Comparator.<Row>comparingInt(row -> launchers.get(row.launcher()))
                .thenComparing(Row::label)
                .thenComparing(Row::key));
        return rows;
    }
}
