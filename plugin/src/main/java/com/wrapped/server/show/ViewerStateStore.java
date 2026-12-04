package com.wrapped.server.show;

import com.google.gson.Gson;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

public final class ViewerStateStore {
    private static final Gson GSON = new Gson();

    private final Path dir;

    public ViewerStateStore(Path dir) {
        this.dir = dir;
    }

    public void save(ViewerState state) {
        try {
            Files.createDirectories(dir);
            Path target = dir.resolve(state.uuid() + ".json");
            Path tmp = dir.resolve(state.uuid() + ".json.tmp");
            Files.writeString(tmp, GSON.toJson(state), StandardCharsets.UTF_8);
            Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public Optional<ViewerState> load(UUID id) {
        return read(dir.resolve(id + ".json"));
    }

    public void delete(UUID id) {
        try {
            Files.deleteIfExists(dir.resolve(id + ".json"));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public Set<UUID> pending() {
        if (!Files.isDirectory(dir)) {
            return Set.of();
        }
        Set<UUID> out = new HashSet<>();
        try (Stream<Path> files = Files.list(dir)) {
            for (Path p : files.filter(f -> f.getFileName().toString().endsWith(".json")).toList()) {
                read(p).ifPresent(s -> out.add(s.uuid()));
            }
        } catch (IOException e) {
            return Set.of();
        }
        return out;
    }

    private static Optional<ViewerState> read(Path file) {
        try {
            ViewerState s = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), ViewerState.class);
            if (s == null || s.uuid() == null || s.world() == null || s.gameMode() == null) {
                return Optional.empty();
            }
            return Optional.of(s);
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }
}
