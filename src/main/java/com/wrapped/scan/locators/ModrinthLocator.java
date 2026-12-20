package com.wrapped.scan.locators;

import com.wrapped.scan.Env;
import com.wrapped.scan.Locator;
import com.wrapped.scan.LocatorKit;
import com.wrapped.scan.ScanFiles;
import com.wrapped.scan.Source;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class ModrinthLocator implements Locator {
    private static final String APP = "ModrinthApp";
    private static final String OLD = "com.modrinth.theseus";

    @Override
    public String name() {
        return "Modrinth App";
    }

    @Override
    public List<Path> defaultRoots(Env env) {
        List<Path> roots = new ArrayList<>();
        switch (env.os()) {
            case WINDOWS -> {
                roots.add(env.appData().resolve(APP));
                roots.add(env.appData().resolve(OLD));
            }
            case MAC -> {
                roots.add(LocatorKit.appSupport(env).resolve(APP));
                roots.add(LocatorKit.appSupport(env).resolve(OLD));
            }
            case LINUX -> {
                roots.add(env.dataHome().resolve(APP));
                for (Path flatpak : env.flatpak("com.modrinth.ModrinthApp")) {
                    roots.add(flatpak.resolve("data").resolve(APP));
                }
                roots.add(env.configHome().resolve(OLD));
            }
        }
        return roots;
    }

    @Override
    public List<Source> find(Env env, ScanFiles files) {
        return fromRoots(defaultRoots(env), files);
    }

    public List<Source> fromRoots(List<Path> roots, ScanFiles files) {
        List<Path> profiles = roots.stream().map(root -> root.resolve("profiles")).toList();
        return LocatorKit.instances(this, profiles, List.of(), null, files);
    }
}
