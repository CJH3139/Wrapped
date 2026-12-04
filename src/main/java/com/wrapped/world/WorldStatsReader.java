package com.wrapped.world;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.wrapped.store.Json;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

public final class WorldStatsReader {
    record Detailed(WorldStats stats, Map<String, Long> killedBy, long playTicks) {
    }

    // Block items that are also food: eating them counts as "used", which is not placing a block.
    static final Set<String> EDIBLE_BLOCK_ITEMS = Set.of("minecraft:carrot", "minecraft:potato",
            "minecraft:sweet_berries", "minecraft:glow_berries");

    private WorldStatsReader() {
    }

    // 26.1 moved per-player stats from <world>/stats to <world>/players/stats; a world can hold either.
    public static Optional<Path> statsFile(Path world, UUID uuid) {
        Path best = null;
        long bestTime = Long.MIN_VALUE;
        for (Path dir : List.of(world.resolve("players").resolve("stats"), world.resolve("stats"))) {
            Path file = dir.resolve(uuid + ".json");
            try {
                if (Files.isRegularFile(file)) {
                    long time = Files.getLastModifiedTime(file).toMillis();
                    if (best == null || time > bestTime) {
                        best = file;
                        bestTime = time;
                    }
                }
            } catch (IOException | RuntimeException ignored) {
            }
        }
        return Optional.ofNullable(best);
    }

    public static Optional<WorldStats> read(Path statsJson, Predicate<String> isBlockItem) {
        return readDetailed(statsJson, isBlockItem).map(Detailed::stats);
    }

    static Optional<Detailed> readDetailed(Path statsJson, Predicate<String> isBlockItem) {
        Optional<JsonObject> root = Json.read(statsJson, JsonObject.class);
        if (root.isEmpty()) {
            return Optional.empty();
        }
        JsonObject stats = object(root.get(), "stats");
        JsonObject custom = object(stats, "minecraft:custom");
        long mined = sum(object(stats, "minecraft:mined"), key -> true);
        long placed = sum(object(stats, "minecraft:used"),
                key -> !EDIBLE_BLOCK_ITEMS.contains(key) && isBlockItem.test(key));
        Map<String, Long> killedBy = new HashMap<>();
        for (Map.Entry<String, JsonElement> entry : object(stats, "minecraft:killed_by").entrySet()) {
            long value = number(entry.getValue());
            if (value > 0) {
                killedBy.put(entry.getKey(), value);
            }
        }
        WorldStats result = new WorldStats(
                mined,
                placed,
                number(custom.get("minecraft:damage_dealt")),
                number(custom.get("minecraft:damage_taken")),
                number(custom.get("minecraft:mob_kills")),
                number(custom.get("minecraft:deaths")),
                topKiller(killedBy));
        long play = Math.max(number(custom.get("minecraft:play_time")), number(custom.get("minecraft:play_one_minute")));
        return Optional.of(new Detailed(result, killedBy, play));
    }

    static Optional<String> topKiller(Map<String, Long> killedBy) {
        return killedBy.entrySet().stream()
                .filter(e -> e.getValue() > 0)
                .min((a, b) -> {
                    int byCount = Long.compare(b.getValue(), a.getValue());
                    return byCount != 0 ? byCount : a.getKey().compareTo(b.getKey());
                })
                .map(e -> displayName(e.getKey()));
    }

    static String displayName(String id) {
        String path = id.substring(id.indexOf(':') + 1);
        StringBuilder out = new StringBuilder();
        for (String word : path.split("[_/]")) {
            if (word.isEmpty()) {
                continue;
            }
            if (!out.isEmpty()) {
                out.append(' ');
            }
            out.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
        }
        return out.isEmpty() ? id : out.toString();
    }

    private static JsonObject object(JsonObject parent, String key) {
        JsonElement element = parent.get(key);
        return element != null && element.isJsonObject() ? element.getAsJsonObject() : new JsonObject();
    }

    private static long sum(JsonObject object, Predicate<String> filter) {
        long total = 0;
        for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
            if (filter.test(entry.getKey())) {
                total += number(entry.getValue());
            }
        }
        return total;
    }

    private static long number(JsonElement element) {
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            return 0;
        }
        return element.getAsLong();
    }
}
