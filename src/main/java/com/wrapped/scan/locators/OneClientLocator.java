package com.wrapped.scan.locators;

import com.wrapped.scan.Env;
import com.wrapped.scan.Locator;
import com.wrapped.scan.LocatorKit;
import com.wrapped.scan.ScanFiles;
import com.wrapped.scan.Source;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public final class OneClientLocator implements Locator {
    private static final String MARKER = ".instance.json";

    @Override
    public String name() {
        return "OneClient";
    }

    @Override
    public List<Path> defaultRoots(Env env) {
        return switch (env.os()) {
            case WINDOWS -> List.of(env.appData().resolve("Polyfrost").resolve("OneClient"),
                    env.localAppData().resolve("Polyfrost").resolve("OneClient").resolve("data"));
            case MAC -> List.of(LocatorKit.appSupport(env).resolve("Polyfrost").resolve("OneClient"),
                    LocatorKit.appSupport(env).resolve("org.Polyfrost.OneClient"));
            case LINUX -> List.of(env.dataHome().resolve("Polyfrost").resolve("OneClient"),
                    env.dataHome().resolve("oneclient"));
        };
    }

    @Override
    public List<Source> find(Env env, ScanFiles files) {
        return fromRoots(defaultRoots(env), files);
    }

    public List<Source> fromRoots(List<Path> roots, ScanFiles files) {
        Map<String, Source> found = new LinkedHashMap<>();
        for (Path root : roots) {
            if (!files.isDirectory(root)) {
                continue;
            }
            Set<Path> dataDirs = new LinkedHashSet<>();
            dataDirs.add(root);
            dataDirs.addAll(LocatorKit.jsonFolders(files, root.resolve("settings.json"), "data_dir", root));
            for (Path dataDir : dataDirs) {
                collect(found, dataDir, files);
            }
        }
        return List.copyOf(found.values());
    }

    private void collect(Map<String, Source> found, Path dataDir, ScanFiles files) {
        Path shared = dataDir.resolve(".minecraft");
        Optional<Path> gameDir = Optional.of(shared);
        LocatorKit.logs(this, shared.resolve("logs"), gameDir, ".minecraft", files)
                .forEach(source -> found.putIfAbsent(source.key(), source));
        for (Path cluster : LocatorKit.childDirs(dataDir.resolve("clusters"), files)) {
            if (!hasMarker(cluster, files)) {
                continue;
            }
            LocatorKit.logs(this, cluster.resolve("logs"), gameDir, cluster.getFileName().toString(), files)
                    .forEach(source -> found.putIfAbsent(source.key(), source));
        }
    }

    private static boolean hasMarker(Path cluster, ScanFiles files) {
        return files.list(cluster).stream().anyMatch(entry -> !entry.directory() && entry.name().equals(MARKER));
    }
}
