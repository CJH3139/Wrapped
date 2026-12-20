package com.wrapped.scan;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public final class LocatorKit {
    private LocatorKit() {
    }

    public static Optional<Path> folder(String value, Path relativeTo) {
        if (value == null) {
            return Optional.empty();
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty() || trimmed.indexOf('\0') >= 0 || networkPath(trimmed)) {
            return Optional.empty();
        }
        try {
            Path path = Path.of(trimmed);
            if (!path.isAbsolute()) {
                if (relativeTo == null) {
                    return Optional.empty();
                }
                path = relativeTo.resolve(path);
            }
            path = path.normalize();
            return path.isAbsolute() ? Optional.of(path) : Optional.empty();
        } catch (InvalidPathException | UnsupportedOperationException e) {
            return Optional.empty();
        }
    }

    private static boolean networkPath(String value) {
        return value.length() >= 2 && slash(value.charAt(0)) && slash(value.charAt(1));
    }

    private static boolean slash(char c) {
        return c == '/' || c == '\\';
    }

    public static List<Source> minecraftShaped(Locator owner, Path root, ScanFiles files) {
        List<Source> out = new ArrayList<>();
        Path logs = root.resolve("logs");
        if (files.isDirectory(logs)) {
            out.add(source(owner, logs, root, root.getFileName() == null ? owner.name() : root.getFileName().toString()));
        }
        for (Path version : childDirs(root.resolve("versions"), files)) {
            Path versionLogs = version.resolve("logs");
            if (files.isDirectory(versionLogs)) {
                out.add(source(owner, versionLogs, version, version.getFileName().toString()));
            }
        }
        return out;
    }

    public static List<Source> gameDir(Locator owner, Path gameDir, String label, ScanFiles files) {
        Path logs = gameDir.resolve("logs");
        if (!files.isDirectory(logs)) {
            return List.of();
        }
        return List.of(source(owner, logs, gameDir, label));
    }

    public static Optional<Path> lineFolder(ScanFiles files, Path file, Path relativeTo) {
        return files.pointerLine(file).flatMap(value -> folder(value, relativeTo));
    }

    public static List<Path> jsonFolders(ScanFiles files, Path file, String key, Path relativeTo) {
        List<Path> out = new ArrayList<>();
        for (String value : files.pointerJson(file, Set.of(key)).getOrDefault(key, List.of())) {
            folder(value, relativeTo).ifPresent(out::add);
        }
        return out;
    }

    public static List<Source> logs(Locator owner, Path logDir, Optional<Path> gameDir, String label, ScanFiles files) {
        if (!files.isDirectory(logDir)) {
            return List.of();
        }
        return List.of(new Source(owner.name(), owner.bestEffort(), logDir, gameDir, label));
    }

    public static String label(Path path, String fallback) {
        return path.getFileName() == null ? fallback : path.getFileName().toString();
    }

    public static Path minecraftDir(Env env) {
        return switch (env.os()) {
            case WINDOWS -> env.appData().resolve(".minecraft");
            case MAC -> appSupport(env).resolve("minecraft");
            case LINUX -> env.home().resolve(".minecraft");
        };
    }

    public static Path appSupport(Env env) {
        return env.home().resolve("Library").resolve("Application Support");
    }

    public static List<Source> instances(Locator owner, List<Path> containers, List<String> markers, String gameSub,
            ScanFiles files) {
        Map<String, Source> found = new LinkedHashMap<>();
        for (Path container : new LinkedHashSet<>(containers)) {
            for (Path instance : childDirs(container, files)) {
                String label = instance.getFileName().toString();
                if (label.startsWith(".") || !hasMarker(instance, markers, files)) {
                    continue;
                }
                Path gameDir = gameSub == null ? instance : instance.resolve(gameSub);
                gameDir(owner, gameDir, label, files).forEach(source -> found.putIfAbsent(source.key(), source));
            }
        }
        return List.copyOf(found.values());
    }

    private static boolean hasMarker(Path instance, List<String> markers, ScanFiles files) {
        if (markers.isEmpty()) {
            return true;
        }
        return files.list(instance).stream().anyMatch(entry -> !entry.directory() && markers.contains(entry.name()));
    }

    public static List<Path> childDirs(Path dir, ScanFiles files) {
        List<Path> out = new ArrayList<>();
        files.list(dir).stream()
                .filter(ScanFiles.Entry::directory)
                .sorted(Comparator.comparing(ScanFiles.Entry::name))
                .forEach(entry -> out.add(entry.path()));
        return out;
    }

    private static Source source(Locator owner, Path logDir, Path gameDir, String label) {
        return new Source(owner.name(), owner.bestEffort(), logDir, Optional.of(gameDir), label);
    }
}
