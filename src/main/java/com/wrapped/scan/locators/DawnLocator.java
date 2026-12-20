package com.wrapped.scan.locators;

import com.wrapped.scan.Env;
import com.wrapped.scan.Locator;
import com.wrapped.scan.LocatorKit;
import com.wrapped.scan.ScanFiles;
import com.wrapped.scan.Source;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class DawnLocator implements Locator {
    @Override
    public String name() {
        return "Dawn";
    }

    @Override
    public List<Path> defaultRoots(Env env) {
        return env.os() == Env.Os.WINDOWS ? List.of(env.appData().resolve(".dawn")) : List.of();
    }

    @Override
    public List<Source> find(Env env, ScanFiles files) {
        List<Path> roots = defaultRoots(env);
        List<Path> profiles = roots.stream().map(root -> root.resolve("profiles")).toList();
        Map<String, Source> found = new LinkedHashMap<>();
        LocatorKit.instances(this, profiles, List.of(), ".minecraft", files)
                .forEach(source -> found.putIfAbsent(source.key(), source));
        for (Path root : roots) {
            Path parent = root.getParent();
            if (parent == null || !files.isDirectory(root)) {
                continue;
            }
            for (String shared : List.of(".minecraft", "minecraft")) {
                Path gameDir = parent.resolve(shared);
                if (hasFeather(gameDir, files)) {
                    LocatorKit.gameDir(this, gameDir, shared, files)
                            .forEach(source -> found.putIfAbsent(source.key(), source));
                }
            }
        }
        return List.copyOf(found.values());
    }

    private static boolean hasFeather(Path gameDir, ScanFiles files) {
        return files.list(gameDir).stream().anyMatch(entry -> entry.directory() && entry.name().equals("feather"));
    }
}
