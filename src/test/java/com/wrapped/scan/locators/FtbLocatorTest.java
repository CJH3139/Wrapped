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

class FtbLocatorTest {
    private final FtbLocator locator = new FtbLocator();

    private static String setting(String value) {
        return "{\"instanceLocation\":\"" + value.replace("\\", "\\\\") + "\"}";
    }

    @Test
    void nameAndTier() {
        assertEquals("FTB App", locator.name());
        assertFalse(locator.bestEffort());
    }

    @Test
    void windowsDefaultTree(@TempDir Path home) {
        Tree.at(home).file("AppData/Local/.ftba/instances/uuid-1/instance.json", "{}")
                .dir("AppData/Local/.ftba/instances/uuid-1/logs");
        Env env = env(Env.Os.WINDOWS, home);
        assertEquals(List.of(home.resolve("AppData/Local/.ftba"), home.resolve(".ftba"), roaming(home).resolve(".ftba")),
                locator.defaultRoots(env));
        List<Source> sources = find(locator, env);
        Path instance = home.resolve("AppData/Local/.ftba/instances/uuid-1");
        assertEquals(List.of(instance.resolve("logs")), logDirs(sources));
        assertEquals(Optional.of(instance), sources.get(0).gameDir());
        assertEquals("uuid-1", sources.get(0).label());
        assertEquals("FTB App", sources.get(0).launcher());
    }

    @Test
    void macAndLinuxRoots(@TempDir Path home) {
        assertEquals(List.of(home.resolve("Library/Application Support/.ftba")),
                locator.defaultRoots(env(Env.Os.MAC, home)));
        assertEquals(List.of(home.resolve(".ftba")), locator.defaultRoots(env(Env.Os.LINUX, home)));
    }

    @Test
    void backupMarkerIsAccepted(@TempDir Path home) {
        Tree.at(home).file(".ftba/instances/a/instance.json.bak", "{}").dir(".ftba/instances/a/logs")
                .file(".ftba/instances/b/instance.json", "{}").dir(".ftba/instances/b/logs");
        assertEquals(List.of("a", "b"), labels(find(locator, env(Env.Os.LINUX, home))));
    }

    @Test
    void foldersWithoutTheMarkerAndDotFoldersAreIgnored(@TempDir Path home) {
        Tree.at(home).dir(".ftba/instances/NoMarker/logs")
                .file(".ftba/instances/.hidden/instance.json", "{}").dir(".ftba/instances/.hidden/logs")
                .file(".ftba/instances/real/instance.json", "{}").dir(".ftba/instances/real/logs")
                .log(".ftba/logs", "app.log", "x");
        assertEquals(List.of("real"), labels(find(locator, env(Env.Os.LINUX, home))));
    }

    @Test
    void launcherLogFilesDoNotChangeTheResult(@TempDir Path home) {
        Tree.at(home).file(".ftba/instances/u/instance.json", "{}")
                .log(".ftba/instances/u/logs", "console.log", "x")
                .log(".ftba/instances/u/logs", "launcher_log.txt", "x");
        assertEquals(List.of(home.resolve(".ftba/instances/u/logs")), logDirs(find(locator, env(Env.Os.LINUX, home))));
    }

    @Test
    void followsInstanceLocation(@TempDir Path home, @TempDir Path other) {
        Tree.at(other).file("big/p1/instance.json", "{}").dir("big/p1/logs");
        Tree.at(home).file(".ftba/storage/settings.json", setting(other.resolve("big").toString()))
                .file(".ftba/instances/own/instance.json", "{}").dir(".ftba/instances/own/logs");
        assertEquals(List.of("own", "p1"), labels(find(locator, env(Env.Os.LINUX, home))));
    }

    @Test
    void followsOldBinSettings(@TempDir Path home, @TempDir Path other) {
        Tree.at(other).file("p2/instance.json", "{}").dir("p2/logs");
        Tree.at(home).file(".ftba/bin/settings.json", setting(other.toString())).dir(".ftba/instances");
        assertEquals(List.of("p2"), labels(find(locator, env(Env.Os.LINUX, home))));
    }

    @Test
    void relativeValueResolvesAgainstAppHome(@TempDir Path home) {
        Tree.at(home).file(".ftba/storage/settings.json", setting("mine"))
                .file(".ftba/mine/r1/instance.json", "{}").dir(".ftba/mine/r1/logs");
        assertEquals(List.of("r1"), labels(find(locator, env(Env.Os.LINUX, home))));
    }

    private void hostile(Path home, String content, List<String> expected) {
        Tree.at(home).file("plain.txt", "x")
                .file(".ftba/instances/Main/instance.json", "{}").dir(".ftba/instances/Main/logs")
                .file("shared/Extra/instance.json", "{}").dir("shared/Extra/logs")
                .file(".ftba/storage/settings.json", content);
        assertEquals(expected, labels(find(locator, env(Env.Os.LINUX, home))), content);
    }

    @Test
    void hostileValuesKeepTheDefaultFolder(@TempDir Path home) {
        List<String> main = List.of("Main");
        hostile(home, setting(""), main);
        hostile(home, setting("   "), main);
        hostile(home, setting("rel"), main);
        hostile(home, setting(".."), main);
        hostile(home, setting("../x"), main);
        hostile(home, setting("/nope/absent"), main);
        hostile(home, setting(home.resolve("plain.txt").toString()), main);
        hostile(home, setting("../shared"), List.of("Main", "Extra"));
        hostile(home, "{\"instanceLocation\":", main);
        hostile(home, "not json at all\0\0", main);
        hostile(home, "{\"instanceLocation\":5}", main);
        hostile(home, "{\"instanceLocation\":[\"../shared\"]}", main);
        hostile(home, "{\"instanceLocation\":\"../shared\",\"pad\":\"" + "x".repeat(5 << 20) + "\"}", main);
    }

    @Test
    void missingRootGivesNothing(@TempDir Path home) {
        for (Env.Os os : Env.Os.values()) {
            assertTrue(find(locator, env(os, home)).isEmpty());
        }
    }
}
