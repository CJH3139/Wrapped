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
import java.util.Set;

public final class PclCeLocator implements Locator {
    private static final String FOLDERS = "LaunchFolders";
    private static final String NESTED_FOLDERS = "*.LaunchFolders";

    @Override
    public String name() {
        return "PCL CE";
    }

    @Override
    public List<Path> defaultRoots(Env env) {
        return switch (env.os()) {
            case WINDOWS -> List.of(env.appData().resolve("PCLCE"));
            case MAC -> List.of();
            case LINUX -> List.of(env.configHome().resolve("pcl-ce"));
        };
    }

    @Override
    public List<Source> find(Env env, ScanFiles files) {
        Map<String, Source> found = new LinkedHashMap<>();
        for (Path root : defaultRoots(env)) {
            if (!files.isDirectory(root)) {
                continue;
            }
            Map<String, List<String>> values = files.pointerJson(root.resolve("config.v1.json"),
                    Set.of(FOLDERS, NESTED_FOLDERS));
            for (String key : List.of(FOLDERS, NESTED_FOLDERS)) {
                for (String list : values.getOrDefault(key, List.of())) {
                    for (String entry : list.split("\\|")) {
                        folder(entry, root).ifPresent(folder -> LocatorKit.minecraftShaped(this, folder, files)
                                .forEach(source -> found.putIfAbsent(source.key(), source)));
                    }
                }
            }
        }
        return List.copyOf(found.values());
    }

    private static Optional<Path> folder(String entry, Path root) {
        int split = entry.indexOf('>');
        String value = split < 0 ? entry : entry.substring(split + 1);
        if (value.trim().startsWith("$")) {
            return Optional.empty();
        }
        return LocatorKit.folder(value, root);
    }
}
