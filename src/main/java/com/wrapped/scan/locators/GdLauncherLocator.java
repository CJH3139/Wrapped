package com.wrapped.scan.locators;

import com.wrapped.scan.Env;
import com.wrapped.scan.Locator;
import com.wrapped.scan.LocatorKit;
import com.wrapped.scan.ScanFiles;
import com.wrapped.scan.Source;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class GdLauncherLocator implements Locator {
    @Override
    public String name() {
        return "GDLauncher";
    }

    @Override
    public List<Path> defaultRoots(Env env) {
        return List.of(carbonRoot(env), legacyRoot(env));
    }

    private static Path carbonRoot(Env env) {
        return switch (env.os()) {
            case WINDOWS -> env.appData().resolve("gdlauncher_carbon");
            case MAC -> LocatorKit.appSupport(env).resolve("gdlauncher_carbon");
            case LINUX -> env.dataHome().resolve("gdlauncher_carbon");
        };
    }

    private static Path legacyRoot(Env env) {
        return switch (env.os()) {
            case WINDOWS -> env.appData().resolve("gdlauncher_next");
            case MAC -> LocatorKit.appSupport(env).resolve("gdlauncher_next");
            case LINUX -> env.configHome().resolve("gdlauncher_next");
        };
    }

    @Override
    public List<Source> find(Env env, ScanFiles files) {
        Path carbon = carbonRoot(env);
        List<Path> carbonData = new ArrayList<>(List.of(carbon.resolve("data")));
        LocatorKit.lineFolder(files, carbon.resolve("runtime_path_override"), carbon).ifPresent(carbonData::add);
        Path legacy = legacyRoot(env);
        List<Path> legacyData = new ArrayList<>(List.of(legacy));
        LocatorKit.lineFolder(files, legacy.resolve("override.data"), legacy).ifPresent(legacyData::add);
        Map<String, Source> found = new LinkedHashMap<>();
        LocatorKit.instances(this, carbonData.stream().map(dir -> dir.resolve("instances")).toList(),
                List.of("instance.json"), "instance", files).forEach(source -> found.putIfAbsent(source.key(), source));
        LocatorKit.instances(this, legacyData.stream().map(dir -> dir.resolve("instances")).toList(),
                List.of("config.json"), null, files).forEach(source -> found.putIfAbsent(source.key(), source));
        return List.copyOf(found.values());
    }
}
