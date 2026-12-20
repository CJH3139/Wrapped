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

class DawnLocatorTest {
    private final DawnLocator locator = new DawnLocator();

    @Test
    void nameAndTier() {
        assertEquals("Dawn", locator.name());
        assertFalse(locator.bestEffort());
    }

    @Test
    void featherHistoryBesideTheDawnRootIsRead(@TempDir Path home) {
        Tree.at(home).dir("AppData/Roaming/.dawn/profiles/alpha/.minecraft/logs")
                .dir("AppData/Roaming/.minecraft/logs").dir("AppData/Roaming/.minecraft/feather")
                .dir("AppData/Roaming/minecraft/logs").dir("AppData/Roaming/minecraft/feather");
        List<Source> sources = find(locator, env(Env.Os.WINDOWS, home));
        Path roaming = roaming(home);
        assertEquals(List.of(roaming.resolve(".dawn/profiles/alpha/.minecraft/logs"), roaming.resolve(".minecraft/logs"),
                roaming.resolve("minecraft/logs")), logDirs(sources));
        assertEquals(Optional.of(roaming.resolve(".minecraft")), sources.get(1).gameDir());
        assertEquals(Optional.of(roaming.resolve("minecraft")), sources.get(2).gameDir());
    }

    @Test
    void sharedFolderWithoutFeatherFolderIsNotRead(@TempDir Path home) {
        Tree.at(home).dir("AppData/Roaming/.dawn/profiles/alpha/.minecraft/logs")
                .dir("AppData/Roaming/.minecraft/logs");
        assertEquals(List.of(roaming(home).resolve(".dawn/profiles/alpha/.minecraft/logs")),
                logDirs(find(locator, env(Env.Os.WINDOWS, home))));
    }

    @Test
    void featherAsARegularFileDoesNotCount(@TempDir Path home) {
        Tree.at(home).dir("AppData/Roaming/.dawn/profiles/alpha/.minecraft/logs")
                .dir("AppData/Roaming/.minecraft/logs").file("AppData/Roaming/.minecraft/feather", "x");
        assertEquals(List.of(roaming(home).resolve(".dawn/profiles/alpha/.minecraft/logs")),
                logDirs(find(locator, env(Env.Os.WINDOWS, home))));
    }

    @Test
    void onlyWindowsHasARoot(@TempDir Path home) {
        assertEquals(List.of(roaming(home).resolve(".dawn")), locator.defaultRoots(env(Env.Os.WINDOWS, home)));
        assertTrue(locator.defaultRoots(env(Env.Os.MAC, home)).isEmpty());
        assertTrue(locator.defaultRoots(env(Env.Os.LINUX, home)).isEmpty());
    }

    @Test
    void windowsDefaultTree(@TempDir Path home) {
        Tree.at(home).dir("AppData/Roaming/.dawn/profiles/alpha/.minecraft/logs")
                .dir("AppData/Roaming/.dawn/profiles/beta/.minecraft/logs")
                .dir("AppData/Roaming/.dawn/profiles/nologs/.minecraft")
                .dir("AppData/Roaming/.dawn/profiles/other/logs");
        List<Source> sources = find(locator, env(Env.Os.WINDOWS, home));
        Path profiles = roaming(home).resolve(".dawn/profiles");
        assertEquals(List.of(profiles.resolve("alpha/.minecraft/logs"), profiles.resolve("beta/.minecraft/logs")),
                logDirs(sources));
        assertEquals(List.of("alpha", "beta"), labels(sources));
        assertEquals(Optional.of(profiles.resolve("alpha/.minecraft")), sources.get(0).gameDir());
        assertEquals("Dawn", sources.get(0).launcher());
    }

    @Test
    void otherOsesGiveNothing(@TempDir Path home) {
        Tree.at(home).dir(".dawn/profiles/alpha/.minecraft/logs");
        assertTrue(find(locator, env(Env.Os.LINUX, home)).isEmpty());
        assertTrue(find(locator, env(Env.Os.MAC, home)).isEmpty());
    }

    @Test
    void missingRootGivesNothing(@TempDir Path home) {
        assertTrue(find(locator, env(Env.Os.WINDOWS, home)).isEmpty());
    }
}
