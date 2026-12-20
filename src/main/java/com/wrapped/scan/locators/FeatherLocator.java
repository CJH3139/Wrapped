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
import java.util.Set;

public final class FeatherLocator implements Locator {
    @Override
    public String name() {
        return "Feather Client";
    }

    @Override
    public List<Path> defaultRoots(Env env) {
        return List.of(switch (env.os()) {
            case WINDOWS -> env.appData().resolve(".feather");
            case MAC -> LocatorKit.appSupport(env).resolve("feather");
            case LINUX -> env.home().resolve(".feather");
        });
    }

    @Override
    public List<Source> find(Env env, ScanFiles files) {
        Map<String, Source> found = new LinkedHashMap<>();
        for (Path root : defaultRoots(env)) {
            if (!files.isDirectory(root)) {
                continue;
            }
            Set<Path> gameDirs = new LinkedHashSet<>();
            gameDirs.add(LocatorKit.minecraftDir(env));
            gameDirs.addAll(LocatorKit.jsonFolders(files, root.resolve("settings.json"), "mcPath", root));
            for (Path gameDir : gameDirs) {
                LocatorKit.gameDir(this, gameDir, LocatorKit.label(gameDir, name()), files)
                        .forEach(source -> found.putIfAbsent(source.key(), source));
            }
        }
        return List.copyOf(found.values());
    }
}
