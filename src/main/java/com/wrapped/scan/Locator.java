package com.wrapped.scan;

import java.nio.file.Path;
import java.util.List;

public interface Locator {
    String name();

    default boolean bestEffort() {
        return false;
    }

    List<Path> defaultRoots(Env env);

    List<Source> find(Env env, ScanFiles files);
}
