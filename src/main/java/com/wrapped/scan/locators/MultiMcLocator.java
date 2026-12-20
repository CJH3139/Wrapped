package com.wrapped.scan.locators;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.wrapped.scan.Env;
import com.wrapped.scan.Locator;
import com.wrapped.scan.LocatorKit;
import com.wrapped.scan.ScanFiles;
import com.wrapped.scan.Source;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

public final class MultiMcLocator implements Locator {
    static final String INSTANCE_DIR = "InstanceDir";
    static final String ADDITIONAL_DIRS = "AdditionalInstanceDirs";
    static final Set<String> KEYS = Set.of(INSTANCE_DIR, ADDITIONAL_DIRS);

    private static final List<String> GAME_DIRS = List.of("minecraft", ".minecraft");

    private final String name;
    private final String folder;
    private final List<String> cfgNames;
    private final String flatpakId;
    private final boolean multimcLine;
    private final boolean legacyLower;
    private final boolean snap;

    private MultiMcLocator(String name, String folder, List<String> cfgNames, String flatpakId, boolean multimcLine,
            boolean legacyLower, boolean snap) {
        this.name = name;
        this.folder = folder;
        this.cfgNames = cfgNames;
        this.flatpakId = flatpakId;
        this.multimcLine = multimcLine;
        this.legacyLower = legacyLower;
        this.snap = snap;
    }

    public static List<MultiMcLocator> family() {
        return List.of(
                new MultiMcLocator("Prism Launcher", "PrismLauncher",
                        List.of("prismlauncher.cfg", "polymc.cfg", "multimc.cfg"),
                        "org.prismlauncher.PrismLauncher", false, false, true),
                new MultiMcLocator("MultiMC", "MultiMC", List.of("multimc.cfg"), null, true, false, false),
                new MultiMcLocator("PolyMC", "PolyMC", List.of("polymc.cfg"), "org.polymc.PolyMC", false, true, false),
                new MultiMcLocator("UltimMC", "UltimMC", List.of("ultimmc.cfg"), null, true, false, false),
                new MultiMcLocator("Fjord Launcher", "FjordLauncher",
                        List.of("fjordlauncher.cfg", "pollymc.cfg", "prismlauncher.cfg", "polymc.cfg", "multimc.cfg"),
                        "org.unmojang.FjordLauncher", false, false, false),
                new MultiMcLocator("ElyPrism Launcher", "ElyPrismLauncher",
                        List.of("elyprismlauncher.cfg", "prismlauncher.cfg", "polymc.cfg", "multimc.cfg"),
                        "io.github.elyprismlauncher.ElyPrismLauncher", false, false, false),
                new MultiMcLocator("Freesm Launcher", "FreesmLauncher", List.of("freesmlauncher.cfg"),
                        "org.freesmlauncher.FreesmLauncher", false, false, false),
                new MultiMcLocator("ManyMC", "ManyMC", List.of("manymc.cfg"), null, false, true, false));
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public List<Path> defaultRoots(Env env) {
        List<Path> roots = new ArrayList<>();
        String lower = folder.toLowerCase(Locale.ROOT);
        switch (env.os()) {
            case WINDOWS -> {
                if (multimcLine) {
                    roots.add(env.home().resolve(folder));
                    roots.add(env.home().resolve("Desktop").resolve(folder));
                    roots.add(env.home().resolve("Downloads").resolve(folder));
                } else {
                    roots.add(env.appData().resolve(folder));
                }
            }
            case MAC -> {
                if (multimcLine) {
                    roots.add(Path.of("/Applications", folder + ".app", "Data"));
                    roots.add(env.home().resolve("Applications").resolve(folder + ".app").resolve("Data"));
                } else {
                    roots.add(env.home().resolve("Library").resolve("Application Support").resolve(folder));
                }
            }
            case LINUX -> {
                if (multimcLine) {
                    roots.add(env.dataHome().resolve(lower));
                    roots.add(env.dataHome().resolve(folder));
                } else {
                    if (legacyLower) {
                        roots.add(env.dataHome().resolve(lower));
                    }
                    roots.add(env.dataHome().resolve(folder));
                    if (flatpakId != null) {
                        for (Path flatpak : env.flatpak(flatpakId)) {
                            roots.add(flatpak.resolve("data").resolve(folder));
                        }
                    }
                    if (snap) {
                        roots.add(env.home().resolve("snap").resolve("prismlauncher").resolve("common"));
                    }
                }
            }
        }
        return roots;
    }

    @Override
    public List<Source> find(Env env, ScanFiles files) {
        Map<String, Source> found = new LinkedHashMap<>();
        for (Path root : defaultRoots(env)) {
            if (!files.isDirectory(root)) {
                continue;
            }
            for (Path instances : instanceDirs(root, files)) {
                fromInstances(instances, files).forEach(source -> found.putIfAbsent(source.key(), source));
            }
        }
        return List.copyOf(found.values());
    }

    public List<Source> fromInstances(Path instances, ScanFiles files) {
        Map<String, Source> found = new LinkedHashMap<>();
        for (Path instance : LocatorKit.childDirs(instances, files)) {
            if (!isInstance(instance, files)) {
                continue;
            }
            String label = instance.getFileName().toString();
            for (String gameDir : GAME_DIRS) {
                LocatorKit.gameDir(this, instance.resolve(gameDir), label, files)
                        .forEach(source -> found.putIfAbsent(source.key(), source));
            }
        }
        return List.copyOf(found.values());
    }

    public static MultiMcLocator forRoot(Path root, ScanFiles files) {
        Set<String> present = files.list(root).stream().filter(entry -> !entry.directory())
                .map(ScanFiles.Entry::name).collect(Collectors.toSet());
        MultiMcLocator chosen = null;
        for (MultiMcLocator locator : family()) {
            if (present.contains(locator.cfgNames.get(0))
                    && (chosen == null || locator.cfgNames.size() > chosen.cfgNames.size())) {
                chosen = locator;
            }
        }
        return chosen == null ? family().get(0) : chosen;
    }

    private boolean isInstance(Path instance, ScanFiles files) {
        return files.list(instance).stream().anyMatch(entry -> !entry.directory() && entry.name().equals("instance.cfg"));
    }

    private List<Path> instanceDirs(Path root, ScanFiles files) {
        Map<String, String> keys = Map.of();
        Set<String> present = files.list(root).stream().filter(entry -> !entry.directory())
                .map(ScanFiles.Entry::name).collect(Collectors.toSet());
        for (String cfg : cfgNames) {
            if (present.contains(cfg)) {
                keys = files.pointerKeys(root.resolve(cfg), KEYS);
                break;
            }
        }
        List<Path> out = new ArrayList<>();
        out.add(root.resolve("instances"));
        LocatorKit.folder(keys.get(INSTANCE_DIR), root).filter(dir -> !out.contains(dir)).ifPresent(out::add);
        for (String value : additional(keys.get(ADDITIONAL_DIRS))) {
            LocatorKit.folder(value, root).filter(dir -> !out.contains(dir)).ifPresent(out::add);
        }
        return out;
    }

    private static List<String> additional(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        String trimmed = value.trim();
        List<String> out = new ArrayList<>();
        if (trimmed.startsWith("[")) {
            try {
                for (JsonElement element : new Gson().fromJson(trimmed, JsonArray.class)) {
                    if (element.isJsonPrimitive()) {
                        out.add(element.getAsString());
                    }
                }
            } catch (RuntimeException e) {
                return List.of();
            }
            return out;
        }
        for (String part : trimmed.split(",\\s*")) {
            if (!part.isBlank()) {
                out.add(part.trim());
            }
        }
        return out;
    }
}
