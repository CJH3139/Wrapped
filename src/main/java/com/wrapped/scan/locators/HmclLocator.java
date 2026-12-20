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

public final class HmclLocator implements Locator {
    private static final String PATH = "directories.*.path";

    @Override
    public String name() {
        return "HMCL";
    }

    @Override
    public List<Path> defaultRoots(Env env) {
        return switch (env.os()) {
            case WINDOWS -> List.of(env.appData().resolve(".hmcl"));
            case MAC -> List.of(LocatorKit.appSupport(env).resolve("hmcl"));
            case LINUX -> List.of(env.dataHome().resolve("hmcl"));
        };
    }

    @Override
    public List<Source> find(Env env, ScanFiles files) {
        Map<String, Source> found = new LinkedHashMap<>();
        for (Path root : defaultRoots(env)) {
            if (!files.isDirectory(root)) {
                continue;
            }
            List<Path> folders = new ArrayList<>();
            folders.add(LocatorKit.minecraftDir(env));
            folders.addAll(LocatorKit.jsonFolders(files, root.resolve("config").resolve("user-game-directories.json"),
                    PATH, root));
            for (Path folder : folders) {
                LocatorKit.minecraftShaped(this, folder, files).forEach(source -> found.putIfAbsent(source.key(), source));
            }
        }
        return List.copyOf(found.values());
    }
}
