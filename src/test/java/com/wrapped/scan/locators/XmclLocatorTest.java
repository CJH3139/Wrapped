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

class XmclLocatorTest {
    private final XmclLocator locator = new XmclLocator();

    @Test
    void nameAndTier() {
        assertEquals("X Minecraft Launcher", locator.name());
        assertFalse(locator.bestEffort());
    }

    @Test
    void windowsDefaultTree(@TempDir Path home) {
        Tree.at(home).file(".minecraftx/instances/One/instance.json", "{}").dir(".minecraftx/instances/One/logs");
        Env env = env(Env.Os.WINDOWS, home);
        assertEquals(List.of(roaming(home).resolve("xmcl"), home.resolve(".minecraftx")), locator.defaultRoots(env));
        List<Source> sources = find(locator, env);
        Path instance = home.resolve(".minecraftx").resolve("instances").resolve("One");
        assertEquals(List.of(instance.resolve("logs")), logDirs(sources));
        assertEquals(Optional.of(instance), sources.get(0).gameDir());
        assertEquals("One", sources.get(0).label());
        assertEquals("X Minecraft Launcher", sources.get(0).launcher());
    }

    @Test
    void macAndLinuxRoots(@TempDir Path home) {
        assertEquals(List.of(home.resolve("Library/Application Support/xmcl"), home.resolve(".minecraftx")),
                locator.defaultRoots(env(Env.Os.MAC, home)));
        assertEquals(List.of(home.resolve(".config/xmcl"),
                home.resolve(".var/app/app.xmcl.voxelum/config/xmcl"), home.resolve(".minecraftx")),
                locator.defaultRoots(env(Env.Os.LINUX, home)));
    }

    @Test
    void foldersWithoutTheMarkerAreIgnored(@TempDir Path home) {
        Tree.at(home).dir(".minecraftx/instances/NoMarker/logs")
                .file(".minecraftx/instances/Real/instance.json", "{}").dir(".minecraftx/instances/Real/logs")
                .file(".minecraftx/instances/Real/logs/launcher_log.txt", "x")
                .file(".minecraftx/instances.json", "{}");
        assertEquals(List.of("Real"), labels(find(locator, env(Env.Os.LINUX, home))));
    }

    @Test
    void followsRootFile(@TempDir Path home, @TempDir Path other) {
        Tree.at(other).file("instances/Far/instance.json", "{}").dir("instances/Far/logs");
        Tree.at(home).file(".config/xmcl/root", other.toString() + "\n")
                .file(".minecraftx/instances/Near/instance.json", "{}").dir(".minecraftx/instances/Near/logs");
        assertEquals(List.of("Far", "Near"), labels(find(locator, env(Env.Os.LINUX, home))));
    }

    @Test
    void flatpakRootFileIsFollowed(@TempDir Path home, @TempDir Path other) {
        Tree.at(other).file("instances/Far/instance.json", "{}").dir("instances/Far/logs");
        Tree.at(home).file(".var/app/app.xmcl.voxelum/config/xmcl/root", other.toString());
        assertEquals(List.of("Far"), labels(find(locator, env(Env.Os.LINUX, home))));
    }

    @Test
    void relativeValueResolvesAgainstTheAppFolder(@TempDir Path home) {
        Tree.at(home).file(".config/xmcl/root", "data")
                .file(".config/xmcl/data/instances/Rel/instance.json", "{}")
                .dir(".config/xmcl/data/instances/Rel/logs");
        assertEquals(List.of("Rel"), labels(find(locator, env(Env.Os.LINUX, home))));
    }

    private void hostile(Path home, String content, List<String> expected) {
        Tree.at(home).file("plain.txt", "x")
                .file(".minecraftx/instances/Main/instance.json", "{}").dir(".minecraftx/instances/Main/logs")
                .file(".config/shared/instances/Extra/instance.json", "{}").dir(".config/shared/instances/Extra/logs")
                .file(".config/xmcl/root", content);
        assertEquals(expected, labels(find(locator, env(Env.Os.LINUX, home))), content);
    }

    @Test
    void hostileValuesKeepTheDefaultFolder(@TempDir Path home) {
        List<String> main = List.of("Main");
        hostile(home, "", main);
        hostile(home, "   \n  ", main);
        hostile(home, "rel", main);
        hostile(home, "..", main);
        hostile(home, "../x", main);
        hostile(home, "/nope/absent", main);
        hostile(home, home.resolve("plain.txt").toString(), main);
        hostile(home, "{not json\n\0\0garbage", main);
        hostile(home, "\0\0garbage", main);
        hostile(home, "../shared", List.of("Extra", "Main"));
        hostile(home, "../shared\n" + "x".repeat(5 << 20), main);
    }

    @Test
    void missingRootGivesNothing(@TempDir Path home) {
        for (Env.Os os : Env.Os.values()) {
            assertTrue(find(locator, env(os, home)).isEmpty());
        }
    }
}
