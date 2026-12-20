package com.wrapped.scan;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

public record Env(Os os, Path home, Map<String, String> vars, Path gameDir, Path workDir, Optional<Path> activeLog) {
    public enum Os { WINDOWS, MAC, LINUX }

    private static final List<String> NAMES = List.of("APPDATA", "LOCALAPPDATA", "XDG_CONFIG_HOME", "XDG_DATA_HOME",
            "INST_DIR", "INSIDE_MODRINTH_SANDBOX");

    public static Env current(Path gameDir, Optional<Path> activeLog) {
        Os os = osOf(System.getProperty("os.name", ""));
        Map<String, String> vars = new HashMap<>();
        for (String key : NAMES) {
            String value = System.getenv(key);
            if (value != null) {
                vars.put(key, value);
            }
        }
        Path home = Path.of(System.getProperty("user.home", "."));
        Path work = Path.of(System.getProperty("user.dir", "."));
        return new Env(os, home, Map.copyOf(vars), gameDir, work, activeLog);
    }

    static Os osOf(String osName) {
        String name = osName.toLowerCase(Locale.ROOT);
        if (name.contains("mac") || name.contains("darwin")) {
            return Os.MAC;
        }
        return name.contains("win") ? Os.WINDOWS : Os.LINUX;
    }

    public Optional<Path> var(String name) {
        String value = vars.get(name);
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        try {
            Path path = Path.of(value.trim());
            return path.isAbsolute() ? Optional.of(path) : Optional.empty();
        } catch (InvalidPathException e) {
            return Optional.empty();
        }
    }

    public Path appData() {
        return var("APPDATA").orElseGet(() -> home.resolve("AppData").resolve("Roaming"));
    }

    public Path localAppData() {
        return var("LOCALAPPDATA").orElseGet(() -> home.resolve("AppData").resolve("Local"));
    }

    public Path configHome() {
        return var("XDG_CONFIG_HOME").orElseGet(() -> home.resolve(".config"));
    }

    public Path dataHome() {
        return var("XDG_DATA_HOME").orElseGet(() -> home.resolve(".local").resolve("share"));
    }

    public List<Path> flatpak(String appId) {
        return os == Os.LINUX ? List.of(home.resolve(".var").resolve("app").resolve(appId)) : List.of();
    }

    public boolean sandboxed() {
        return vars.containsKey("INSIDE_MODRINTH_SANDBOX");
    }
}
