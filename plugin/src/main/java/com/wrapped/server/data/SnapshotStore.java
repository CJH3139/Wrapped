package com.wrapped.server.data;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

public final class SnapshotStore {
    private final Path dir;

    public SnapshotStore(Path dir) {
        this.dir = dir;
    }

    public List<Snapshot> all() {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        List<Snapshot> out = new ArrayList<>();
        try (Stream<Path> files = Files.list(dir)) {
            for (Path p : files.filter(f -> f.getFileName().toString().endsWith(".json")).toList()) {
                try {
                    out.add(parse(Files.readString(p, StandardCharsets.UTF_8)));
                } catch (IOException | RuntimeException e) {
                    continue;
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        out.sort(Comparator.comparing(Snapshot::date));
        return out;
    }

    public void save(Snapshot snapshot) {
        try {
            Files.createDirectories(dir);
            Path target = dir.resolve(snapshot.date() + ".json");
            Path tmp = dir.resolve(snapshot.date() + ".json.tmp");
            Files.writeString(tmp, write(snapshot), StandardCharsets.UTF_8);
            Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public boolean needsYearStart(LocalDate today) {
        return all().stream().noneMatch(s -> s.date().getYear() == today.getYear());
    }

    private static String write(Snapshot s) {
        JsonObject root = new JsonObject();
        root.addProperty("date", s.date().toString());
        JsonObject players = new JsonObject();
        s.values().forEach((id, v) -> {
            JsonObject o = new JsonObject();
            o.addProperty("blocksMined", v.blocksMined());
            o.addProperty("mobKills", v.mobKills());
            o.addProperty("deaths", v.deaths());
            o.addProperty("distanceCm", v.distanceCm());
            o.addProperty("diamondsMined", v.diamondsMined());
            JsonObject kb = new JsonObject();
            v.killedBy().forEach(kb::addProperty);
            o.add("killedBy", kb);
            players.add(id.toString(), o);
        });
        root.add("players", players);
        return root.toString();
    }

    private static Snapshot parse(String json) {
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        Map<UUID, StatValues> values = new HashMap<>();
        for (var e : root.getAsJsonObject("players").entrySet()) {
            JsonObject o = e.getValue().getAsJsonObject();
            Map<String, Long> kb = new HashMap<>();
            o.getAsJsonObject("killedBy").entrySet().forEach(k -> kb.put(k.getKey(), k.getValue().getAsLong()));
            values.put(UUID.fromString(e.getKey()), new StatValues(o.get("blocksMined").getAsLong(),
                    o.get("mobKills").getAsLong(), o.get("deaths").getAsLong(), o.get("distanceCm").getAsLong(),
                    o.get("diamondsMined").getAsLong(), kb));
        }
        return new Snapshot(LocalDate.parse(root.get("date").getAsString()), values);
    }
}
