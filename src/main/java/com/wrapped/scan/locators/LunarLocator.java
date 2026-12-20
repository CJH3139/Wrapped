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

public final class LunarLocator implements Locator {
    private static final String HOME = ".lunarclient";
    private static final String GAME_DIRECTORY = "settings.gameDirectory";

    @Override
    public String name() {
        return "Lunar Client";
    }

    @Override
    public List<Path> defaultRoots(Env env) {
        return List.of(env.home().resolve(HOME));
    }

    @Override
    public List<Source> find(Env env, ScanFiles files) {
        Map<String, Source> found = new LinkedHashMap<>();
        for (Path root : defaultRoots(env)) {
            if (!files.isDirectory(root)) {
                continue;
            }
            for (Path profile : LocatorKit.childDirs(root.resolve("profiles"), files)) {
                add(found, profile.resolve("logs"), profile.getFileName().toString(), files);
            }
            Path offline = root.resolve("offline");
            for (Path version : LocatorKit.childDirs(offline, files)) {
                add(found, version.resolve("logs"), "offline/" + version.getFileName(), files);
            }
            for (Path version : LocatorKit.childDirs(offline.resolve("files"), files)) {
                add(found, version.resolve("logs"), "offline/files/" + version.getFileName(), files);
            }
            for (Path folder : LocatorKit.jsonFolders(files, root.resolve("settings").resolve("launcher.json"),
                    GAME_DIRECTORY, root)) {
                LocatorKit.gameDir(this, folder, LocatorKit.label(folder, name()), files)
                        .forEach(source -> found.putIfAbsent(source.key(), source));
            }
        }
        return List.copyOf(found.values());
    }

    private void add(Map<String, Source> found, Path logDir, String label, ScanFiles files) {
        LocatorKit.logs(this, logDir, Optional.empty(), label, files)
                .forEach(source -> found.putIfAbsent(source.key(), source));
    }
}
