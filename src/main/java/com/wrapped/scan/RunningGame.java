package com.wrapped.scan;

import com.wrapped.scan.locators.AtLauncherLocator;
import com.wrapped.scan.locators.ModrinthLocator;
import com.wrapped.scan.locators.MultiMcLocator;
import com.wrapped.scan.locators.OneClientLocator;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;

public final class RunningGame {
    public static final int WALK_UP = 4;

    private RunningGame() {
    }

    public static List<Source> find(Env env, ScanFiles files) {
        Map<String, Source> found = new LinkedHashMap<>();
        isolated(found, () -> env.var("INST_DIR").map(Path::normalize).map(Path::getParent)
                .map(instances -> multiMc(instances, files)).orElse(List.of()));
        Path from = env.gameDir().toAbsolutePath().normalize();
        Path dir = from.getParent();
        for (int level = 1; level <= WALK_UP && dir != null; level++) {
            atLevel(found, dir, from, files);
            from = dir;
            dir = dir.getParent();
        }
        return List.copyOf(found.values());
    }

    private static void atLevel(Map<String, Source> found, Path dir, Path from, ScanFiles files) {
        List<ScanFiles.Entry> entries;
        try {
            entries = files.list(dir);
        } catch (RuntimeException e) {
            return;
        }
        Set<String> folders = entries.stream().filter(ScanFiles.Entry::directory).map(ScanFiles.Entry::name)
                .collect(Collectors.toSet());
        boolean instanceCfg = entries.stream().anyMatch(entry -> !entry.directory() && entry.name().equals("instance.cfg"));
        String came = from.getFileName() == null ? "" : from.getFileName().toString();
        if (instanceCfg && dir.getParent() != null) {
            isolated(found, () -> multiMc(dir.getParent(), files));
        }
        if (came.equals("profiles") && folders.contains("meta")) {
            isolated(found, () -> new ModrinthLocator().fromRoots(List.of(dir), files));
        }
        if (folders.contains("clusters")) {
            isolated(found, () -> hasClusters(dir.resolve("clusters"), files)
                    ? new OneClientLocator().fromRoots(List.of(dir), files) : List.of());
        }
        if (came.equals("instances") && folders.contains("configs") && folders.contains("libraries")) {
            isolated(found, () -> new AtLauncherLocator().fromRoots(List.of(dir), files));
        }
    }

    private static void isolated(Map<String, Source> found, Supplier<List<Source>> branch) {
        List<Source> sources;
        try {
            sources = branch.get();
        } catch (RuntimeException e) {
            return;
        }
        add(found, sources);
    }

    private static boolean hasClusters(Path clusters, ScanFiles files) {
        for (Path cluster : LocatorKit.childDirs(clusters, files)) {
            if (files.list(cluster).stream().anyMatch(entry -> !entry.directory() && entry.name().equals(".instance.json"))) {
                return true;
            }
        }
        return false;
    }

    private static List<Source> multiMc(Path instances, ScanFiles files) {
        Path root = instances.getParent();
        MultiMcLocator locator = root == null ? MultiMcLocator.family().get(0) : MultiMcLocator.forRoot(root, files);
        return locator.fromInstances(instances, files);
    }

    private static void add(Map<String, Source> found, List<Source> sources) {
        sources.forEach(source -> found.putIfAbsent(source.key(), source));
    }
}
