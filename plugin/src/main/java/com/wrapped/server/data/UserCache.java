package com.wrapped.server.data;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class UserCache {
    private UserCache() {
    }

    public static Map<UUID, String> read(String json) {
        Map<UUID, String> out = new HashMap<>();
        JsonElement root = JsonParser.parseString(json);
        if (!root.isJsonArray()) {
            return out;
        }
        for (JsonElement e : root.getAsJsonArray()) {
            try {
                JsonObject o = e.getAsJsonObject();
                if (o.has("uuid") && o.has("name")) {
                    out.put(UUID.fromString(o.get("uuid").getAsString()), o.get("name").getAsString());
                }
            } catch (RuntimeException ignored) {
                continue;
            }
        }
        return out;
    }
}
