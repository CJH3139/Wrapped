package com.wrapped.scan.locators;

import static com.wrapped.scan.locators.LocatorTests.env;
import static com.wrapped.scan.locators.LocatorTests.find;
import static com.wrapped.scan.locators.LocatorTests.labels;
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

class CurseForgeLocatorTest {
    private final CurseForgeLocator locator = new CurseForgeLocator();

    @Test
    void nameAndTier() {
        assertEquals("CurseForge", locator.name());
        assertFalse(locator.bestEffort());
    }

    @Test
    void windowsDefaultTree(@TempDir Path home) {
        Tree.at(home).file("curseforge/minecraft/Instances/Pack/minecraftinstance.json", "{}")
                .dir("curseforge/minecraft/Instances/Pack/logs");
        Env env = env(Env.Os.WINDOWS, home);
        assertEquals(List.of(home.resolve("curseforge").resolve("minecraft"),
                home.resolve("Documents").resolve("curseforge").resolve("minecraft")), locator.defaultRoots(env));
        List<Source> sources = find(locator, env);
        Path pack = home.resolve("curseforge/minecraft/Instances/Pack");
        assertEquals(List.of(pack.resolve("logs")), logDirs(sources));
        assertEquals(Optional.of(pack), sources.get(0).gameDir());
        assertEquals("CurseForge", sources.get(0).launcher());
    }

    @Test
    void windowsDocumentsFolderIsFound(@TempDir Path home) {
        Tree.at(home).file("Documents/curseforge/minecraft/Instances/Pack/minecraftinstance.json", "{}")
                .dir("Documents/curseforge/minecraft/Instances/Pack/logs");
        assertEquals(List.of("Pack"), labels(find(locator, env(Env.Os.WINDOWS, home))));
    }

    @Test
    void macAndLinuxUseDocuments(@TempDir Path home) {
        Path root = home.resolve("Documents").resolve("curseforge").resolve("minecraft");
        assertEquals(List.of(root), locator.defaultRoots(env(Env.Os.MAC, home)));
        assertEquals(List.of(root), locator.defaultRoots(env(Env.Os.LINUX, home)));
        Tree.at(home).file("Documents/curseforge/minecraft/Instances/L/minecraftinstance.json", "")
                .dir("Documents/curseforge/minecraft/Instances/L/logs");
        assertEquals(List.of("L"), labels(find(locator, env(Env.Os.LINUX, home))));
    }

    @Test
    void foldersWithoutTheMarkerAreIgnored(@TempDir Path home) {
        Tree.at(home).dir("curseforge/minecraft/Instances/NoMarker/logs")
                .dir("curseforge/minecraft/Instances/AsFolder/minecraftinstance.json/logs")
                .file("curseforge/minecraft/Instances/Real/minecraftinstance.json", "{}")
                .dir("curseforge/minecraft/Instances/Real/logs")
                .dir("curseforge/minecraft/Install/logs");
        assertEquals(List.of("Real"), labels(find(locator, env(Env.Os.WINDOWS, home))));
    }

    @Test
    void launcherLogFilesDoNotChangeTheResult(@TempDir Path home) {
        Tree.at(home).file("curseforge/minecraft/Instances/Pack/minecraftinstance.json", "{}")
                .log("curseforge/minecraft/Instances/Pack/logs", "launcher_log.txt", "x")
                .log("curseforge/minecraft/Instances/Pack/logs", "console.log", "x");
        assertEquals(List.of(home.resolve("curseforge/minecraft/Instances/Pack/logs")),
                logDirs(find(locator, env(Env.Os.WINDOWS, home))));
    }

    @Test
    void missingRootGivesNothing(@TempDir Path home) {
        for (Env.Os os : Env.Os.values()) {
            assertTrue(find(locator, env(os, home)).isEmpty());
        }
    }
}
