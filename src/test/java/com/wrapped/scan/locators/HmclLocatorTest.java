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

class HmclLocatorTest {
    private final HmclLocator locator = new HmclLocator();

    private static String listing(String... paths) {
        StringBuilder out = new StringBuilder("{\"directories\":[");
        for (int i = 0; i < paths.length; i++) {
            out.append(i == 0 ? "" : ",").append("{\"id\":\"i").append(i).append("\",\"name\":\"n\",\"path\":\"")
                    .append(paths[i].replace("\\", "\\\\")).append("\"}");
        }
        return out.append("]}").toString();
    }

    @Test
    void nameAndTier() {
        assertEquals("HMCL", locator.name());
        assertFalse(locator.bestEffort());
    }

    @Test
    void rootsPerOs(@TempDir Path home) {
        assertEquals(List.of(roaming(home).resolve(".hmcl")), locator.defaultRoots(env(Env.Os.WINDOWS, home)));
        assertEquals(List.of(home.resolve("Library/Application Support/hmcl")),
                locator.defaultRoots(env(Env.Os.MAC, home)));
        assertEquals(List.of(home.resolve(".local/share/hmcl")), locator.defaultRoots(env(Env.Os.LINUX, home)));
    }

    @Test
    void defaultTreeReadsTheSharedFolderAndItsVersions(@TempDir Path home) {
        Tree.at(home).dir(".local/share/hmcl").dir(".minecraft/logs").dir(".minecraft/versions/1.20/logs")
                .dir(".minecraft/versions/1.19");
        List<Source> sources = find(locator, env(Env.Os.LINUX, home));
        Path game = home.resolve(".minecraft");
        assertEquals(List.of(game.resolve("logs"), game.resolve("versions/1.20/logs")), logDirs(sources));
        assertEquals(List.of(".minecraft", "1.20"), labels(sources));
        assertEquals(Optional.of(game), sources.get(0).gameDir());
        assertEquals(Optional.of(game.resolve("versions/1.20")), sources.get(1).gameDir());
        assertEquals("HMCL", sources.get(0).launcher());
        assertFalse(sources.get(0).bestEffort());
    }

    @Test
    void windowsDefaultTree(@TempDir Path home) {
        Tree.at(home).dir("AppData/Roaming/.hmcl").dir("AppData/Roaming/.minecraft/logs");
        assertEquals(List.of(roaming(home).resolve(".minecraft/logs")),
                logDirs(find(locator, env(Env.Os.WINDOWS, home))));
    }

    @Test
    void followsListedFolders(@TempDir Path home, @TempDir Path other) {
        Tree.at(other).dir("games/a/logs").dir("games/a/versions/x/logs").dir("games/b");
        Tree.at(home).dir(".minecraft/logs")
                .file(".local/share/hmcl/config/user-game-directories.json",
                        listing(other.resolve("games/a").toString(), other.resolve("games/b").toString()));
        List<Source> sources = find(locator, env(Env.Os.LINUX, home));
        assertEquals(List.of(home.resolve(".minecraft/logs"), other.resolve("games/a/logs"),
                other.resolve("games/a/versions/x/logs")), logDirs(sources));
        assertEquals(List.of(".minecraft", "a", "x"), labels(sources));
    }

    @Test
    void listedDefaultIsNotCountedTwice(@TempDir Path home) {
        Tree.at(home).dir(".minecraft/logs")
                .file(".local/share/hmcl/config/user-game-directories.json",
                        listing(home.resolve(".minecraft").toString()));
        assertEquals(List.of(home.resolve(".minecraft/logs")), logDirs(find(locator, env(Env.Os.LINUX, home))));
    }

    @Test
    void relativeEntryResolvesAgainstTheLauncherFolder(@TempDir Path home) {
        Tree.at(home).dir(".local/share/hmcl/sub/logs")
                .file(".local/share/hmcl/config/user-game-directories.json", listing("sub"));
        assertEquals(List.of(home.resolve(".local/share/hmcl/sub/logs")),
                logDirs(find(locator, env(Env.Os.LINUX, home))));
    }

    private void hostile(Path home, String content, List<Path> expected) {
        Tree.at(home).file("plain.txt", "x").dir(".minecraft/logs").dir("shared/logs")
                .file(".local/share/hmcl/config/user-game-directories.json", content);
        assertEquals(expected, logDirs(find(locator, env(Env.Os.LINUX, home))), content);
    }

    @Test
    void hostileValuesKeepTheDefaultFolder(@TempDir Path home) {
        List<Path> main = List.of(home.resolve(".minecraft/logs"));
        hostile(home, listing(""), main);
        hostile(home, listing("   "), main);
        hostile(home, listing("rel"), main);
        hostile(home, listing(".."), main);
        hostile(home, listing("/nope/absent"), main);
        hostile(home, listing(home.resolve("plain.txt").toString()), main);
        hostile(home, listing("../../../shared"), List.of(main.get(0), home.resolve("shared/logs")));
        hostile(home, "{\"directories\":[{\"path\":", main);
        hostile(home, "not json at all\0\0", main);
        hostile(home, "{\"directories\":[{\"path\":5}]}", main);
        hostile(home, "{\"directories\":\"" + home.resolve("shared").toString().replace("\\", "\\\\") + "\"}", main);
        hostile(home, "{\"directories\":[{\"path\":\"" + home.resolve("shared").toString().replace("\\", "\\\\")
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
