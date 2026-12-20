package com.wrapped.scan.locators;

import com.wrapped.scan.Env;
import com.wrapped.scan.Locator;
import com.wrapped.scan.LocatorKit;
import com.wrapped.scan.ScanFiles;
import com.wrapped.scan.Source;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class TechnicLocator implements Locator {
    @Override
    public String name() {
        return "Technic Launcher";
    }

    @Override
    public List<Path> defaultRoots(Env env) {
        return List.of(switch (env.os()) {
            case WINDOWS -> env.appData().resolve(".technic");
            case MAC -> LocatorKit.appSupport(env).resolve("technic");
            case LINUX -> env.home().resolve(".technic");
        });
    }

    @Override
    public List<Source> find(Env env, ScanFiles files) {
        List<Path> packs = new ArrayList<>();
        for (Path root : defaultRoots(env)) {
            packs.add(root.resolve("modpacks"));
            for (Path directory : LocatorKit.jsonFolders(files, root.resolve("settings.json"), "directory", root)) {
                packs.add(directory.resolve("modpacks"));
            }
        }
        return LocatorKit.instances(this, packs, List.of(), null, files);
    }
}
