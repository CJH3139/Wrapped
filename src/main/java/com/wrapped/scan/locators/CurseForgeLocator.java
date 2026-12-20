package com.wrapped.scan.locators;

import com.wrapped.scan.Env;
import com.wrapped.scan.Locator;
import com.wrapped.scan.LocatorKit;
import com.wrapped.scan.ScanFiles;
import com.wrapped.scan.Source;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class CurseForgeLocator implements Locator {
    @Override
    public String name() {
        return "CurseForge";
    }

    @Override
    public List<Path> defaultRoots(Env env) {
        List<Path> roots = new ArrayList<>();
        if (env.os() == Env.Os.WINDOWS) {
            roots.add(env.home().resolve("curseforge").resolve("minecraft"));
        }
        roots.add(env.home().resolve("Documents").resolve("curseforge").resolve("minecraft"));
        return roots;
    }

    @Override
    public List<Source> find(Env env, ScanFiles files) {
        List<Path> instances = defaultRoots(env).stream().map(root -> root.resolve("Instances")).toList();
        return LocatorKit.instances(this, instances, List.of("minecraftinstance.json"), null, files);
    }
}
