package com.wrapped.scan.locators;

import com.wrapped.scan.Env;
import com.wrapped.scan.Locator;
import com.wrapped.scan.ScanFiles;
import com.wrapped.scan.Source;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

final class LocatorTests {
    private LocatorTests() {
    }

    static Env env(Env.Os os, Path home) {
        return new Env(os, home, Map.of(), home, home, Optional.empty());
    }

    static List<Source> find(Locator locator, Env env) {
        return locator.find(env, new ScanFiles(env));
    }

    static List<Path> logDirs(List<Source> sources) {
        return sources.stream().map(Source::logDir).toList();
    }

    static List<String> labels(List<Source> sources) {
        return sources.stream().map(Source::label).toList();
    }

    static Path roaming(Path home) {
        return home.resolve("AppData").resolve("Roaming");
    }
}
