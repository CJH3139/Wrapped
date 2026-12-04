package com.wrapped.server.data;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.HashMap;
import java.util.Map;

public final class StatFile {
    private StatFile() {
    }

    public static StatValues read(String json) {
        JsonObject stats = object(JsonParser.parseString(json).getAsJsonObject(), "stats");
        JsonObject mined = object(stats, "minecraft:mined");
        JsonObject custom = object(stats, "minecraft:custom");
        long blocks = 0;
        for (var e : mined.entrySet()) {
            blocks += e.getValue().getAsLong();
        }
        long distance = 0;
        for (var e : custom.entrySet()) {
            if (e.getKey().endsWith("_one_cm")) {
                distance += e.getValue().getAsLong();
            }
        }
        long diamonds = number(mined, "minecraft:diamond_ore") + number(mined, "minecraft:deepslate_diamond_ore");
        Map<String, Long> killedBy = new HashMap<>();
        for (var e : object(stats, "minecraft:killed_by").entrySet()) {
            killedBy.put(e.getKey(), e.getValue().getAsLong());
        }
        return new StatValues(blocks, number(custom, "minecraft:mob_kills"), number(custom, "minecraft:deaths"),
                distance, diamonds, killedBy);
    }

    private static JsonObject object(JsonObject parent, String key) {
        JsonElement e = parent.get(key);
        return e != null && e.isJsonObject() ? e.getAsJsonObject() : new JsonObject();
    }

    private static long number(JsonObject parent, String key) {
        JsonElement e = parent.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsLong() : 0;
    }
}
