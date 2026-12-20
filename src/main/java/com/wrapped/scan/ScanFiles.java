package com.wrapped.scan;

import com.wrapped.logs.LogFileName;
import com.wrapped.logs.LogReader;
import com.wrapped.store.NameStore;
import com.wrapped.world.WorldTally;
import com.wrapped.world.WorldYearStats;
import java.io.IOException;
import java.io.FilterInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

public final class ScanFiles {
    public record Entry(Path path, String name, boolean directory, long size, long modified, boolean offline) {}

    public record Worlds(Set<String> identities, Map<Integer, Map<String, WorldTally>> byYear) {
        public Worlds {
            identities = Set.copyOf(identities);
            byYear = Map.copyOf(byYear);
        }
    }

    public static final long MAX_POINTER = 4L << 20;
    public static final long MAX_LOG = 64L << 20;
    public static final long MAX_GZ = 8L << 20;
    public static final int LIST_CAP = 50_000;
    public static final int MAX_WORLDS = 200;
    public static final Set<String> POINTER_NAMES = Set.of(
            "launcher_profiles.json", "launcher_profiles_microsoft_store.json",
            "multimc.cfg", "ultimmc.cfg", "polymc.cfg", "manymc.cfg", "prismlauncher.cfg", "pollymc.cfg",
            "fjordlauncher.cfg", "elyprismlauncher.cfg", "freesmlauncher.cfg",
            "settings.json", "launcher.json", "instances.json", "user-game-directories.json",
            "config.v1.json", "legacy.properties", "runtime_path_override", "override.data", "root");

    private static final long OFFLINE_BITS = 0x1000L | 0x400000L | 0x40000L;
    private static final String USER_CACHE = "usercache.json";

    private final Env env;
    private final int listCap;
    private final Predicate<Path> offline;
    private volatile boolean protectedAllowed;
    volatile BiConsumer<String, Path> trace = (operation, path) -> {
    };

    public ScanFiles(Env env) {
        this(env, LIST_CAP);
    }

    ScanFiles(Env env, int listCap) {
        this(env, listCap, path -> dosOffline(env, path));
    }

    ScanFiles(Env env, int listCap, Predicate<Path> offline) {
        this.env = env;
        this.listCap = listCap;
        this.offline = offline;
    }

    public void allowProtected(boolean allowed) {
        this.protectedAllowed = allowed;
    }

    boolean blocked(Path path) {
        if (protectedAllowed || env.os() != Env.Os.MAC) {
            return false;
        }
        try {
            String normal = path.toAbsolutePath().normalize().toString().toLowerCase(Locale.ROOT);
            String separator = path.getFileSystem().getSeparator();
            for (String folder : List.of("Documents", "Desktop", "Downloads")) {
                String root = env.home().resolve(folder).toAbsolutePath().normalize().toString().toLowerCase(Locale.ROOT);
                if (normal.equals(root) || normal.startsWith(root + separator)) {
                    return true;
                }
            }
            return false;
        } catch (RuntimeException e) {
            return true;
        }
    }

    public boolean isDirectory(Path dir) {
        trace.accept("isDirectory", dir);
        try {
            return !blocked(dir) && Files.isDirectory(dir);
        } catch (RuntimeException e) {
            return false;
        }
    }

    public List<Entry> list(Path dir) {
        trace.accept("list", dir);
        if (blocked(dir)) {
            return List.of();
        }
        List<Entry> out = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
            for (Path child : stream) {
                if (out.size() >= listCap) {
                    break;
                }
                try {
                    BasicFileAttributes attrs = Files.readAttributes(child, BasicFileAttributes.class);
                    out.add(new Entry(child, child.getFileName().toString(), attrs.isDirectory(), attrs.size(),
                            attrs.lastModifiedTime().toMillis(), offline.test(child)));
                } catch (IOException | RuntimeException e) {
                    continue;
                }
            }
        } catch (IOException | RuntimeException e) {
            return Collections.unmodifiableList(out);
        }
        return Collections.unmodifiableList(out);
    }

    private static boolean dosOffline(Env env, Path path) {
        if (env.os() != Env.Os.WINDOWS) {
            return false;
        }
        try {
            Object bits = Files.readAttributes(path, "dos:*").get("attributes");
            return bits instanceof Number n && (n.longValue() & OFFLINE_BITS) != 0;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    public boolean isLogName(String name) {
        return name != null && (name.equals("latest.log") || LogFileName.parse(name).isPresent());
    }

    public Optional<String> readLog(Path file, Consumer<String> lines) {
        trace.accept("readLog", file);
        Path name = file.getFileName();
        if (name == null || !isLogName(name.toString()) || blocked(file)) {
            return Optional.empty();
        }
        return LogReader.stream(file, lines);
    }

    private boolean pointerOk(Path file) {
        trace.accept("pointer", file);
        Path name = file.getFileName();
        if (name == null || !POINTER_NAMES.contains(name.toString()) || blocked(file) || offline.test(file)) {
            return false;
        }
        try {
            BasicFileAttributes attrs = Files.readAttributes(file, BasicFileAttributes.class);
            return attrs.isRegularFile() && attrs.size() <= MAX_POINTER;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    private Reader open(Path file) throws IOException {
        return new InputStreamReader(limited(Files.newInputStream(file), MAX_POINTER), StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPLACE)
                .onUnmappableCharacter(CodingErrorAction.REPLACE));
    }

    static InputStream limited(InputStream in, long limit) {
        return new FilterInputStream(in) {
            private long left = limit;

            @Override
            public int read() throws IOException {
                if (left <= 0) {
                    return -1;
                }
                int b = super.read();
                if (b >= 0) {
                    left--;
                }
                return b;
            }

            @Override
            public int read(byte[] buffer, int offset, int length) throws IOException {
                if (left <= 0) {
                    return -1;
                }
                int n = super.read(buffer, offset, (int) Math.min(length, left));
                if (n > 0) {
                    left -= n;
                }
                return n;
            }
        };
    }

    public Map<String, List<String>> pointerJson(Path file, Set<String> paths) {
        if (!pointerOk(file)) {
            return Map.of();
        }
        try (Reader in = open(file)) {
            return PointerReader.json(in, paths);
        } catch (IOException | RuntimeException e) {
            return Map.of();
        }
    }

    public Map<String, String> pointerKeys(Path file, Set<String> keys) {
        if (!pointerOk(file)) {
            return Map.of();
        }
        try (Reader in = open(file)) {
            return PointerReader.keyValue(in, keys);
        } catch (IOException | RuntimeException e) {
            return Map.of();
        }
    }

    public Map<String, String> pointerProperties(Path file, Set<String> keys) {
        if (!pointerOk(file)) {
            return Map.of();
        }
        try (Reader in = open(file)) {
            return PointerReader.properties(in, keys);
        } catch (IOException | RuntimeException e) {
            return Map.of();
        }
    }

    public Optional<String> pointerLine(Path file) {
        if (!pointerOk(file)) {
            return Optional.empty();
        }
        try (Reader in = open(file)) {
            return PointerReader.line(in);
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    public Set<String> userCacheNames(Path gameDir, UUID uuid) {
        trace.accept("userCacheNames", gameDir);
        if (blocked(gameDir) || offline.test(gameDir.resolve(USER_CACHE))) {
            return Set.of();
        }
        return NameStore.fromUserCache(gameDir, uuid);
    }

    public int worldFolders(Path gameDir) {
        int count = 0;
        for (Entry entry : list(gameDir.resolve("saves"))) {
            if (entry.directory()) {
                count++;
            }
        }
        return count;
    }

    public Optional<Worlds> worlds(Path gameDir, Path dataDir, Set<Integer> years, UUID uuid,
            Predicate<String> isBlockItem) {
        return worlds(gameDir, dataDir, years, uuid, isBlockItem, () -> false);
    }

    public Optional<Worlds> worlds(Path gameDir, Path dataDir, Set<Integer> years, UUID uuid,
            Predicate<String> isBlockItem, BooleanSupplier cancelled) {
        trace.accept("worlds", gameDir);
        return readWorlds(gameDir, uuid, cancelled, () -> {
            Map<Integer, Map<String, WorldTally>> byYear = new TreeMap<>();
            for (int year : years) {
                if (cancelled.getAsBoolean()) {
                    return Optional.empty();
                }
                Optional<Map<String, WorldTally>> found = WorldYearStats.perWorld(year, gameDir.resolve("saves"),
                        dataDir.resolve("scan").resolve("no-snapshots"), uuid, isBlockItem, cancelled);
                if (found.isEmpty()) {
                    return Optional.empty();
                }
                if (!found.get().isEmpty()) {
                    byYear.put(year, found.get());
                }
            }
            return Optional.of(byYear);
        });
    }

    public Optional<Set<String>> worldIdentities(Path gameDir, UUID uuid) {
        return worldIdentities(gameDir, uuid, () -> false);
    }

    public Optional<Set<String>> worldIdentities(Path gameDir, UUID uuid, BooleanSupplier cancelled) {
        trace.accept("worldIdentities", gameDir);
        return readWorlds(gameDir, uuid, cancelled, () -> Optional.of(Map.of())).map(Worlds::identities);
    }

    private Optional<Worlds> readWorlds(Path gameDir, UUID uuid, BooleanSupplier cancelled,
            Supplier<Optional<Map<Integer, Map<String, WorldTally>>>> tallies) {
        if (blocked(gameDir)) {
            return Optional.empty();
        }
        try {
            Path saves = gameDir.resolve("saves");
            if (worldFilesOffline(saves, uuid, cancelled)) {
                return Optional.empty();
            }
            Optional<Set<String>> identities = WorldYearStats.identities(saves, cancelled);
            if (identities.isEmpty()) {
                return Optional.empty();
            }
            return tallies.get().map(byYear -> new Worlds(identities.get(), byYear));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    private boolean worldFilesOffline(Path saves, UUID uuid, BooleanSupplier cancelled) {
        String stats = uuid + ".json";
        for (Entry world : list(saves)) {
            if (cancelled.getAsBoolean()) {
                return true;
            }
            if (!world.directory()) {
                continue;
            }
            Path dir = world.path();
            if (offlineIn(dir, "level.dat")
                    || offlineIn(dir.resolve("data").resolve("minecraft"), "world_gen_settings.dat")
                    || offlineIn(dir.resolve("stats"), stats)
                    || offlineIn(dir.resolve("players").resolve("stats"), stats)) {
                return true;
            }
        }
        return false;
    }

    private boolean offlineIn(Path dir, String name) {
        for (Entry entry : list(dir)) {
            if (entry.offline() && entry.name().equals(name)) {
                return true;
            }
        }
        return false;
    }
}
