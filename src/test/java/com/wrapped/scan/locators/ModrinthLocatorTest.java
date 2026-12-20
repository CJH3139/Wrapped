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

class ModrinthLocatorTest {
    private final ModrinthLocator locator = new ModrinthLocator();

    @Test
    void nameAndTier() {
        assertEquals("Modrinth App", locator.name());
        assertFalse(locator.bestEffort());
    }

    @Test
    void windowsDefaultTree(@TempDir Path home) {
        Tree.at(home).dir("AppData/Roaming/ModrinthApp/profiles/Fabulous/logs");
        Env env = env(Env.Os.WINDOWS, home);
        assertEquals(List.of(roaming(home).resolve("ModrinthApp"), roaming(home).resolve("com.modrinth.theseus")),
                locator.defaultRoots(env));
        List<Source> sources = find(locator, env);
        Path profile = roaming(home).resolve("ModrinthApp").resolve("profiles").resolve("Fabulous");
        assertEquals(List.of(profile.resolve("logs")), logDirs(sources));
        assertEquals(Optional.of(profile), sources.get(0).gameDir());
        assertEquals("Fabulous", sources.get(0).label());
        assertEquals("Modrinth App", sources.get(0).launcher());
    }

    @Test
    void macDefaultTree(@TempDir Path home) {
        Tree.at(home).dir("Library/Application Support/ModrinthApp/profiles/P/logs");
        Env env = env(Env.Os.MAC, home);
        Path support = home.resolve("Library").resolve("Application Support");
        assertEquals(List.of(support.resolve("ModrinthApp"), support.resolve("com.modrinth.theseus")),
                locator.defaultRoots(env));
        assertEquals(List.of("P"), labels(find(locator, env)));
    }

    @Test
    void linuxDefaultTreeIncludesFlatpakAndOldRoot(@TempDir Path home) {
        Env env = env(Env.Os.LINUX, home);
        assertEquals(List.of(home.resolve(".local/share/ModrinthApp"),
                home.resolve(".var/app/com.modrinth.ModrinthApp/data/ModrinthApp"),
                home.resolve(".config/com.modrinth.theseus")), locator.defaultRoots(env));
        Tree.at(home).dir(".local/share/ModrinthApp/profiles/N/logs")
                .dir(".var/app/com.modrinth.ModrinthApp/data/ModrinthApp/profiles/F/logs")
                .dir(".config/com.modrinth.theseus/profiles/Old/logs");
        assertEquals(List.of("N", "F", "Old"), labels(find(locator, env)));
    }

    @Test
    void launcherLogAndDatabaseBesideTheProfilesChangeNothing(@TempDir Path home) {
        Tree.at(home).dir(".local/share/ModrinthApp/profiles/A/logs")
                .log(".local/share/ModrinthApp/profiles/A/logs", "launcher_log.txt", "x")
                .log(".local/share/ModrinthApp/launcher_logs", "launcher_log.txt", "x")
                .file(".local/share/ModrinthApp/app" + ".db", "x")
                .file(".local/share/ModrinthApp/profiles/stray.txt", "x");
        List<Source> sources = find(locator, env(Env.Os.LINUX, home));
        assertEquals(List.of(home.resolve(".local/share/ModrinthApp/profiles/A/logs")), logDirs(sources));
    }

    @Test
    void profileWithoutLogsIsIgnored(@TempDir Path home) {
        Tree.at(home).dir(".local/share/ModrinthApp/profiles/NoLogs/saves")
                .dir(".local/share/ModrinthApp/profiles/Real/logs");
        assertEquals(List.of("Real"), labels(find(locator, env(Env.Os.LINUX, home))));
    }

    @Test
    void missingRootGivesNothing(@TempDir Path home) {
        for (Env.Os os : Env.Os.values()) {
            assertTrue(find(locator, env(os, home)).isEmpty());
        }
    }
}
