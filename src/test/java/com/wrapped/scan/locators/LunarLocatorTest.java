package com.wrapped.scan.locators;

import static com.wrapped.scan.locators.LocatorTests.env;
import static com.wrapped.scan.locators.LocatorTests.find;
import static com.wrapped.scan.locators.LocatorTests.logDirs;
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

class LunarLocatorTest {
    private final LunarLocator locator = new LunarLocator();

    private static String setting(String value) {
        return "{\"settings\":{\"gameDirectory\":\"" + value.replace("\\", "\\\\") + "\"}}";
    }

    @Test
    void nameAndTier() {
        assertEquals("Lunar Client", locator.name());
        assertFalse(locator.bestEffort());
    }

    @Test
    void rootIsTheSameOnEveryOs(@TempDir Path home) {
        for (Env.Os os : Env.Os.values()) {
            assertEquals(List.of(home.resolve(".lunarclient")), locator.defaultRoots(env(os, home)));
        }
    }

    @Test
    void defaultTreePerOs(@TempDir Path home) {
        Tree.at(home).dir(".lunarclient/profiles/26/logs").dir(".lunarclient/profiles/empty")
                .dir(".lunarclient/offline/multiver/logs").dir(".lunarclient/offline/1.8.9/logs")
                .dir(".lunarclient/offline/files/1.8/logs").dir(".lunarclient/logs/launcher");
        Path root = home.resolve(".lunarclient");
        List<Path> expected = List.of(root.resolve("profiles/26/logs"), root.resolve("offline/1.8.9/logs"),
                root.resolve("offline/multiver/logs"), root.resolve("offline/files/1.8/logs"));
        for (Env.Os os : Env.Os.values()) {
            assertEquals(expected, logDirs(find(locator, env(os, home))));
        }
    }

    @Test
    void logFoldersHaveNoGameDir(@TempDir Path home) {
        Tree.at(home).dir(".lunarclient/profiles/26/logs").dir(".lunarclient/offline/multiver/logs");
        List<Source> sources = find(locator, env(Env.Os.WINDOWS, home));
        assertEquals(2, sources.size());
        for (Source source : sources) {
            assertEquals(Optional.empty(), source.gameDir());
            assertEquals("Lunar Client", source.launcher());
        }
    }

    @Test
    void followsGameDirectory(@TempDir Path home, @TempDir Path other) {
        Tree.at(other).dir("mc/logs");
        Tree.at(home).dir(".lunarclient/profiles/26/logs")
                .file(".lunarclient/settings/launcher.json", setting(other.resolve("mc").toString()));
        List<Source> sources = find(locator, env(Env.Os.LINUX, home));
        assertEquals(List.of(home.resolve(".lunarclient/profiles/26/logs"), other.resolve("mc/logs")), logDirs(sources));
        assertEquals(Optional.empty(), sources.get(0).gameDir());
        assertEquals(Optional.of(other.resolve("mc")), sources.get(1).gameDir());
    }

    private void hostile(Path home, String content, List<Path> expected) {
        Tree.at(home).file("plain.txt", "x").dir(".lunarclient/profiles/26/logs").dir("shared/logs")
                .file(".lunarclient/settings/launcher.json", content);
        assertEquals(expected, logDirs(find(locator, env(Env.Os.LINUX, home))), content);
    }

    @Test
    void hostileValuesKeepTheDefaultFolders(@TempDir Path home) {
        List<Path> main = List.of(home.resolve(".lunarclient/profiles/26/logs"));
        hostile(home, setting(""), main);
        hostile(home, setting("   "), main);
        hostile(home, setting("rel"), main);
        hostile(home, setting(".."), main);
        hostile(home, setting("/nope/absent"), main);
        hostile(home, setting(home.resolve("plain.txt").toString()), main);
        hostile(home, setting("../shared"), List.of(main.get(0), home.resolve("shared/logs")));
        hostile(home, "{\"settings\":{\"gameDirectory\":", main);
        hostile(home, "not json at all\0\0", main);
        hostile(home, "{\"settings\":{\"gameDirectory\":5}}", main);
        hostile(home, "{\"settings\":{\"gameDirectory\":\"../shared\"},\"pad\":\"" + "x".repeat(5 << 20) + "\"}", main);
    }

    @Test
    void missingRootGivesNothing(@TempDir Path home) {
        for (Env.Os os : Env.Os.values()) {
            assertTrue(find(locator, env(os, home)).isEmpty());
        }
    }
}
