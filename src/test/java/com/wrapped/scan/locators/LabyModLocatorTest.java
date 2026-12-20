package com.wrapped.scan.locators;

import static com.wrapped.scan.locators.LocatorTests.env;
import static com.wrapped.scan.locators.LocatorTests.find;
import static com.wrapped.scan.locators.LocatorTests.labels;
import static com.wrapped.scan.locators.LocatorTests.logDirs;
import static com.wrapped.scan.locators.LocatorTests.roaming;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wrapped.scan.Env;
import com.wrapped.scan.Source;
import com.wrapped.scan.Tree;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LabyModLocatorTest {
    private final LabyModLocator locator = new LabyModLocator();

    private static String setting(String value) {
        return "{\"formatVersion\":1,\"instances\":[{\"uid\":\"a\"},{\"uid\":\"b\",\"gameDirectory\":\""
                + value.replace("\\", "\\\\") + "\"}]}";
    }

    @Test
    void nameAndTier() {
        assertEquals("LabyMod", locator.name());
        assertTrue(locator.bestEffort());
    }

    @Test
    void rootsPerOs(@TempDir Path home) {
        assertEquals(List.of(roaming(home).resolve("LabyMod")), locator.defaultRoots(env(Env.Os.WINDOWS, home)));
        assertEquals(List.of(home.resolve("Library/Application Support/LabyMod")),
                locator.defaultRoots(env(Env.Os.MAC, home)));
        assertEquals(List.of(home.resolve(".local/share/LabyMod"), home.resolve(".config/LabyMod")),
                locator.defaultRoots(env(Env.Os.LINUX, home)));
    }

    @Test
    void defaultTreePerOs(@TempDir Path home) {
        Tree.at(home).dir("AppData/Roaming/LabyMod").dir("AppData/Roaming/.minecraft/logs")
                .dir("AppData/Roaming/.minecraft/labymod-neo/instances/uid1/logs")
                .dir("AppData/Roaming/.minecraft/labymod-neo/instances/uid2")
                .dir("Library/Application Support/LabyMod").dir("Library/Application Support/minecraft/logs")
                .dir(".config/LabyMod").dir(".minecraft/logs");
        List<Source> windows = find(locator, env(Env.Os.WINDOWS, home));
        Path game = roaming(home).resolve(".minecraft");
        assertEquals(List.of(game.resolve("logs"), game.resolve("labymod-neo/instances/uid1/logs")), logDirs(windows));
        assertEquals(List.of(".minecraft", "uid1"), labels(windows));
        for (Source source : windows) {
            assertEquals(Optional.of(game), source.gameDir());
            assertEquals("LabyMod", source.launcher());
        }
        assertEquals(List.of(home.resolve("Library/Application Support/minecraft/logs")),
                logDirs(find(locator, env(Env.Os.MAC, home))));
        assertEquals(List.of(home.resolve(".minecraft/logs")), logDirs(find(locator, env(Env.Os.LINUX, home))));
    }

    @Test
    void separateGameFolderInsideTheLauncherRootIsRead(@TempDir Path home) {
        Tree.at(home).dir(".local/share/LabyMod/instances/u1/game/logs").dir(".local/share/LabyMod/instances/u2")
                .dir(".local/share/LabyMod/instances/u3/game/logs");
        List<Source> sources = find(locator, env(Env.Os.LINUX, home));
        Path game = home.resolve(".local/share/LabyMod/instances/u1/game");
        assertEquals(List.of(game.resolve("logs"), home.resolve(".local/share/LabyMod/instances/u3/game/logs")),
                logDirs(sources));
        assertEquals(List.of("u1", "u3"), labels(sources));
        assertEquals(Optional.of(game), sources.get(0).gameDir());
    }

    @Test
    void followsInstanceGameDirectory(@TempDir Path home, @TempDir Path other) {
        Tree.at(other).dir("mc/logs").dir("mc/labymod-neo/instances/x/logs");
        Tree.at(home).dir(".minecraft/logs")
                .file(".local/share/LabyMod/instances.json", setting(other.resolve("mc").toString()));
        List<Source> sources = find(locator, env(Env.Os.LINUX, home));
        assertEquals(List.of(home.resolve(".minecraft/logs"), other.resolve("mc/logs"),
                other.resolve("mc/labymod-neo/instances/x/logs")), logDirs(sources));
        assertEquals(Optional.of(other.resolve("mc")), sources.get(2).gameDir());
    }

    private void hostile(Path home, String content, List<Path> expected) {
        Tree.at(home).file("plain.txt", "x").dir(".minecraft/logs").dir("shared/logs")
                .file(".local/share/LabyMod/instances.json", content);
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
        hostile(home, setting("../../../shared"), List.of(main.get(0), home.resolve("shared/logs")));
        hostile(home, "{\"instances\":[{\"gameDirectory\":", main);
        hostile(home, "not json at all\0\0", main);
        hostile(home, "{\"instances\":[{\"gameDirectory\":5}]}", main);
        hostile(home, "{\"instances\":[{\"gameDirectory\":\"" + home.resolve("shared").toString().replace("\\", "\\\\")
                + "\"}],\"pad\":\"" + "x".repeat(5 << 20) + "\"}", main);
    }

    @Test
    void missingRootGivesNothing(@TempDir Path home) {
        Tree.at(home).dir(".minecraft/logs");
        for (Env.Os os : Env.Os.values()) {
            assertTrue(find(locator, env(os, home)).isEmpty());
        }
    }
}
