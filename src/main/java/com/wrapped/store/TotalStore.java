package com.wrapped.store;

import com.wrapped.stats.FileRecord;
import com.wrapped.world.WorldTally;
import java.io.File;
import java.io.IOException;
import java.lang.System.Logger.Level;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;

public final class TotalStore {
    static final int VERSION = 2;
    private static final System.Logger LOGGER = System.getLogger("wrapped");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    static final class Data {
        int version = VERSION;
        Map<String, FileRecord> records = new TreeMap<>();
        Set<String> mergedInstances = new TreeSet<>();
        Set<String> declinedInstances = new TreeSet<>();
        Map<String, Map<Integer, Map<String, WorldTally>>> worldsByInstance = new TreeMap<>();
    }

    private final Path file;
    private final Data data;
    private final boolean readOnly;
    private final Set<String> ownWorlds = new HashSet<>();
    private long seenModified;

    private TotalStore(Path file, Data data, boolean readOnly) {
        this.file = file;
        this.data = data;
        this.readOnly = readOnly;
    }

    public static TotalStore load(Path dataDir, UUID uuid) {
        Path file = dataDir.resolve("total").resolve(uuid + ".json");
        Data data;
        boolean readOnly = false;
        try {
            data = Json.readStrict(file, Data.class);
            if (data == null) {
                data = backUp(file);
            } else if (data.version != VERSION) {
                LOGGER.log(Level.WARNING, file + " has format " + data.version + "; Total will not be saved");
                data = new Data();
                readOnly = true;
            }
        } catch (NoSuchFileException e) {
            data = new Data();
        } catch (IOException e) {
            LOGGER.log(Level.WARNING, "Could not read " + file + "; Total will not be saved this session", e);
            data = new Data();
            readOnly = true;
        } catch (RuntimeException e) {
            data = backUp(file);
        }
        clean(data);
        TotalStore store = new TotalStore(file, data, readOnly);
        store.seenModified = modified(file);
        return store;
    }

    private static long modified(Path file) {
        try {
            return Files.getLastModifiedTime(file).toMillis();
        } catch (IOException | RuntimeException e) {
            return 0;
        }
    }

    public synchronized boolean reloadIfChanged() {
        long now = modified(file);
        if (now == seenModified) {
            return false;
        }
        seenModified = now;
        Optional<Data> disk = readDisk();
        disk.ifPresent(this::absorb);
        return disk.isPresent();
    }

    private static Data backUp(Path file) {
        Path aside = file.resolveSibling(file.getFileName() + ".corrupt-" + STAMP.format(LocalDateTime.now()));
        try {
            Files.copy(file, aside, StandardCopyOption.REPLACE_EXISTING);
            LOGGER.log(Level.WARNING, "Could not parse " + file + "; kept a copy at " + aside);
        } catch (IOException | RuntimeException e) {
            LOGGER.log(Level.WARNING, "Could not back up " + file, e);
        }
        return new Data();
    }

    private static void clean(Data data) {
        data.records = data.records == null ? new TreeMap<>() : new TreeMap<>(data.records);
        data.records.values().removeIf(r -> r == null);
        data.mergedInstances = data.mergedInstances == null ? new TreeSet<>() : new TreeSet<>(data.mergedInstances);
        data.declinedInstances = data.declinedInstances == null ? new TreeSet<>() : new TreeSet<>(data.declinedInstances);
        Map<String, Map<Integer, Map<String, WorldTally>>> worlds = new TreeMap<>();
        if (data.worldsByInstance != null) {
            data.worldsByInstance.forEach((instance, years) -> {
                if (instance == null || years == null) {
                    return;
                }
                Map<Integer, Map<String, WorldTally>> byYear = new TreeMap<>();
                years.forEach((year, byWorld) -> {
                    if (year != null && byWorld != null) {
                        Map<String, WorldTally> kept = new TreeMap<>(byWorld);
                        kept.values().removeIf(t -> t == null);
                        byYear.put(year, kept);
                    }
                });
                worlds.put(instance, byYear);
            });
        }
        data.worldsByInstance = worlds;
    }

    public static String key(Path gameDir) {
        Path p = gameDir.toAbsolutePath().normalize();
        try {
            p = p.toRealPath();
        } catch (IOException | RuntimeException ignored) {
        }
        String s = p.toString();
        return File.separatorChar == '\\' ? s.toLowerCase(Locale.ROOT) : s;
    }

    public boolean shouldAsk(Path gameDir) {
        String k = key(gameDir);
        synchronized (this) {
            return !data.mergedInstances.contains(k) && !data.declinedInstances.contains(k);
        }
    }

    public boolean isMerged(Path gameDir) {
        return isMergedKey(key(gameDir));
    }

    public boolean isDeclined(Path gameDir) {
        return isDeclinedKey(key(gameDir));
    }

    public boolean hasWorlds(Path gameDir) {
        return hasWorldsKey(key(gameDir));
    }

    public synchronized boolean isMergedKey(String key) {
        return key != null && !key.isEmpty() && data.mergedInstances.contains(key);
    }

    public synchronized boolean isDeclinedKey(String key) {
        return key != null && !key.isEmpty() && data.declinedInstances.contains(key);
    }

    public synchronized boolean hasWorldsKey(String key) {
        return key != null && !key.isEmpty() && data.worldsByInstance.containsKey(key);
    }

    public boolean merge(Path gameDir, Collection<FileRecord> records) {
        String k = key(gameDir);
        synchronized (this) {
            boolean changed = false;
            for (FileRecord r : records) {
                if (!r.latest() && r.fingerprint() != null) {
                    FileRecord old = data.records.put(r.fingerprint(), r);
                    changed |= !r.equals(old);
                }
            }
            changed |= data.mergedInstances.add(k);
            changed |= data.declinedInstances.remove(k);
            return changed;
        }
    }

    public void decline(Path gameDir) {
        String k = key(gameDir);
        synchronized (this) {
            if (!data.mergedInstances.contains(k)) {
                data.declinedInstances.add(k);
            }
        }
    }

    public boolean putWorlds(Path gameDir, Map<Integer, Map<String, WorldTally>> byYear) {
        String k = key(gameDir);
        synchronized (this) {
            ownWorlds.add(k);
            Map<Integer, Map<String, WorldTally>> next = new TreeMap<>();
            byYear.forEach((year, worlds) -> next.put(year, new TreeMap<>(worlds)));
            Map<Integer, Map<String, WorldTally>> old = data.worldsByInstance.put(k, next);
            return !next.equals(old);
        }
    }

    public List<Map<String, WorldTally>> worldsExcept(Path gameDir, int year) {
        String self = key(gameDir);
        synchronized (this) {
            List<Map<String, WorldTally>> out = new ArrayList<>();
            data.worldsByInstance.forEach((instance, years) -> {
                Map<String, WorldTally> worlds = years.get(year);
                if (!instance.equals(self) && worlds != null && !worlds.isEmpty()) {
                    out.add(Map.copyOf(worlds));
                }
            });
            return out;
        }
    }

    public synchronized Collection<FileRecord> records() {
        return new ArrayList<>(data.records.values());
    }

    public synchronized Collection<FileRecord> view(Collection<FileRecord> liveInstanceRecords) {
        Map<String, FileRecord> out = new LinkedHashMap<>(data.records);
        for (FileRecord r : liveInstanceRecords) {
            out.putIfAbsent(r.fingerprint(), r);
        }
        return new ArrayList<>(out.values());
    }

    public synchronized boolean save() {
        if (readOnly) {
            return false;
        }
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Path lockFile = file.resolveSibling(file.getFileName() + ".lock");
            try (FileChannel channel = FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                    FileLock lock = channel.lock()) {
                readDisk().ifPresent(this::absorb);
                Json.write(file, data, true);
                seenModified = modified(file);
            }
            return true;
        } catch (IOException | RuntimeException e) {
            LOGGER.log(Level.WARNING, "Could not save " + file, e);
            return false;
        }
    }

    private Optional<Data> readDisk() {
        try {
            Data disk = Json.readStrict(file, Data.class);
            if (disk == null || disk.version != VERSION) {
                return Optional.empty();
            }
            clean(disk);
            return Optional.of(disk);
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    private void absorb(Data disk) {
        disk.records.forEach(data.records::putIfAbsent);
        data.mergedInstances.addAll(disk.mergedInstances);
        data.declinedInstances.addAll(disk.declinedInstances);
        data.declinedInstances.removeAll(data.mergedInstances);
        disk.worldsByInstance.forEach((instance, years) -> {
            if (!ownWorlds.contains(instance)) {
                data.worldsByInstance.put(instance, years);
            }
        });
    }
}
