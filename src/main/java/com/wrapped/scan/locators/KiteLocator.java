package com.wrapped.scan.locators;

import com.wrapped.scan.Env;
import com.wrapped.scan.Locator;
import com.wrapped.scan.LocatorKit;
import com.wrapped.scan.ScanFiles;
import com.wrapped.scan.Source;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class KiteLocator implements Locator {
    @Override
    public String name() {
        return "Kite Client";
    }

    @Override
    public List<Path> defaultRoots(Env env) {
        return env.os() == Env.Os.WINDOWS ? List.of(env.appData().resolve(".kiteclient")) : List.of();
    }

    @Override
    public List<Source> find(Env env, ScanFiles files) {
        List<Source> out = new ArrayList<>();
        for (Path root : defaultRoots(env)) {
            out.addAll(LocatorKit.logs(this, root.resolve("logs"), Optional.empty(), LocatorKit.label(root, name()), files));
            for (Path profile : LocatorKit.childDirs(root.resolve("profiles"), files)) {
                out.addAll(LocatorKit.logs(this, profile.resolve("logs"), Optional.empty(),
                        profile.getFileName().toString(), files));
            }
        }
        return List.copyOf(out);
    }
}
