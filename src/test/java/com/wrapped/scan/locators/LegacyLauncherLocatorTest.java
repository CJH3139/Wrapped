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

class LegacyLauncherLocatorTest {
    private static final String PROPS = ".tlauncher/legacy.properties";

    private final LegacyLauncherLocator locator = new LegacyLauncherLocator();

    private static String escaped(String value) {
        StringBuilder out = new StringBuilder();
        for (char c : value.toCharArray()) {
            if (c == '\\' || c == ':' || c == '=' || c == '#' || c == '!') {
                out.append('\\').append(c);
            } else if (c > 126) {
                out.append(String.format("\\u%04X", (int) c));
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    private static String props(String value) {
        return "#Mon Dec 14 10:00:00 UTC 2026\nminecraft.gamedir.separate=family\nminecraft.gamedir=" + escaped(value) + "\n";
    }

    @Test
    void readsARealJavaPropertiesFile(@TempDir Path home, @TempDir Path other) {
        Tree.at(other).dir("Ж game/logs");
        Tree.at(home).file(PROPS, props(other.resolve("Ж game").toString()));
        String text = escaped(other.resolve("Ж game").toString());
        assertTrue(text.contains("\\u0416"));
        assertFalse(text.contains("Ж"));
        List<Source> sources = find(locator, env(Env.Os.LINUX, home));
        assertEquals(List.of(other.resolve("Ж game/logs")), logDirs(sources));
        assertEquals(List.of("Ж game"), labels(sources));
    }

    @Test
    void windowsInstallerGameFolderIsADefault(@TempDir Path home) {
        Tree.at(home).dir("AppData/Roaming/.tlauncher/legacy/Minecraft/game/logs")
                .dir("AppData/Roaming/.tlauncher/legacy/Minecraft/game/home/1.8/logs");
        Path game = roaming(home).resolve(".tlauncher/legacy/Minecraft/game");
        List<Source> sources = find(locator, env(Env.Os.WINDOWS, home));
        assertEquals(List.of(game.resolve("logs"), game.resolve("home/1.8/logs")), logDirs(sources));
        assertEquals(List.of("game", "1.8"), labels(sources));
        Tree.at(home).dir(".tlauncher/legacy/Minecraft/game/logs");
        assertTrue(find(locator, env(Env.Os.LINUX, home)).isEmpty());
    }

    @Test
    void nameAndTier() {
        assertEquals("Legacy Launcher", locator.name());
        assertFalse(locator.bestEffort());
    }

    @Test
    void rootsPerOs(@TempDir Path home) {
        assertEquals(List.of(roaming(home).resolve(".tlauncher")), locator.defaultRoots(env(Env.Os.WINDOWS, home)));
        assertEquals(List.of(home.resolve("Library/Application Support/tlauncher")),
                locator.defaultRoots(env(Env.Os.MAC, home)));
        assertEquals(List.of(home.resolve(".tlauncher")), locator.defaultRoots(env(Env.Os.LINUX, home)));
    }

    @Test
    void defaultTreeIncludesHomeSubfolders(@TempDir Path home) {
        Tree.at(home).dir(".tlauncher").dir(".minecraft/logs").dir(".minecraft/versions/v/logs")
                .dir(".minecraft/home/1.8/logs").dir(".minecraft/home/Forge-1.12/logs").dir(".minecraft/home/empty");
        List<Source> sources = find(locator, env(Env.Os.LINUX, home));
        Path game = home.resolve(".minecraft");
        assertEquals(List.of(game.resolve("logs"), game.resolve("versions/v/logs"), game.resolve("home/1.8/logs"),
                game.resolve("home/Forge-1.12/logs")), logDirs(sources));
        assertEquals(List.of(".minecraft", "v", "1.8", "Forge-1.12"), labels(sources));
        assertEquals(Optional.of(game.resolve("home/1.8")), sources.get(2).gameDir());
        assertEquals("Legacy Launcher", sources.get(2).launcher());
        assertFalse(sources.get(2).bestEffort());
    }

    @Test
    void windowsDefaultTree(@TempDir Path home) {
        Tree.at(home).dir("AppData/Roaming/.tlauncher").dir("AppData/Roaming/.minecraft/logs");
        assertEquals(List.of(roaming(home).resolve(".minecraft/logs")),
                logDirs(find(locator, env(Env.Os.WINDOWS, home))));
    }

    @Test
    void followsTheConfiguredGameFolder(@TempDir Path home, @TempDir Path other) {
        Tree.at(other).dir("game/logs").dir("game/home/1.8/logs").dir("game/versions/q/logs");
        Tree.at(home).dir(".minecraft/logs")
                .file(PROPS, "other=1\n" + props(other.resolve("game").toString()) + "minecraft.gamedir.separate=family\n");
        List<Source> sources = find(locator, env(Env.Os.LINUX, home));
        assertEquals(List.of(home.resolve(".minecraft/logs"), other.resolve("game/logs"),
                other.resolve("game/versions/q/logs"), other.resolve("game/home/1.8/logs")), logDirs(sources));
    }

    @Test
    void configuredDefaultIsNotCountedTwice(@TempDir Path home) {
        Tree.at(home).dir(".minecraft/logs").file(PROPS, props(home.resolve(".minecraft").toString()));
        assertEquals(List.of(home.resolve(".minecraft/logs")), logDirs(find(locator, env(Env.Os.LINUX, home))));
    }

    @Test
    void relativeValueResolvesAgainstTheLauncherFolder(@TempDir Path home) {
        Tree.at(home).dir(".tlauncher/game/logs").file(PROPS, props("game"));
        assertEquals(List.of(home.resolve(".tlauncher/game/logs")), logDirs(find(locator, env(Env.Os.LINUX, home))));
    }

    private void hostile(Path home, String content, List<Path> expected) {
        Tree.at(home).file("plain.txt", "x").dir(".minecraft/logs").dir("shared/logs").file(PROPS, content);
        assertEquals(expected, logDirs(find(locator, env(Env.Os.LINUX, home))), content);
    }

    @Test
    void hostileValuesKeepTheDefaultFolder(@TempDir Path home) {
        List<Path> main = List.of(home.resolve(".minecraft/logs"));
        hostile(home, props(""), main);
        hostile(home, props("   "), main);
        hostile(home, props("rel"), main);
        hostile(home, props(".."), main);
        hostile(home, props("/nope/absent"), main);
        hostile(home, props(home.resolve("plain.txt").toString()), main);
        hostile(home, props("../shared"), List.of(main.get(0), home.resolve("shared/logs")));
        hostile(home, "minecraft.gamedir\n\0\0garbage", main);
        hostile(home, "not properties at all\0\0", main);
        hostile(home, "", main);
        hostile(home, props(home.resolve("shared").toString()) + "pad=" + "x".repeat(5 << 20), main);
    }

    @Test
    void missingRootGivesNothing(@TempDir Path home) {
        Tree.at(home).dir(".minecraft/logs");
        for (Env.Os os : Env.Os.values()) {
            assertTrue(find(locator, env(os, home)).isEmpty());
        }
    }
}
