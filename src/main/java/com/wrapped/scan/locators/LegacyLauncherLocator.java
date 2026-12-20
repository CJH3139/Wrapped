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
import java.util.Optional;
import java.util.Set;

public final class LegacyLauncherLocator implements Locator {
    private static final String GAME_DIR = "minecraft.gamedir";

    @Override
    public String name() {
        return "Legacy Launcher";
    }

    @Override
    public List<Path> defaultRoots(Env env) {
        return switch (env.os()) {
            case WINDOWS -> List.of(env.appData().resolve(".tlauncher"));
            case MAC -> List.of(LocatorKit.appSupport(env).resolve("tlauncher"));
            case LINUX -> List.of(env.home().resolve(".tlauncher"));
        };
    }

    @Override
    public List<Source> find(Env env, ScanFiles files) {
        Map<String, Source> found = new LinkedHashMap<>();
        for (Path root : defaultRoots(env)) {
            if (!files.isDirectory(root)) {
                continue;
            }
            List<Path> gameDirs = new ArrayList<>();
            gameDirs.add(LocatorKit.minecraftDir(env));
            if (env.os() == Env.Os.WINDOWS) {
                gameDirs.add(root.resolve("legacy").resolve("Minecraft").resolve("game"));
            }
            LocatorKit.folder(files.pointerProperties(root.resolve("legacy.properties"), Set.of(GAME_DIR)).get(GAME_DIR),
                    root)
                    .ifPresent(gameDirs::add);
            for (Path gameDir : gameDirs) {
                LocatorKit.minecraftShaped(this, gameDir, files).forEach(source -> found.putIfAbsent(source.key(), source));
                for (Path home : LocatorKit.childDirs(gameDir.resolve("home"), files)) {
                    LocatorKit.logs(this, home.resolve("logs"), Optional.of(home), home.getFileName().toString(), files)
                            .forEach(source -> found.putIfAbsent(source.key(), source));
                }
            }
        }
        return List.copyOf(found.values());
    }
}
