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
import java.util.Optional;

public final class LabyModLocator implements Locator {
    private static final String GAME_DIRECTORY = "instances.*.gameDirectory";

    @Override
    public String name() {
        return "LabyMod";
    }

    @Override
    public boolean bestEffort() {
        return true;
    }

    @Override
    public List<Path> defaultRoots(Env env) {
        return switch (env.os()) {
            case WINDOWS -> List.of(env.appData().resolve("LabyMod"));
            case MAC -> List.of(LocatorKit.appSupport(env).resolve("LabyMod"));
            case LINUX -> List.of(env.dataHome().resolve("LabyMod"), env.configHome().resolve("LabyMod"));
        };
    }

    @Override
    public List<Source> find(Env env, ScanFiles files) {
        Map<String, Source> found = new LinkedHashMap<>();
        for (Path root : defaultRoots(env)) {
            if (!files.isDirectory(root)) {
                continue;
            }
            Map<Path, String> gameDirs = new LinkedHashMap<>();
            Path vanilla = LocatorKit.minecraftDir(env);
            gameDirs.put(vanilla, LocatorKit.label(vanilla, name()));
            for (Path folder : LocatorKit.jsonFolders(files, root.resolve("instances.json"), GAME_DIRECTORY, root)) {
                gameDirs.putIfAbsent(folder, LocatorKit.label(folder, name()));
            }
            for (Path instance : LocatorKit.childDirs(root.resolve("instances"), files)) {
                gameDirs.putIfAbsent(instance.resolve("game"), instance.getFileName().toString());
            }
            gameDirs.forEach((gameDir, label) -> collect(found, gameDir, label, files));
        }
        return List.copyOf(found.values());
    }

    private void collect(Map<String, Source> found, Path gameDir, String label, ScanFiles files) {
        LocatorKit.gameDir(this, gameDir, label, files)
                .forEach(source -> found.putIfAbsent(source.key(), source));
        for (Path instance : LocatorKit.childDirs(gameDir.resolve("labymod-neo").resolve("instances"), files)) {
            LocatorKit.logs(this, instance.resolve("logs"), Optional.of(gameDir), instance.getFileName().toString(), files)
                    .forEach(source -> found.putIfAbsent(source.key(), source));
        }
    }
}
