package com.wrapped.store;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

public record LogDirs(Path primary, List<Path> dirs, Optional<Path> active) {
    static final String LATEST = "latest.log";

    public LogDirs {
        dirs = List.copyOf(dirs);
    }

    public static LogDirs only(Path gameDir) {
        Path primary = gameDir.resolve("logs");
        return new LogDirs(primary, List.of(primary), Optional.empty());
    }

    public static LogDirs find(Path gameDir) {
        return find(gameDir, activeLog(), Path.of(System.getProperty("user.dir", ".")));
    }

    static LogDirs find(Path gameDir, Optional<Path> active, Path workDir) {
        Path primary = gameDir.resolve("logs");
        Map<String, Path> dirs = new LinkedHashMap<>();
        add(dirs, primary);
        active.ifPresent(file -> add(dirs, file.getParent()));
        add(dirs, workDir.resolve("logs"));
        for (Path cluster : oneClientClusters(gameDir)) {
            add(dirs, cluster.resolve("logs"));
        }
        for (Path feather : featherHistory(gameDir, active.orElse(null))) {
            add(dirs, feather.resolve("logs"));
        }
        return new LogDirs(primary, new ArrayList<>(dirs.values()), active);
    }

    private static void add(Map<String, Path> dirs, Path dir) {
        if (dir != null && Files.isDirectory(dir)) {
            dirs.putIfAbsent(TotalStore.key(dir), dir);
        }
    }

    static List<Path> oneClientClusters(Path gameDir) {
        Path parent = gameDir.toAbsolutePath().normalize().getParent();
        if (parent == null) {
            return List.of();
        }
        Path clusters = parent.resolve("clusters");
        if (!Files.isDirectory(clusters)) {
            return List.of();
        }
        try (Stream<Path> s = Files.list(clusters)) {
            return s.filter(p -> Files.isRegularFile(p.resolve(".instance.json"))).sorted().toList();
        } catch (IOException | RuntimeException e) {
            return List.of();
        }
    }

    static List<Path> featherHistory(Path... from) {
        Map<String, Path> out = new LinkedHashMap<>();
        for (Path start : from) {
            if (start == null) {
                continue;
            }
            for (Path p = start.toAbsolutePath().normalize(); p != null; p = p.getParent()) {
                Path name = p.getFileName();
                if (name == null || !name.toString().equalsIgnoreCase(".dawn") || p.getParent() == null) {
                    continue;
                }
                for (String shared : List.of(".minecraft", "minecraft")) {
                    Path dir = p.getParent().resolve(shared);
                    if (Files.isDirectory(dir.resolve("feather"))) {
                        out.putIfAbsent(TotalStore.key(dir), dir);
                    }
                }
                break;
            }
        }
        return List.copyOf(out.values());
    }

    public static Optional<Path> activeLog() {
        try {
            Class<?> manager = Class.forName("org.apache.logging.log4j.LogManager");
            Object context = manager.getMethod("getContext", boolean.class).invoke(null, false);
            Object config = context.getClass().getMethod("getConfiguration").invoke(context);
            Map<?, ?> appenders = (Map<?, ?>) config.getClass().getMethod("getAppenders").invoke(config);
            for (Object appender : appenders.values()) {
                Method fileName;
                try {
                    fileName = appender.getClass().getMethod("getFileName");
                } catch (NoSuchMethodException e) {
                    continue;
                }
                if (fileName.invoke(appender) instanceof String name) {
                    Path file = Path.of(name).toAbsolutePath().normalize();
                    if (file.getFileName() != null && file.getFileName().toString().equals(LATEST)
                            && Files.isRegularFile(file)) {
                        return Optional.of(file);
                    }
                }
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return Optional.empty();
        }
        return Optional.empty();
    }

    boolean isActive(Path dir, Path file) {
        if (active.isEmpty()) {
            return TotalStore.key(dir).equals(TotalStore.key(primary));
        }
        return TotalStore.key(file).equals(TotalStore.key(active.get()));
    }

    boolean isPrimary(Path dir) {
        return TotalStore.key(dir).equals(TotalStore.key(primary));
    }
}
