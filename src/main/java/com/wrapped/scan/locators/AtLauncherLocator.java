package com.wrapped.scan.locators;

import com.wrapped.scan.Env;
import com.wrapped.scan.Locator;
import com.wrapped.scan.LocatorKit;
import com.wrapped.scan.ScanFiles;
import com.wrapped.scan.Source;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class AtLauncherLocator implements Locator {
    @Override
    public String name() {
        return "ATLauncher";
    }

    @Override
    public List<Path> defaultRoots(Env env) {
        List<Path> roots = new ArrayList<>();
        switch (env.os()) {
            case WINDOWS -> roots.add(env.appData().resolve("ATLauncher"));
            case MAC -> roots.add(Path.of("/Applications", "ATLauncher.app", "Contents", "Java"));
            case LINUX -> {
                roots.add(env.dataHome().resolve("atlauncher"));
                for (Path flatpak : env.flatpak("com.atlauncher.ATLauncher")) {
                    roots.add(flatpak.resolve("data"));
                }
            }
        }
        return roots;
    }

    @Override
    public List<Source> find(Env env, ScanFiles files) {
        return fromRoots(defaultRoots(env), files);
    }

    public List<Source> fromRoots(List<Path> roots, ScanFiles files) {
        List<Path> instances = roots.stream().map(root -> root.resolve("instances")).toList();
        return LocatorKit.instances(this, instances, List.of("instance.json"), null, files);
    }
}
