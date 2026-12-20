package com.wrapped.scan.locators;

import static com.wrapped.scan.locators.LocatorTests.env;
import static com.wrapped.scan.locators.LocatorTests.find;
import static com.wrapped.scan.locators.LocatorTests.labels;
import static com.wrapped.scan.locators.LocatorTests.logDirs;
import static com.wrapped.scan.locators.LocatorTests.roaming;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wrapped.scan.Env;
import com.wrapped.scan.Source;
import com.wrapped.scan.Tree;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AtLauncherLocatorTest {
    private final AtLauncherLocator locator = new AtLauncherLocator();

    @Test
    void nameAndTier() {
        assertEquals("ATLauncher", locator.name());
        assertFalse(locator.bestEffort());
    }

    @Test
    void windowsSetupRoot(@TempDir Path home) {
        Tree.at(home).file("AppData/Roaming/ATLauncher/instances/Pack/instance.json", "{}")
                .dir("AppData/Roaming/ATLauncher/instances/Pack/logs");
        Env env = env(Env.Os.WINDOWS, home);
        assertEquals(List.of(roaming(home).resolve("ATLauncher")), locator.defaultRoots(env));
        List<Source> sources = find(locator, env);
        Path pack = roaming(home).resolve("ATLauncher").resolve("instances").resolve("Pack");
        assertEquals(List.of(pack.resolve("logs")), logDirs(sources));
        assertEquals(Optional.of(pack), sources.get(0).gameDir());
        assertEquals("ATLauncher", sources.get(0).launcher());
    }

    @Test
    void macRoot(@TempDir Path home) {
        assertEquals(List.of(Path.of("/Applications/ATLauncher.app/Contents/Java")),
                locator.defaultRoots(env(Env.Os.MAC, home)));
    }

    @Test
    void linuxRootsIncludeFlatpak(@TempDir Path home) {
        Env env = env(Env.Os.LINUX, home);
        assertEquals(List.of(home.resolve(".local/share/atlauncher"),
                home.resolve(".var/app/com.atlauncher.ATLauncher/data")), locator.defaultRoots(env));
        Tree.at(home).file(".local/share/atlauncher/instances/A/instance.json", "{}")
                .dir(".local/share/atlauncher/instances/A/logs")
                .file(".var/app/com.atlauncher.ATLauncher/data/instances/B/instance.json", "{}")
                .dir(".var/app/com.atlauncher.ATLauncher/data/instances/B/logs");
        assertEquals(List.of("A", "B"), labels(find(locator, env)));
    }

    @Test
    void foldersWithoutTheMarkerAndTheOwnLogsAreIgnored(@TempDir Path home) {
        Tree.at(home).dir(".local/share/atlauncher/instances/NoMarker/logs")
                .log(".local/share/atlauncher/logs", "atlauncher.log", "x")
                .file(".local/share/atlauncher/instances/Real/instance.json", "{}")
                .log(".local/share/atlauncher/instances/Real/logs", "launcher_log.txt", "x");
        assertEquals(List.of(home.resolve(".local/share/atlauncher/instances/Real/logs")),
                logDirs(find(locator, env(Env.Os.LINUX, home))));
    }

    @Test
    void missingRootGivesNothing(@TempDir Path home) {
        for (Env.Os os : Env.Os.values()) {
            assertTrue(find(locator, env(os, home)).isEmpty());
        }
    }
}
