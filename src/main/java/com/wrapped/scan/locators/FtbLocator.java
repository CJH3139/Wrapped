package com.wrapped.scan.locators;

import com.wrapped.scan.Env;
import com.wrapped.scan.Locator;
import com.wrapped.scan.LocatorKit;
import com.wrapped.scan.ScanFiles;
import com.wrapped.scan.Source;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public final class FtbLocator implements Locator {
    private static final String HOME = ".ftba";

    @Override
    public String name() {
        return "FTB App";
    }

    @Override
    public List<Path> defaultRoots(Env env) {
        Set<Path> roots = new LinkedHashSet<>();
        switch (env.os()) {
            case WINDOWS -> {
                roots.add(env.localAppData().resolve(HOME));
                roots.add(env.home().resolve(HOME));
                roots.add(env.appData().resolve(HOME));
            }
            case MAC -> roots.add(LocatorKit.appSupport(env).resolve(HOME));
            case LINUX -> roots.add(env.home().resolve(HOME));
        }
        return new ArrayList<>(roots);
    }

    @Override
    public List<Source> find(Env env, ScanFiles files) {
        List<Path> instances = new ArrayList<>();
        for (Path root : defaultRoots(env)) {
            instances.add(root.resolve("instances"));
            for (String settings : List.of("storage", "bin")) {
                instances.addAll(LocatorKit.jsonFolders(files, root.resolve(settings).resolve("settings.json"),
                        "instanceLocation", root));
            }
        }
        return LocatorKit.instances(this, instances, List.of("instance.json", "instance.json.bak"), null, files);
    }
}
