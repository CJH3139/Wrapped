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

class OneClientLocatorTest {
    private final OneClientLocator locator = new OneClientLocator();

    private static String setting(String value) {
        return "{\"data_dir\":\"" + value.replace("\\", "\\\\") + "\"}";
    }

    @Test
    void nameAndTier() {
        assertEquals("OneClient", locator.name());
        assertFalse(locator.bestEffort());
    }

    @Test
    void rootsPerOs(@TempDir Path home) {
        assertEquals(List.of(roaming(home).resolve("Polyfrost/OneClient"),
                home.resolve("AppData/Local/Polyfrost/OneClient/data")), locator.defaultRoots(env(Env.Os.WINDOWS, home)));
        assertEquals(List.of(home.resolve("Library/Application Support/Polyfrost/OneClient"),
                home.resolve("Library/Application Support/org.Polyfrost.OneClient")),
                locator.defaultRoots(env(Env.Os.MAC, home)));
        assertEquals(List.of(home.resolve(".local/share/Polyfrost/OneClient"), home.resolve(".local/share/oneclient")),
                locator.defaultRoots(env(Env.Os.LINUX, home)));
    }

    @Test
    void windowsDefaultTree(@TempDir Path home) {
        Tree.at(home).dir("AppData/Roaming/Polyfrost/OneClient/.minecraft/logs")
                .file("AppData/Roaming/Polyfrost/OneClient/clusters/Fabric/.instance.json", "{}")
                .dir("AppData/Roaming/Polyfrost/OneClient/clusters/Fabric/logs");
        Path root = roaming(home).resolve("Polyfrost/OneClient");
        List<Source> sources = find(locator, env(Env.Os.WINDOWS, home));
        assertEquals(List.of(root.resolve(".minecraft/logs"), root.resolve("clusters/Fabric/logs")), logDirs(sources));
        assertEquals(List.of(".minecraft", "Fabric"), labels(sources));
        assertEquals("OneClient", sources.get(0).launcher());
    }

    @Test
    void macAndLinuxDefaultTrees(@TempDir Path home) {
        Tree.at(home).dir("Library/Application Support/Polyfrost/OneClient/.minecraft/logs")
                .dir(".local/share/Polyfrost/OneClient/.minecraft/logs");
        assertEquals(List.of(home.resolve("Library/Application Support/Polyfrost/OneClient/.minecraft/logs")),
                logDirs(find(locator, env(Env.Os.MAC, home))));
        assertEquals(List.of(home.resolve(".local/share/Polyfrost/OneClient/.minecraft/logs")),
                logDirs(find(locator, env(Env.Os.LINUX, home))));
    }

    @Test
    void legacyRootIsRead(@TempDir Path home) {
        Tree.at(home).dir(".local/share/oneclient/.minecraft/logs");
        assertEquals(List.of(home.resolve(".local/share/oneclient/.minecraft/logs")),
                logDirs(find(locator, env(Env.Os.LINUX, home))));
    }

    @Test
    void clusterWithoutMarkerIsIgnored(@TempDir Path home) {
        Tree.at(home).dir(".local/share/Polyfrost/OneClient/.minecraft/logs")
                .dir(".local/share/Polyfrost/OneClient/clusters/NoMarker/logs")
                .dir(".local/share/Polyfrost/OneClient/clusters/DirMarker/.instance.json")
                .dir(".local/share/Polyfrost/OneClient/clusters/DirMarker/logs")
                .file(".local/share/Polyfrost/OneClient/clusters/Real/.instance.json", "{}")
                .dir(".local/share/Polyfrost/OneClient/clusters/Real/logs");
        assertEquals(List.of(".minecraft", "Real"), labels(find(locator, env(Env.Os.LINUX, home))));
    }

    @Test
    void everyClusterSourceMapsToSharedGameDir(@TempDir Path home) {
        Path root = home.resolve(".local/share/Polyfrost/OneClient");
        Tree.at(home).dir(".local/share/Polyfrost/OneClient/.minecraft/logs")
                .file(".local/share/Polyfrost/OneClient/clusters/A/.instance.json", "{}")
                .dir(".local/share/Polyfrost/OneClient/clusters/A/logs")
                .file(".local/share/Polyfrost/OneClient/clusters/B/.instance.json", "{}")
                .dir(".local/share/Polyfrost/OneClient/clusters/B/logs");
        List<Source> sources = find(locator, env(Env.Os.LINUX, home));
        assertEquals(3, sources.size());
        for (Source source : sources) {
            assertEquals(Optional.of(root.resolve(".minecraft")), source.gameDir());
        }
    }

    @Test
    void followsDataDir(@TempDir Path home, @TempDir Path other) {
        Tree.at(other).dir("data/.minecraft/logs").file("data/clusters/Z/.instance.json", "{}")
                .dir("data/clusters/Z/logs");
        Tree.at(home).dir(".local/share/Polyfrost/OneClient/.minecraft/logs")
                .file(".local/share/Polyfrost/OneClient/settings.json", setting(other.resolve("data").toString()));
        List<Source> sources = find(locator, env(Env.Os.LINUX, home));
        Path data = other.resolve("data");
        assertEquals(List.of(home.resolve(".local/share/Polyfrost/OneClient/.minecraft/logs"),
                data.resolve(".minecraft/logs"), data.resolve("clusters/Z/logs")), logDirs(sources));
        assertEquals(Optional.of(data.resolve(".minecraft")), sources.get(2).gameDir());
    }

    private void hostile(Path home, String content, List<Path> expected) {
        Tree.at(home).file("plain.txt", "x").dir(".local/share/Polyfrost/OneClient/.minecraft/logs")
                .dir("shared/.minecraft/logs")
                .file(".local/share/Polyfrost/OneClient/settings.json", content);
        assertEquals(expected, logDirs(find(locator, env(Env.Os.LINUX, home))), content);
    }

    @Test
    void hostileValuesKeepTheDefaultFolders(@TempDir Path home) {
        List<Path> main = List.of(home.resolve(".local/share/Polyfrost/OneClient/.minecraft/logs"));
        hostile(home, setting(""), main);
        hostile(home, setting("   "), main);
        hostile(home, setting("rel"), main);
        hostile(home, setting(".."), main);
        hostile(home, setting("/nope/absent"), main);
        hostile(home, setting(home.resolve("plain.txt").toString()), main);
        hostile(home, setting("../../../../shared"), List.of(main.get(0), home.resolve("shared/.minecraft/logs")));
        hostile(home, "{\"data_dir\":", main);
        hostile(home, "not json at all\0\0", main);
        hostile(home, "{\"data_dir\":5}", main);
        hostile(home, "{\"data_dir\":\"" + home.resolve("shared").toString().replace("\\", "\\\\") + "\",\"pad\":\""
                + "x".repeat(5 << 20) + "\"}", main);
    }

    @Test
    void missingRootGivesNothing(@TempDir Path home) {
        for (Env.Os os : Env.Os.values()) {
            assertTrue(find(locator, env(os, home)).isEmpty());
        }
    }
}
