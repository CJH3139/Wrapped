package com.wrapped.scan.locators;

import static com.wrapped.scan.locators.LocatorTests.env;
import static com.wrapped.scan.locators.LocatorTests.find;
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

class FeatherLocatorTest {
    private final FeatherLocator locator = new FeatherLocator();

    private static String setting(String value) {
        return "{\"mcPath\":\"" + value.replace("\\", "\\\\") + "\"}";
    }

    @Test
    void nameAndTier() {
        assertEquals("Feather Client", locator.name());
        assertFalse(locator.bestEffort());
    }

    @Test
    void rootsPerOs(@TempDir Path home) {
        assertEquals(List.of(roaming(home).resolve(".feather")), locator.defaultRoots(env(Env.Os.WINDOWS, home)));
        assertEquals(List.of(home.resolve("Library/Application Support/feather")),
                locator.defaultRoots(env(Env.Os.MAC, home)));
        assertEquals(List.of(home.resolve(".feather")), locator.defaultRoots(env(Env.Os.LINUX, home)));
    }

    @Test
    void defaultTreePerOs(@TempDir Path home) {
        Tree.at(home).dir("AppData/Roaming/.feather").dir("AppData/Roaming/.minecraft/logs")
                .dir("Library/Application Support/feather").dir("Library/Application Support/minecraft/logs")
                .dir(".feather").dir(".minecraft/logs");
        List<Source> windows = find(locator, env(Env.Os.WINDOWS, home));
        assertEquals(List.of(roaming(home).resolve(".minecraft/logs")), logDirs(windows));
        assertEquals(Optional.of(roaming(home).resolve(".minecraft")), windows.get(0).gameDir());
        assertEquals(List.of(home.resolve("Library/Application Support/minecraft/logs")),
                logDirs(find(locator, env(Env.Os.MAC, home))));
        assertEquals(List.of(home.resolve(".minecraft/logs")), logDirs(find(locator, env(Env.Os.LINUX, home))));
    }

    @Test
    void secondCopyInsideTheGameDirIsNotASource(@TempDir Path home) {
        Tree.at(home).dir(".feather").dir(".minecraft/logs").dir(".minecraft/feather/logs");
        assertEquals(List.of(home.resolve(".minecraft/logs")), logDirs(find(locator, env(Env.Os.LINUX, home))));
    }

    @Test
    void followsMcPath(@TempDir Path home, @TempDir Path other) {
        Tree.at(other).dir("mc/logs");
        Tree.at(home).dir(".minecraft/logs").file(".feather/settings.json", setting(other.resolve("mc").toString()));
        List<Source> sources = find(locator, env(Env.Os.LINUX, home));
        assertEquals(List.of(home.resolve(".minecraft/logs"), other.resolve("mc/logs")), logDirs(sources));
        assertEquals(Optional.of(other.resolve("mc")), sources.get(1).gameDir());
    }

    @Test
    void relativeValueResolvesAgainstTheLauncherRoot(@TempDir Path home) {
        Tree.at(home).file(".feather/settings.json", setting("mine")).dir(".feather/mine/logs");
        assertEquals(List.of(home.resolve(".feather/mine/logs")), logDirs(find(locator, env(Env.Os.LINUX, home))));
    }

    private void hostile(Path home, String content, List<Path> expected) {
        Tree.at(home).file("plain.txt", "x").dir(".minecraft/logs").dir("shared/logs")
                .file(".feather/settings.json", content);
        assertEquals(expected, logDirs(find(locator, env(Env.Os.LINUX, home))), content);
    }

    @Test
    void hostileValuesKeepTheDefaultFolder(@TempDir Path home) {
        List<Path> main = List.of(home.resolve(".minecraft/logs"));
        hostile(home, setting(""), main);
        hostile(home, setting("   "), main);
        hostile(home, setting("rel"), main);
        hostile(home, setting(".."), main);
        hostile(home, setting("/nope/absent"), main);
        hostile(home, setting(home.resolve("plain.txt").toString()), main);
        hostile(home, setting("../shared"), List.of(main.get(0), home.resolve("shared/logs")));
        hostile(home, "{\"mcPath\":", main);
        hostile(home, "not json at all\0\0", main);
        hostile(home, "{\"mcPath\":5}", main);
        hostile(home, "{\"mcPath\":\"../shared\",\"pad\":\"" + "x".repeat(5 << 20) + "\"}", main);
    }

    @Test
    void missingRootGivesNothing(@TempDir Path home) {
        Tree.at(home).dir(".minecraft/logs");
        for (Env.Os os : Env.Os.values()) {
            assertTrue(find(locator, env(os, home)).isEmpty());
        }
    }
}
