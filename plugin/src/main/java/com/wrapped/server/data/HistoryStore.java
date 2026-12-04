package com.wrapped.server.data;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

public final class HistoryStore {
    private record FileEntry(long size, LocalDate date, List<Session> sessions, Map<String, Integer> chat,
            boolean chatRecognised, List<Session> openAtEnd, Map<String, LocalDateTime> danglingCloses) {
    }

    private final Path file;
    private LocalDate installDate;
    private boolean dirty;
    private final Map<String, FileEntry> files = new TreeMap<>();
    private final List<Session> live = new ArrayList<>();
    private final Map<LocalDate, Map<UUID, Integer>> liveChat = new TreeMap<>();

    public HistoryStore(Path dir, Clock clock) {
        this.file = dir.resolve("history.json");
        if (Files.exists(file)) {
            try {
                read(JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject());
            } catch (IOException | RuntimeException e) {
                moveAside();
            }
        }
        if (installDate == null) {
            installDate = LocalDate.now(clock);
            dirty = true;
            flush();
        }
    }

    public synchronized LocalDate installDate() {
        return installDate;
    }

    public synchronized boolean hasFile(String name, long size) {
        FileEntry e = files.get(name);
        return e != null && e.size() == size;
    }

    public synchronized void putFile(String name, long size, LocalDate date, List<Session> sessions,
            Map<String, Integer> chat, boolean chatRecognised) {
        putFile(name, size, date, sessions, chat, chatRecognised, List.of(), Map.of());
    }

    public synchronized void putFile(String name, long size, LocalDate date, List<Session> sessions,
            Map<String, Integer> chat, boolean chatRecognised, List<Session> openAtEnd,
            Map<String, LocalDateTime> danglingCloses) {
        files.put(name, new FileEntry(size, date, List.copyOf(sessions), Map.copyOf(chat), chatRecognised,
                List.copyOf(openAtEnd), Map.copyOf(danglingCloses)));
        dirty = true;
    }

    public synchronized void recordSession(Session s) {
        live.add(s);
        dirty = true;
    }

    public synchronized void recordChat(UUID uuid, String name, LocalDate day) {
        liveChat.computeIfAbsent(day, d -> new HashMap<>()).merge(uuid, 1, Integer::sum);
        dirty = true;
    }

    public synchronized void flush() {
        if (dirty) {
            save();
            dirty = false;
        }
    }

    public synchronized History load() {
        List<Session> logSessions = new ArrayList<>();
        Map<LocalDate, Map<String, Integer>> logChat = new HashMap<>();
        Map<LocalDate, Boolean> recognised = new HashMap<>();
        List<LogTail> tails = new ArrayList<>();
        files.forEach((name, e) -> tails.add(new LogTail(e.date(), name, e.openAtEnd(), e.danglingCloses())));
        tails.sort(SessionStitch.ORDER);
        for (FileEntry e : files.values()) {
            logSessions.addAll(e.sessions());
            e.chat().forEach((player, n) -> logChat.computeIfAbsent(e.date(), d -> new HashMap<>())
                    .merge(player, n, Integer::sum));
            recognised.merge(e.date(), e.chatRecognised(), Boolean::logicalOr);
        }
        Map<LocalDate, Map<UUID, Integer>> liveCopy = new HashMap<>();
        liveChat.forEach((d, m) -> liveCopy.put(d, new HashMap<>(m)));
        return new History(logSessions, new ArrayList<>(live), logChat, recognised, liveCopy, installDate, tails);
    }

    private void moveAside() {
        try {
            Files.move(file, file.resolveSibling(file.getFileName() + ".corrupt"),
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            try {
                Files.deleteIfExists(file);
            } catch (IOException ignored) {
                return;
            }
        }
    }

    private void save() {
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, write().toString(), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private JsonObject write() {
        JsonObject root = new JsonObject();
        root.addProperty("installDate", installDate.toString());
        JsonObject fs = new JsonObject();
        files.forEach((name, e) -> {
            JsonObject o = new JsonObject();
            o.addProperty("size", e.size());
            o.addProperty("date", e.date().toString());
            o.add("sessions", writeSessions(e.sessions()));
            JsonObject chat = new JsonObject();
            e.chat().forEach(chat::addProperty);
            o.add("chat", chat);
            o.addProperty("chatRecognised", e.chatRecognised());
            if (!e.openAtEnd().isEmpty()) {
                o.add("openAtEnd", writeSessions(e.openAtEnd()));
            }
            if (!e.danglingCloses().isEmpty()) {
                JsonObject closes = new JsonObject();
                e.danglingCloses().forEach((player, at) -> closes.addProperty(player, at.toString()));
                o.add("danglingCloses", closes);
            }
            fs.add(name, o);
        });
        root.add("files", fs);
        root.add("live", writeSessions(live));
        JsonObject lc = new JsonObject();
        liveChat.forEach((day, m) -> {
            JsonObject o = new JsonObject();
            m.forEach((id, n) -> o.addProperty(id.toString(), n));
            lc.add(day.toString(), o);
        });
        root.add("liveChat", lc);
        return root;
    }

    private static JsonArray writeSessions(List<Session> sessions) {
        JsonArray arr = new JsonArray();
        for (Session s : sessions) {
            JsonObject o = new JsonObject();
            if (s.uuid() != null) {
                o.addProperty("uuid", s.uuid().toString());
            }
            o.addProperty("name", s.name());
            o.addProperty("start", s.start().toString());
            o.addProperty("end", s.end().toString());
            arr.add(o);
        }
        return arr;
    }

    private void read(JsonObject root) {
        LocalDate install = LocalDate.parse(root.get("installDate").getAsString());
        Map<String, FileEntry> fs = new TreeMap<>();
        for (var e : root.getAsJsonObject("files").entrySet()) {
            JsonObject o = e.getValue().getAsJsonObject();
            Map<String, Integer> chat = new HashMap<>();
            o.getAsJsonObject("chat").entrySet().forEach(c -> chat.put(c.getKey(), c.getValue().getAsInt()));
            List<Session> openAtEnd = o.has("openAtEnd") ? readSessions(o.getAsJsonArray("openAtEnd")) : List.of();
            Map<String, LocalDateTime> closes = new HashMap<>();
            if (o.has("danglingCloses")) {
                o.getAsJsonObject("danglingCloses").entrySet()
                        .forEach(c -> closes.put(c.getKey(), LocalDateTime.parse(c.getValue().getAsString())));
            }
            fs.put(e.getKey(), new FileEntry(o.get("size").getAsLong(), LocalDate.parse(o.get("date").getAsString()),
                    readSessions(o.getAsJsonArray("sessions")), chat, o.get("chatRecognised").getAsBoolean(),
                    openAtEnd, closes));
        }
        List<Session> liveSessions = readSessions(root.getAsJsonArray("live"));
        Map<LocalDate, Map<UUID, Integer>> lc = new TreeMap<>();
        for (var e : root.getAsJsonObject("liveChat").entrySet()) {
            Map<UUID, Integer> m = new HashMap<>();
            e.getValue().getAsJsonObject().entrySet()
                    .forEach(c -> m.put(UUID.fromString(c.getKey()), c.getValue().getAsInt()));
            lc.put(LocalDate.parse(e.getKey()), m);
        }
        installDate = install;
        files.putAll(fs);
        live.addAll(liveSessions);
        liveChat.putAll(lc);
    }

    private static List<Session> readSessions(JsonArray arr) {
        List<Session> out = new ArrayList<>();
        for (JsonElement el : arr) {
            JsonObject o = el.getAsJsonObject();
            UUID id = o.has("uuid") ? UUID.fromString(o.get("uuid").getAsString()) : null;
            out.add(new Session(id, o.get("name").getAsString(), LocalDateTime.parse(o.get("start").getAsString()),
                    LocalDateTime.parse(o.get("end").getAsString())));
        }
        return out;
    }
}
