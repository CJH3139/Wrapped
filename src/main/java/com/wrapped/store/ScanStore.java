package com.wrapped.store;

import com.wrapped.sessions.Session;
import com.wrapped.stats.FileRecord;
import com.wrapped.world.WorldTally;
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
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;

public final class ScanStore {
    static final int VERSION = 1;
    private static final System.Logger LOGGER = System.getLogger("wrapped");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final String LATEST = "latest.log";

    public enum Choice { UNASKED, ON, OFF }

    public record FileEntry(long size, long modified, String fingerprint) {
        public FileEntry {
            fingerprint = fingerprint == null ? "" : fingerprint;
        }
    }

    public record SourceEntry(String launcher, boolean bestEffort, String logDir, String gameDir, String label,
            Map<String, FileEntry> files) {
        public SourceEntry {
            launcher = launcher == null ? "" : launcher;
            logDir = logDir == null ? "" : logDir;
            gameDir = gameDir == null ? "" : gameDir;
            label = label == null ? "" : label;
            Map<String, FileEntry> kept = new TreeMap<>();
            if (files != null) {
                files.forEach((name, entry) -> {
                    if (name != null && entry != null) {
                        kept.put(name, entry);
                    }
                });
            }
            files = Collections.unmodifiableMap(kept);
        }

        SourceEntry withFiles(Map<String, FileEntry> newFiles) {
            return new SourceEntry(launcher, bestEffort, logDir, gameDir, label, newFiles);
        }
    }

    static final class Data {
        int version = VERSION;
        long forgetEpoch;
        Choice choice = Choice.UNASKED;
        Map<String, Boolean> toggles = new TreeMap<>();
        List<String> added = new ArrayList<>();
        Map<String, SourceEntry> sources = new TreeMap<>();
        Map<String, FileRecord> records = new TreeMap<>();
        Map<String, Map<Integer, Map<String, WorldTally>>> worlds = new TreeMap<>();
    }

    private enum Status { OK, MISSING, NEWER, UNREADABLE, CORRUPT }

    private record Disk(Status status, Data data) {
    }

    private final Path file;
    private final Data data;
    private boolean readOnly;
    private long seenModified;
    private long generation;
    private boolean choiceChanged;
    private boolean addedChanged;
    private final Set<String> ownToggles = new HashSet<>();
    private final Set<String> ownSources = new HashSet<>();
    private final Map<String, Set<String>> ownFiles = new HashMap<>();
    private final Set<String> ownRecords = new HashSet<>();
    private final Set<String> removedRecords = new HashSet<>();
    private final Set<String> ownWorlds = new HashSet<>();

    private ScanStore(Path file, Data data, boolean readOnly) {
        this.file = file;
        this.data = data;
        this.readOnly = readOnly;
    }

    public static ScanStore load(Path dataDir, UUID uuid) {
        Path file = dataDir.resolve("scan").resolve(uuid + ".json");
        Data data;
        boolean readOnly = false;
        try {
            data = Json.readStrict(file, Data.class);
            if (data == null) {
                data = backUp(file);
            } else if (data.version != VERSION) {
                LOGGER.log(Level.WARNING, file + " has format " + data.version + "; scan history will not be saved");
                data = new Data();
                readOnly = true;
            }
        } catch (NoSuchFileException e) {
            data = new Data();
        } catch (IOException e) {
            LOGGER.log(Level.WARNING, "Could not read " + file + "; scan history will not be saved this session", e);
            data = new Data();
            readOnly = true;
        } catch (RuntimeException e) {
            data = backUp(file);
        }
        clean(data);
        ScanStore store = new ScanStore(file, data, readOnly);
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

    private static boolean storable(String key, FileRecord record) {
        return key != null && record != null && !record.latest() && record.fingerprint() != null
                && !record.fingerprint().isBlank() && record.fingerprint().equals(key);
    }

    private static void clean(Data data) {
        if (data.choice == null) {
            data.choice = Choice.UNASKED;
        }
        Map<String, Boolean> toggles = new TreeMap<>();
        if (data.toggles != null) {
            data.toggles.forEach((key, on) -> {
                if (key != null && on != null) {
                    toggles.put(key, on);
                }
            });
        }
        data.toggles = toggles;
        Set<String> added = new LinkedHashSet<>();
        if (data.added != null) {
            for (String folder : data.added) {
                if (folder != null) {
                    added.add(folder);
                }
            }
        }
        data.added = new ArrayList<>(added);
        Map<String, SourceEntry> sources = new TreeMap<>();
        if (data.sources != null) {
            data.sources.forEach((key, entry) -> {
                if (key != null && entry != null) {
                    sources.put(key, entry);
                }
            });
        }
        data.sources = sources;
        Map<String, FileRecord> records = new TreeMap<>();
        if (data.records != null) {
            data.records.forEach((fingerprint, record) -> {
                if (storable(fingerprint, record)) {
                    records.put(fingerprint, record);
                }
            });
        }
        data.records = records;
        Map<String, Map<Integer, Map<String, WorldTally>>> worlds = new TreeMap<>();
        if (data.worlds != null) {
            data.worlds.forEach((gameDir, years) -> {
                if (gameDir != null && years != null) {
                    worlds.put(gameDir, copyYears(years));
                }
            });
        }
        data.worlds = worlds;
    }

    private static Map<Integer, Map<String, WorldTally>> copyYears(Map<Integer, Map<String, WorldTally>> years) {
        Map<Integer, Map<String, WorldTally>> byYear = new TreeMap<>();
        years.forEach((year, byWorld) -> {
            if (year != null && byWorld != null) {
                Map<String, WorldTally> kept = new TreeMap<>();
                byWorld.forEach((world, tally) -> {
                    if (world != null && tally != null) {
                        kept.put(world, tally);
                    }
                });
                byYear.put(year, kept);
            }
        });
        return byYear;
    }

    public Path dataDir() {
        return file.getParent().getParent();
    }

    public synchronized Choice choice() {
        return data.choice;
    }

    public synchronized void choose(Choice choice) {
        Objects.requireNonNull(choice);
        data.choice = choice;
        choiceChanged = true;
        if (choice == Choice.OFF) {
            generation++;
        }
    }

    public synchronized Optional<Boolean> toggle(String sourceKey) {
        return Optional.ofNullable(data.toggles.get(sourceKey));
    }

    public synchronized void setToggle(String sourceKey, boolean on) {
        Objects.requireNonNull(sourceKey);
        data.toggles.put(sourceKey, on);
        ownToggles.add(sourceKey);
    }

    public synchronized List<String> added() {
        return List.copyOf(data.added);
    }

    public synchronized boolean addFolder(String folder) {
        if (folder == null || data.added.contains(folder)) {
            return false;
        }
        data.added.add(folder);
        addedChanged = true;
        return true;
    }

    public synchronized Map<String, SourceEntry> sources() {
        return new TreeMap<>(data.sources);
    }

    public synchronized void putSource(String sourceKey, SourceEntry entry) {
        Objects.requireNonNull(sourceKey);
        Objects.requireNonNull(entry);
        SourceEntry old = data.sources.get(sourceKey);
        Map<String, FileEntry> files = new TreeMap<>();
        if (old != null) {
            files.putAll(old.files());
        }
        files.putAll(entry.files());
        data.sources.put(sourceKey, entry.withFiles(files));
        ownSources.add(sourceKey);
        ownFiles.computeIfAbsent(sourceKey, k -> new HashSet<>()).addAll(entry.files().keySet());
    }

    public synchronized Optional<FileRecord> record(String fingerprint) {
        return Optional.ofNullable(data.records.get(fingerprint));
    }

    public synchronized boolean putRecord(FileRecord record) {
        if (record == null || !storable(record.fingerprint(), record)) {
            return false;
        }
        FileRecord existing = data.records.get(record.fingerprint());
        if (existing != null && !richer(record, existing)) {
            return false;
        }
        data.records.put(record.fingerprint(), record);
        ownRecords.add(record.fingerprint());
        removedRecords.remove(record.fingerprint());
        return true;
    }

    public synchronized void removeRecord(String fingerprint) {
        if (fingerprint == null || referenced(fingerprint)) {
            return;
        }
        if (data.records.remove(fingerprint) != null) {
            ownRecords.remove(fingerprint);
            removedRecords.add(fingerprint);
        }
    }

    private boolean referenced(String fingerprint) {
        for (SourceEntry source : data.sources.values()) {
            for (FileEntry entry : source.files().values()) {
                if (fingerprint.equals(entry.fingerprint())) {
                    return true;
                }
            }
        }
        return false;
    }

    public synchronized Map<String, Map<Integer, Map<String, WorldTally>>> worlds() {
        Map<String, Map<Integer, Map<String, WorldTally>>> out = new TreeMap<>();
        data.worlds.forEach((gameDir, years) -> out.put(gameDir, copyYears(years)));
        return out;
    }

    public synchronized boolean putWorlds(String gameDirKey, Map<Integer, Map<String, WorldTally>> byYear) {
        Objects.requireNonNull(gameDirKey);
        ownWorlds.add(gameDirKey);
        Map<Integer, Map<String, WorldTally>> next = copyYears(byYear == null ? Map.of() : byYear);
        Map<Integer, Map<String, WorldTally>> old = data.worlds.put(gameDirKey, next);
        return !next.equals(old);
    }

    public synchronized long generation() {
        return generation;
    }

    public synchronized void forget() {
        data.forgetEpoch++;
        data.records.clear();
        data.worlds.clear();
        data.sources.replaceAll((key, entry) -> entry.withFiles(Map.of()));
        ownFiles.clear();
        ownRecords.clear();
        removedRecords.clear();
        ownWorlds.clear();
        generation++;
    }

    public synchronized boolean reloadIfChanged() {
        long now = modified(file);
        if (now == seenModified) {
            return false;
        }
        Disk disk = readDisk();
        if (disk.status() == Status.NEWER) {
            readOnly = true;
        }
        if (disk.status() != Status.OK) {
            return false;
        }
        seenModified = now;
        absorb(disk.data());
        return true;
    }

    public synchronized boolean usable() {
        return !readOnly;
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
                Disk disk = readDisk();
                switch (disk.status()) {
                    case NEWER -> {
                        readOnly = true;
                        LOGGER.log(Level.WARNING, file + " was written in a newer format; scan history will not be saved");
                        return false;
                    }
                    case UNREADABLE -> {
                        return false;
                    }
                    case CORRUPT -> backUp(file);
                    case OK -> absorb(disk.data());
                    case MISSING -> {
                    }
                }
                Json.write(file, data, true);
                seenModified = modified(file);
            }
            choiceChanged = false;
            addedChanged = false;
            ownToggles.clear();
            ownSources.clear();
            ownFiles.clear();
            ownRecords.clear();
            removedRecords.clear();
            ownWorlds.clear();
            return true;
        } catch (IOException | RuntimeException e) {
            LOGGER.log(Level.WARNING, "Could not save " + file, e);
            return false;
        }
    }

    private Disk readDisk() {
        Data disk;
        try {
            disk = Json.readStrict(file, Data.class);
        } catch (NoSuchFileException e) {
            return new Disk(Status.MISSING, null);
        } catch (IOException e) {
            return new Disk(Status.UNREADABLE, null);
        } catch (RuntimeException e) {
            return new Disk(Status.CORRUPT, null);
        }
        if (disk == null) {
            return new Disk(Status.CORRUPT, null);
        }
        if (disk.version != VERSION) {
            return new Disk(Status.NEWER, null);
        }
        clean(disk);
        return new Disk(Status.OK, disk);
    }

    private boolean ownFile(String sourceKey, String name) {
        Set<String> names = ownFiles.get(sourceKey);
        return names != null && names.contains(name);
    }

    private void absorb(Data disk) {
        if (!choiceChanged) {
            if (disk.choice == Choice.OFF && data.choice != Choice.OFF) {
                generation++;
            }
            data.choice = disk.choice;
        }
        disk.toggles.forEach((key, on) -> {
            if (!ownToggles.contains(key)) {
                data.toggles.put(key, on);
            }
        });
        if (addedChanged) {
            for (String folder : disk.added) {
                if (!data.added.contains(folder)) {
                    data.added.add(folder);
                }
            }
        } else {
            data.added = new ArrayList<>(disk.added);
        }

        Map<String, FileRecord> held = new HashMap<>(data.records);
        if (disk.forgetEpoch > data.forgetEpoch) {
            data.records.keySet().retainAll(ownRecords);
            data.worlds.keySet().retainAll(ownWorlds);
            data.sources.replaceAll((key, entry) -> {
                Map<String, FileEntry> kept = new TreeMap<>(entry.files());
                kept.keySet().removeIf(name -> !ownFile(key, name));
                return entry.withFiles(kept);
            });
            data.forgetEpoch = disk.forgetEpoch;
            generation++;
        }
        boolean history = disk.forgetEpoch == data.forgetEpoch;

        Set<String> keys = new TreeSet<>(disk.sources.keySet());
        keys.addAll(ownSources);
        keys.addAll(ownFiles.keySet());
        if (!history) {
            keys.addAll(data.sources.keySet());
        }
        Map<String, SourceEntry> sources = new TreeMap<>();
        for (String key : keys) {
            SourceEntry mine = data.sources.get(key);
            SourceEntry theirs = disk.sources.get(key);
            SourceEntry described = mine != null && (ownSources.contains(key) || theirs == null) ? mine : theirs;
            if (described == null) {
                continue;
            }
            Map<String, FileEntry> files = new TreeMap<>();
            if (history) {
                if (theirs != null) {
                    files.putAll(theirs.files());
                }
            } else if (mine != null) {
                files.putAll(mine.files());
            }
            if (mine != null) {
                mine.files().forEach((name, entry) -> {
                    if (ownFile(key, name)) {
                        files.put(name, entry);
                    }
                });
            }
            sources.put(key, described.withFiles(files));
        }
        data.sources = sources;

        if (history) {
            Map<String, FileRecord> records = new TreeMap<>(disk.records);
            for (String fingerprint : ownRecords) {
                FileRecord mine = data.records.get(fingerprint);
                FileRecord theirs = records.get(fingerprint);
                if (mine != null && (theirs == null || richer(mine, theirs))) {
                    records.put(fingerprint, mine);
                }
            }
            data.records = records;
            Map<String, Map<Integer, Map<String, WorldTally>>> worlds = new TreeMap<>(disk.worlds);
            for (String gameDir : ownWorlds) {
                Map<Integer, Map<String, WorldTally>> mine = data.worlds.get(gameDir);
                if (mine != null) {
                    worlds.put(gameDir, mine);
                }
            }
            data.worlds = worlds;
        }

        for (String fingerprint : removedRecords) {
            if (!referenced(fingerprint)) {
                data.records.remove(fingerprint);
            }
        }
        ownFiles.forEach((key, names) -> {
            SourceEntry source = data.sources.get(key);
            if (source == null) {
                return;
            }
            for (String name : names) {
                FileEntry entry = source.files().get(name);
                if (entry != null && !data.records.containsKey(entry.fingerprint())
                        && held.containsKey(entry.fingerprint())) {
                    data.records.put(entry.fingerprint(), held.get(entry.fingerprint()));
                }
            }
        });
    }

    public static boolean richer(FileRecord candidate, FileRecord existing) {
        long mine = attributed(candidate);
        long theirs = attributed(existing);
        if (mine != theirs) {
            return mine > theirs;
        }
        return LATEST.equals(existing.fileName()) && !LATEST.equals(candidate.fileName());
    }

    private static long attributed(FileRecord record) {
        long count = 0;
        for (Session session : record.sessions()) {
            if (session.account() != null && !session.account().isEmpty()) {
                count++;
            }
        }
        return count;
    }
}
