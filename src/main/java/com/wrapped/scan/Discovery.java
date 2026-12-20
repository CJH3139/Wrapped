package com.wrapped.scan;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

public final class Discovery {
    private static final System.Logger LOGGER = System.getLogger("wrapped");
    private static final String ADDED = "Added folder";
    private static final Locator ADDED_OWNER = new Locator() {
        @Override
        public String name() {
            return ADDED;
        }

        @Override
        public List<Path> defaultRoots(Env env) {
            return List.of();
        }

        @Override
        public List<Source> find(Env env, ScanFiles files) {
            return List.of();
        }
    };

    private final Env env;
    private final ScanFiles files;
    private final List<Locator> locators;
    private final Set<String> warned = ConcurrentHashMap.newKeySet();

    public Discovery(Env env, ScanFiles files, List<Locator> locators) {
        this.env = env;
        this.files = files;
        this.locators = List.copyOf(locators);
    }

    public List<String> launchersPresent() {
        if (env.sandboxed()) {
            return List.of();
        }
        Path own = env.gameDir().toAbsolutePath().normalize();
        Set<String> names = new LinkedHashSet<>();
        Set<Path> counted = new HashSet<>();
        for (Locator locator : locators) {
            List<Path> roots = guarded(locator.name(), () -> locator.defaultRoots(env));
            for (Path root : roots) {
                Path normal = root.toAbsolutePath().normalize();
                if (normal.equals(own) || counted.contains(normal) || !files.isDirectory(root)) {
                    continue;
                }
                counted.add(normal);
                names.add(locator.name());
            }
        }
        return List.copyOf(names);
    }

    public List<Source> run(List<Path> added) {
        Map<String, Source> found = new LinkedHashMap<>();
        if (!env.sandboxed()) {
            merge(found, guarded("running game", () -> RunningGame.find(env, files)));
            for (Locator locator : locators) {
                merge(found, guarded(locator.name(), () -> locator.find(env, files)));
            }
        }
        for (Path folder : added) {
            addedFolder(folder, files).ifPresent(sources -> merge(found, sources));
        }
        return List.copyOf(found.values());
    }

    public static Optional<List<Source>> addedFolder(Path folder, ScanFiles files) {
        if (files.isDirectory(folder.resolve("logs"))) {
            return Optional.of(LocatorKit.minecraftShaped(ADDED_OWNER, folder, files));
        }
        boolean logs = files.list(folder).stream().anyMatch(entry -> !entry.directory() && files.isLogName(entry.name()));
        if (!logs) {
            return Optional.empty();
        }
        return Optional.of(List.of(new Source(ADDED, false, folder, Optional.empty(), LocatorKit.label(folder, ADDED))));
    }

    private <T> List<T> guarded(String name, Supplier<List<T>> work) {
        try {
            List<T> result = work.get();
            return result == null ? List.of() : new ArrayList<>(result);
        } catch (RuntimeException e) {
            if (warned.add(name)) {
                LOGGER.log(System.Logger.Level.WARNING, "Instance scan skipped " + name + ": " + e);
            }
            return List.of();
        }
    }

    private static void merge(Map<String, Source> found, List<Source> sources) {
        for (Source source : sources) {
            String key = source.key();
            Source kept = found.get(key);
            if (kept == null) {
                found.put(key, source);
            } else if (kept.gameDir().isEmpty() && source.gameDir().isPresent()) {
                found.put(key, new Source(kept.launcher(), kept.bestEffort(), kept.logDir(), source.gameDir(), kept.label()));
            }
        }
    }
}
