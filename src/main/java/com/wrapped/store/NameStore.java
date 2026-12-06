package com.wrapped.store;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

public final class NameStore {
    static final int VERSION = 1;
    static final int RECHECK_DAYS = 30;
    static final long MAX_USERCACHE = 4L << 20;

    static final class Data {
        int version = VERSION;
        Set<String> names = new TreeSet<>();
        LocalDate checked;
    }

    private final Path file;
    private final Data data;

    private NameStore(Path file, Data data) {
        this.file = file;
        this.data = data;
    }

    public static NameStore load(Path dataDir, UUID uuid) {
        Path file = dataDir.resolve("names").resolve(uuid + ".json");
        Data data = Json.read(file, Data.class)
                .filter(d -> d.version == VERSION && d.names != null)
                .orElseGet(Data::new);
        data.names = new TreeSet<>(data.names);
        data.names.removeIf(n -> n == null || n.isBlank());
        return new NameStore(file, data);
    }

    public synchronized Set<String> names() {
        return Set.copyOf(data.names);
    }

    public synchronized boolean add(Collection<String> names) {
        boolean changed = false;
        for (String n : names) {
            if (n != null && !n.isBlank()) {
                changed |= data.names.add(n);
            }
        }
        return changed;
    }

    public synchronized boolean due(LocalDate today) {
        return data.checked == null || data.checked.plusDays(RECHECK_DAYS).isBefore(today) || data.checked.isAfter(today);
    }

    public synchronized void checked(LocalDate today) {
        data.checked = today;
    }

    public synchronized boolean save() {
        try {
            Json.write(file, data);
            return true;
        } catch (IOException | RuntimeException e) {
            System.getLogger("wrapped").log(System.Logger.Level.WARNING, "Could not save " + file, e);
            return false;
        }
    }

    public static Set<String> fromUserCache(Path gameDir, UUID uuid) {
        Set<String> out = new TreeSet<>();
        Path file = gameDir.resolve("usercache.json");
        try {
            if (!Files.isRegularFile(file) || Files.size(file) > MAX_USERCACHE) {
                return out;
            }
            try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                JsonElement root = Json.GSON.fromJson(in, JsonElement.class);
                if (root == null || !root.isJsonArray()) {
                    return out;
                }
                String id = uuid.toString().toLowerCase(Locale.ROOT);
                for (JsonElement e : root.getAsJsonArray()) {
                    if (e.isJsonObject() && id.equals(string(e.getAsJsonObject(), "uuid").toLowerCase(Locale.ROOT))) {
                        String name = string(e.getAsJsonObject(), "name");
                        if (!name.isBlank()) {
                            out.add(name);
                        }
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            return out;
        }
        return out;
    }

    public static Set<String> fromHistory(String body, UUID uuid) {
        Set<String> out = new TreeSet<>();
        try {
            JsonElement root = Json.GSON.fromJson(body, JsonElement.class);
            if (root == null || !root.isJsonObject() || !root.getAsJsonObject().has("data")) {
                return out;
            }
            JsonElement d = root.getAsJsonObject().get("data");
            if (!d.isJsonObject()) {
                return out;
            }
            JsonObject player = d.getAsJsonObject();
            if (!uuid.toString().equalsIgnoreCase(string(player, "uuid"))) {
                return out;
            }
            String current = string(player, "username");
            if (!current.isBlank()) {
                out.add(current);
            }
            JsonElement names = player.get("usernames");
            if (names != null && names.isJsonArray()) {
                for (JsonElement e : names.getAsJsonArray()) {
                    if (e.isJsonObject()) {
                        String n = string(e.getAsJsonObject(), "username");
                        if (!n.isBlank()) {
                            out.add(n);
                        }
                    }
                }
            }
        } catch (RuntimeException e) {
            return new TreeSet<>();
        }
        return out;
    }

    private static String string(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
    }
}
