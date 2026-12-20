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

class KiteLocatorTest {
    private final KiteLocator locator = new KiteLocator();

    @Test
    void nameAndTier() {
        assertEquals("Kite Client", locator.name());
        assertFalse(locator.bestEffort());
    }

    @Test
    void onlyWindowsHasARoot(@TempDir Path home) {
        assertEquals(List.of(roaming(home).resolve(".kiteclient")), locator.defaultRoots(env(Env.Os.WINDOWS, home)));
        assertTrue(locator.defaultRoots(env(Env.Os.MAC, home)).isEmpty());
        assertTrue(locator.defaultRoots(env(Env.Os.LINUX, home)).isEmpty());
    }

    @Test
    void windowsDefaultTree(@TempDir Path home) {
        Tree.at(home).dir("AppData/Roaming/.kiteclient/logs").dir("AppData/Roaming/.kiteclient/profiles/abc/logs")
                .dir("AppData/Roaming/.kiteclient/profiles/nologs").dir("AppData/Roaming/Kite Client/logs");
        List<Source> sources = find(locator, env(Env.Os.WINDOWS, home));
        Path root = roaming(home).resolve(".kiteclient");
        assertEquals(List.of(root.resolve("logs"), root.resolve("profiles/abc/logs")), logDirs(sources));
        assertEquals(List.of(".kiteclient", "abc"), labels(sources));
        for (Source source : sources) {
            assertEquals(Optional.empty(), source.gameDir());
            assertEquals("Kite Client", source.launcher());
        }
    }

    @Test
    void otherOsesGiveNothing(@TempDir Path home) {
        Tree.at(home).dir(".kiteclient/logs");
        assertTrue(find(locator, env(Env.Os.LINUX, home)).isEmpty());
        assertTrue(find(locator, env(Env.Os.MAC, home)).isEmpty());
    }

    @Test
    void missingRootGivesNothing(@TempDir Path home) {
        assertTrue(find(locator, env(Env.Os.WINDOWS, home)).isEmpty());
    }
}
