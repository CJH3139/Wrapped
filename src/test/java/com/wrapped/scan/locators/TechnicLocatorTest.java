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

class TechnicLocatorTest {
    private final TechnicLocator locator = new TechnicLocator();

    private static String setting(String value) {
        return "{\"directory\":\"" + value.replace("\\", "\\\\") + "\"}";
    }

    @Test
    void nameAndTier() {
        assertEquals("Technic Launcher", locator.name());
        assertFalse(locator.bestEffort());
    }

    @Test
    void windowsDefaultTree(@TempDir Path home) {
        Tree.at(home).dir("AppData/Roaming/.technic/modpacks/tekkit/logs");
        Env env = env(Env.Os.WINDOWS, home);
        assertEquals(List.of(roaming(home).resolve(".technic")), locator.defaultRoots(env));
        List<Source> sources = find(locator, env);
        Path pack = roaming(home).resolve(".technic").resolve("modpacks").resolve("tekkit");
        assertEquals(List.of(pack.resolve("logs")), logDirs(sources));
        assertEquals(Optional.of(pack), sources.get(0).gameDir());
        assertEquals("tekkit", sources.get(0).label());
        assertEquals("Technic Launcher", sources.get(0).launcher());
    }

    @Test
    void macAndLinuxRoots(@TempDir Path home) {
        assertEquals(List.of(home.resolve("Library/Application Support/technic")),
                locator.defaultRoots(env(Env.Os.MAC, home)));
        assertEquals(List.of(home.resolve(".technic")), locator.defaultRoots(env(Env.Os.LINUX, home)));
    }

    @Test
    void packWithoutLogsAndTheLaunchersOwnLogsAreIgnored(@TempDir Path home) {
        Tree.at(home).dir(".technic/modpacks/nologs/saves")
                .log(".technic/logs", "launcher.log", "x")
                .dir(".technic/modpacks/real/logs")
                .log(".technic/modpacks/real/logs", "launcher_log.txt", "x")
                .file(".technic/installedPacks", "{}");
        assertEquals(List.of("real"), labels(find(locator, env(Env.Os.LINUX, home))));
    }

    @Test
    void followsDirectory(@TempDir Path home, @TempDir Path other) {
        Tree.at(other).dir("modpacks/far/logs");
        Tree.at(home).file(".technic/settings.json", setting(other.toString()))
                .dir(".technic/modpacks/near/logs");
        assertEquals(List.of("near", "far"), labels(find(locator, env(Env.Os.LINUX, home))));
    }

    @Test
    void portableAndEmptyMeanTheRootItself(@TempDir Path home) {
        Tree.at(home).dir(".technic/modpacks/only/logs");
        for (String value : List.of("portable", "")) {
            Tree.at(home).file(".technic/settings.json", setting(value));
            assertEquals(List.of("only"), labels(find(locator, env(Env.Os.LINUX, home))), value);
        }
    }

    @Test
    void relativeValueResolvesAgainstTheRoot(@TempDir Path home) {
        Tree.at(home).file(".technic/settings.json", setting("sub"))
                .dir(".technic/sub/modpacks/rel/logs");
        assertEquals(List.of("rel"), labels(find(locator, env(Env.Os.LINUX, home))));
    }

    private void hostile(Path home, String content, List<String> expected) {
        Tree.at(home).file("plain.txt", "x")
                .dir(".technic/modpacks/Main/logs")
                .dir("shared/modpacks/Extra/logs")
                .file(".technic/settings.json", content);
        assertEquals(expected, labels(find(locator, env(Env.Os.LINUX, home))), content);
    }

    @Test
    void hostileValuesKeepTheDefaultFolder(@TempDir Path home) {
        List<String> main = List.of("Main");
        hostile(home, setting("   "), main);
        hostile(home, setting("rel"), main);
        hostile(home, setting(".."), main);
        hostile(home, setting("../x"), main);
        hostile(home, setting("/nope/absent"), main);
        hostile(home, setting(home.resolve("plain.txt").toString()), main);
        hostile(home, setting("../shared"), List.of("Main", "Extra"));
        hostile(home, "{\"directory\":", main);
        hostile(home, "not json at all\0\0", main);
        hostile(home, "{\"directory\":7}", main);
        hostile(home, "{\"directory\":{\"a\":\"../shared\"}}", main);
        hostile(home, "{\"directory\":\"../shared\",\"pad\":\"" + "x".repeat(5 << 20) + "\"}", main);
    }

    @Test
    void missingRootGivesNothing(@TempDir Path home) {
        for (Env.Os os : Env.Os.values()) {
            assertTrue(find(locator, env(os, home)).isEmpty());
        }
    }
}
