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
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PclCeLocatorTest {
    private static final String CONFIG = ".config/pcl-ce/config.v1.json";

    private final PclCeLocator locator = new PclCeLocator();

    private static String json(String value) {
        return value.replace("\\", "\\\\");
    }

    private static String config(String folders) {
        return "{\"LaunchFolders\":\"" + json(folders) + "\"}";
    }

    @Test
    void nameAndTier() {
        assertEquals("PCL CE", locator.name());
        assertFalse(locator.bestEffort());
    }

    @Test
    void rootsPerOs(@TempDir Path home) {
        assertEquals(List.of(roaming(home).resolve("PCLCE")), locator.defaultRoots(env(Env.Os.WINDOWS, home)));
        assertEquals(List.of(home.resolve(".config/pcl-ce")), locator.defaultRoots(env(Env.Os.LINUX, home)));
        assertEquals(List.of(), locator.defaultRoots(env(Env.Os.MAC, home)));
    }

    @Test
    void followsListedFolders(@TempDir Path home, @TempDir Path other) {
        Tree.at(other).dir("a/logs").dir("a/versions/v1/logs").dir("b/versions/v2/logs");
        Tree.at(home).file(CONFIG, config("Main>" + other.resolve("a") + "/|Second>" + other.resolve("b")));
        List<Source> sources = find(locator, env(Env.Os.LINUX, home));
        assertEquals(List.of(other.resolve("a/logs"), other.resolve("a/versions/v1/logs"),
                other.resolve("b/versions/v2/logs")), logDirs(sources));
        assertEquals(List.of("a", "v1", "v2"), labels(sources));
        assertEquals(Optional.of(other.resolve("a")), sources.get(0).gameDir());
        assertEquals("PCL CE", sources.get(0).launcher());
    }

    @Test
    void windowsConfigIsRead(@TempDir Path home, @TempDir Path other) {
        Tree.at(other).dir("logs");
        Tree.at(home).file("AppData/Roaming/PCLCE/config.v1.json", config("Main>" + other + File.separator));
        assertEquals(List.of(other.resolve("logs")), logDirs(find(locator, env(Env.Os.WINDOWS, home))));
    }

    @Test
    void nestedKeyIsAccepted(@TempDir Path home, @TempDir Path other) {
        Tree.at(other).dir("logs");
        Tree.at(home).file(CONFIG, "{\"Launch\":{\"LaunchFolders\":\"Main>" + json(other.toString()) + "\"}}");
        assertEquals(List.of(other.resolve("logs")), logDirs(find(locator, env(Env.Os.LINUX, home))));
    }

    @Test
    void entryWithoutNameIsTakenAsAPath(@TempDir Path home, @TempDir Path other) {
        Tree.at(other).dir("logs");
        Tree.at(home).file(CONFIG, config(other.toString()));
        assertEquals(List.of(other.resolve("logs")), logDirs(find(locator, env(Env.Os.LINUX, home))));
    }

    @Test
    void exeRelativeEntriesAreSkipped(@TempDir Path home, @TempDir Path other) {
        Tree.at(other).dir("logs");
        Tree.at(home).dir(".config/pcl-ce/$/logs")
                .file(CONFIG, config("Here>$|Main>" + other));
        assertEquals(List.of(other.resolve("logs")), logDirs(find(locator, env(Env.Os.LINUX, home))));
    }

    @Test
    void noPointerMeansNothing(@TempDir Path home) {
        Tree.at(home).dir(".config/pcl-ce").dir(".minecraft/logs");
        assertTrue(find(locator, env(Env.Os.LINUX, home)).isEmpty());
    }

    private void hostile(Path home, String value, List<Path> expected) {
        Tree.at(home).file("plain.txt", "x").dir("good/logs").dir("shared/logs")
                .file(CONFIG, config("Bad>" + value + "|Good>" + home.resolve("good")));
        assertEquals(expected, logDirs(find(locator, env(Env.Os.LINUX, home))), value);
    }

    @Test
    void hostileValuesLeaveOnlyTheGoodEntry(@TempDir Path home) {
        List<Path> good = List.of(home.resolve("good/logs"));
        hostile(home, "", good);
        hostile(home, "   ", good);
        hostile(home, "rel", good);
        hostile(home, "..", good);
        hostile(home, "/nope/absent", good);
        hostile(home, home.resolve("plain.txt").toString(), good);
        hostile(home, "$", good);
        hostile(home, "||>>|", good);
        hostile(home, "../../shared", List.of(home.resolve("shared/logs"), good.get(0)));
    }

    @Test
    void hostileFilesGiveNothing(@TempDir Path home) {
        Tree.at(home).dir("good/logs").dir(".minecraft/logs");
        for (String content : List.of("{\"LaunchFolders\":\"Main>" + json(home.resolve("good").toString()),
                "not json at all\0\0", "{\"LaunchFolders\":5}", "{\"LaunchFolders\":[\"x\"]}", "",
                "{\"LaunchFolders\":\"Main>" + json(home.resolve("good").toString()) + "\",\"pad\":\""
                        + "x".repeat(5 << 20) + "\"}")) {
            Tree.at(home).file(CONFIG, content);
            assertTrue(find(locator, env(Env.Os.LINUX, home)).isEmpty(), content.substring(0, Math.min(40, content.length())));
        }
    }

    @Test
    void missingRootGivesNothing(@TempDir Path home) {
        Tree.at(home).dir(".minecraft/logs");
        for (Env.Os os : Env.Os.values()) {
            assertTrue(find(locator, env(os, home)).isEmpty());
        }
    }
}
