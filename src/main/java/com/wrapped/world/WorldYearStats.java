package com.wrapped.world;

import com.wrapped.store.Nbt;
import java.io.IOException;
import java.lang.System.Logger.Level;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;

public final class WorldYearStats {
    private static final System.Logger LOGGER = System.getLogger("wrapped");
    private static final Duration PLAY_SLACK = Duration.ofMinutes(10);
    private static final Set<String> SEED_TAGS = Set.of("seed", "RandomSeed");

    private record End(WorldStatsReader.Detailed stats, LocalDateTime at, WorldSnapshots.Snapshot snapshot) {
    }

    private WorldYearStats() {
    }

    public static Optional<WorldStats> forYear(int year, Path savesDir, Path snapshotsDir, UUID uuid,
                                               Predicate<String> isBlockItem) {
        return forYear(year, savesDir, snapshotsDir, uuid, isBlockItem, WorldYearStats::creationTime);
    }

    public static Optional<WorldStats> forYear(int year, Path savesDir, Path snapshotsDir, UUID uuid,
                                               Predicate<String> isBlockItem,
                                               Function<Path, Optional<Instant>> creationTime) {
        return perWorld(year, savesDir, snapshotsDir, uuid, isBlockItem, creationTime)
                .filter(m -> !m.isEmpty())
                .map(m -> WorldTally.sum(m.values()).toStats());
    }

    public static Optional<Map<String, WorldTally>> perWorld(int year, Path savesDir, Path snapshotsDir, UUID uuid,
                                                             Predicate<String> isBlockItem) {
        return perWorld(year, savesDir, snapshotsDir, uuid, isBlockItem, WorldYearStats::creationTime, () -> false);
    }

    public static Optional<Map<String, WorldTally>> perWorld(int year, Path savesDir, Path snapshotsDir, UUID uuid,
                                                             Predicate<String> isBlockItem,
                                                             BooleanSupplier cancelled) {
        return perWorld(year, savesDir, snapshotsDir, uuid, isBlockItem, WorldYearStats::creationTime, cancelled);
    }

    static Optional<Map<String, WorldTally>> perWorld(int year, Path savesDir, Path snapshotsDir, UUID uuid,
                                                      Predicate<String> isBlockItem,
                                                      Function<Path, Optional<Instant>> creationTime) {
        return perWorld(year, savesDir, snapshotsDir, uuid, isBlockItem, creationTime, () -> false);
    }

    private static Optional<Map<String, WorldTally>> perWorld(int year, Path savesDir, Path snapshotsDir, UUID uuid,
                                                              Predicate<String> isBlockItem,
                                                              Function<Path, Optional<Instant>> creationTime,
                                                              BooleanSupplier cancelled) {
        Optional<List<Path>> listed = worlds(savesDir);
        if (listed.isEmpty()) {
            return Optional.empty();
        }
        List<Path> worlds = listed.get();
        ZoneId zone = ZoneId.systemDefault();
        LocalDateTime start = LocalDateTime.of(year, 1, 1, 0, 0);
        LocalDateTime end = start.plusYears(1);
        WorldSnapshots snapshots = new WorldSnapshots(snapshotsDir);
        Map<String, WorldTally> out = new HashMap<>();
        for (Path world : worlds) {
            if (cancelled.getAsBoolean()) {
                return Optional.empty();
            }
            worldYear(world, snapshots, uuid, isBlockItem, creationTime, zone, start, end)
                    .ifPresent(d -> out.merge(identity(world), WorldTally.of(d), WorldTally::plus));
        }
        return Optional.of(out);
    }

    public static Optional<Set<String>> identities(Path savesDir) {
        return identities(savesDir, () -> false);
    }

    public static Optional<Set<String>> identities(Path savesDir, BooleanSupplier cancelled) {
        return worlds(savesDir).flatMap(worlds -> {
            Set<String> out = new TreeSet<>();
            for (Path world : worlds) {
                if (cancelled.getAsBoolean()) {
                    return Optional.empty();
                }
                out.add(identity(world));
            }
            return Optional.of(out);
        });
    }

    private static Optional<List<Path>> worlds(Path savesDir) {
        if (!Files.isDirectory(savesDir)) {
            return Optional.of(List.of());
        }
        List<Path> worlds = new ArrayList<>();
        try (Stream<Path> dirs = Files.list(savesDir)) {
            dirs.filter(Files::isDirectory).forEach(worlds::add);
        } catch (IOException | RuntimeException e) {
            LOGGER.log(Level.WARNING, "Could not list worlds in " + savesDir, e);
            return Optional.empty();
        }
        return Optional.of(worlds);
    }

    static String identity(Path world) {
        String name = world.getFileName().toString();
        Optional<Long> seed = Nbt.findLong(world.resolve("level.dat"), SEED_TAGS)
                .or(() -> Nbt.findLong(world.resolve("data").resolve("minecraft").resolve("world_gen_settings.dat"),
                        SEED_TAGS));
        return seed.map(s -> name + "#" + s).orElse(name);
    }

    private static Optional<WorldStatsReader.Detailed> worldYear(Path world, WorldSnapshots snapshots, UUID uuid,
                                                                 Predicate<String> isBlockItem,
                                                                 Function<Path, Optional<Instant>> creationTime,
                                                                 ZoneId zone, LocalDateTime start,
                                                                 LocalDateTime end) {
        List<WorldSnapshots.Snapshot> all = snapshots.list(world.getFileName().toString());
        Optional<Path> live = WorldStatsReader.statsFile(world, uuid);
        Optional<End> last = end(live, all, isBlockItem, zone, start, end);
        if (last.isEmpty()) {
            return Optional.empty();
        }
        WorldStatsReader.Detailed endStats = last.get().stats();
        for (int i = all.size() - 1; i >= 0; i--) {
            WorldSnapshots.Snapshot s = all.get(i);
            if (!s.time().isBefore(start)) {
                continue;
            }
            Optional<WorldStatsReader.Detailed> before = WorldStatsReader.readDetailed(s.file(), isBlockItem);
            if (before.isPresent()) {
                if (before.get().playTicks() <= endStats.playTicks()) {
                    return Optional.of(subtract(endStats, before.get()));
                }
                break;
            }
        }
        if (createdInYear(world, live, endStats, last.get().at(), creationTime, zone, start, end)) {
            return Optional.of(endStats);
        }
        for (WorldSnapshots.Snapshot s : all) {
            if (s.time().isBefore(start) || !s.time().isBefore(end)) {
                continue;
            }
            if (s.equals(last.get().snapshot())) {
                return Optional.of(subtract(endStats, endStats));
            }
            Optional<WorldStatsReader.Detailed> first = WorldStatsReader.readDetailed(s.file(), isBlockItem);
            if (first.isPresent() && first.get().playTicks() <= endStats.playTicks()) {
                return Optional.of(subtract(endStats, first.get()));
            }
        }
        return Optional.empty();
    }

    private static Optional<End> end(Optional<Path> live, List<WorldSnapshots.Snapshot> all,
                                     Predicate<String> isBlockItem, ZoneId zone, LocalDateTime start,
                                     LocalDateTime end) {
        if (live.isPresent()) {
            Optional<LocalDateTime> modified = modified(live.get(), zone);
            if (modified.isPresent() && inRange(modified.get(), start, end)) {
                Optional<WorldStatsReader.Detailed> stats = WorldStatsReader.readDetailed(live.get(), isBlockItem);
                if (stats.isPresent()) {
                    return Optional.of(new End(stats.get(), modified.get(), null));
                }
            }
        }
        for (int i = all.size() - 1; i >= 0; i--) {
            WorldSnapshots.Snapshot s = all.get(i);
            if (inRange(s.time(), start, end)) {
                Optional<WorldStatsReader.Detailed> stats = WorldStatsReader.readDetailed(s.file(), isBlockItem);
                if (stats.isPresent()) {
                    return Optional.of(new End(stats.get(), s.time(), s));
                }
            }
        }
        return Optional.empty();
    }

    private static boolean createdInYear(Path world, Optional<Path> live, WorldStatsReader.Detailed endStats,
                                         LocalDateTime endAt, Function<Path, Optional<Instant>> creationTime,
                                         ZoneId zone, LocalDateTime start, LocalDateTime end) {
        List<Path> evidence = new ArrayList<>(List.of(world, world.resolve("level.dat")));
        live.ifPresent(evidence::add);
        LocalDateTime earliest = null;
        for (Path p : evidence) {
            if (!Files.exists(p)) {
                continue;
            }
            Optional<LocalDateTime> t = creationTime.apply(p).map(i -> LocalDateTime.ofInstant(i, zone));
            if (t.isPresent() && (earliest == null || t.get().isBefore(earliest))) {
                earliest = t.get();
            }
        }
        if (earliest == null || !inRange(earliest, start, end)) {
            return false;
        }
        Duration played = Duration.ofSeconds(endStats.playTicks() / 20);
        return played.compareTo(Duration.between(earliest, endAt).plus(PLAY_SLACK)) <= 0;
    }

    private static Optional<LocalDateTime> modified(Path file, ZoneId zone) {
        try {
            return Optional.of(LocalDateTime.ofInstant(Files.getLastModifiedTime(file).toInstant(), zone));
        } catch (IOException | RuntimeException e) {
            LOGGER.log(Level.WARNING, "Could not read modified time of " + file, e);
            return Optional.empty();
        }
    }

    private static boolean inRange(LocalDateTime t, LocalDateTime start, LocalDateTime end) {
        return !t.isBefore(start) && t.isBefore(end);
    }

    private static Optional<Instant> creationTime(Path path) {
        try {
            return Optional.of(Files.readAttributes(path, BasicFileAttributes.class).creationTime().toInstant());
        } catch (IOException | RuntimeException e) {
            LOGGER.log(Level.WARNING, "Could not read creation time of " + path, e);
            return Optional.empty();
        }
    }

    private static WorldStatsReader.Detailed subtract(WorldStatsReader.Detailed later,
                                                      WorldStatsReader.Detailed earlier) {
        Map<String, Long> killers = new HashMap<>();
        later.killedBy().forEach((k, v) -> {
            long diff = v - earlier.killedBy().getOrDefault(k, 0L);
            if (diff > 0) {
                killers.put(k, diff);
            }
        });
        WorldStats a = later.stats();
        WorldStats b = earlier.stats();
        WorldStats result = new WorldStats(
                clamp(a.blocksMined() - b.blocksMined()),
                clamp(a.blocksPlaced() - b.blocksPlaced()),
                clamp(a.damageDealt() - b.damageDealt()),
                clamp(a.damageTaken() - b.damageTaken()),
                clamp(a.mobKills() - b.mobKills()),
                clamp(a.deaths() - b.deaths()),
                WorldStatsReader.topKiller(killers));
        return new WorldStatsReader.Detailed(result, killers, clamp(later.playTicks() - earlier.playTicks()));
    }

    private static long clamp(long v) {
        return Math.max(0, v);
    }
}
