package com.wrapped.scan.locators;

import com.wrapped.scan.Env;
import com.wrapped.scan.Locator;
import com.wrapped.scan.LocatorKit;
import com.wrapped.scan.ScanFiles;
import com.wrapped.scan.Source;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class XmclLocator implements Locator {
    private static final String ROOT_FILE = "root";

    @Override
    public String name() {
        return "X Minecraft Launcher";
    }

    private static List<Path> appFolders(Env env) {
        List<Path> out = new ArrayList<>();
        switch (env.os()) {
            case WINDOWS -> out.add(env.appData().resolve("xmcl"));
            case MAC -> out.add(LocatorKit.appSupport(env).resolve("xmcl"));
            case LINUX -> {
                out.add(env.configHome().resolve("xmcl"));
                for (Path flatpak : env.flatpak("app.xmcl.voxelum")) {
                    out.add(flatpak.resolve("config").resolve("xmcl"));
                }
            }
        }
        return out;
    }

    @Override
    public List<Path> defaultRoots(Env env) {
        List<Path> roots = appFolders(env);
        roots.add(env.home().resolve(".minecraftx"));
        return roots;
    }

    @Override
    public List<Source> find(Env env, ScanFiles files) {
        List<Path> instances = new ArrayList<>();
        for (Path app : appFolders(env)) {
            LocatorKit.lineFolder(files, app.resolve(ROOT_FILE), app).ifPresent(root -> instances.add(root.resolve("instances")));
        }
        instances.add(env.home().resolve(".minecraftx").resolve("instances"));
        return LocatorKit.instances(this, instances, List.of("instance.json"), null, files);
    }
}
