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

class GdLauncherLocatorTest {
    private static final String CARBON = ".local/share/gdlauncher_carbon";
    private static final String LEGACY = ".config/gdlauncher_next";

    private final GdLauncherLocator locator = new GdLauncherLocator();

    @Test
    void nameAndTier() {
        assertEquals("GDLauncher", locator.name());
        assertFalse(locator.bestEffort());
    }

    @Test
    void windowsDefaultTreeCoversCarbonAndLegacy(@TempDir Path home) {
        Tree.at(home).file("AppData/Roaming/gdlauncher_carbon/data/instances/C/instance.json", "{}")
                .dir("AppData/Roaming/gdlauncher_carbon/data/instances/C/instance/logs")
                .file("AppData/Roaming/gdlauncher_next/instances/L/config.json", "{}")
                .dir("AppData/Roaming/gdlauncher_next/instances/L/logs");
        Env env = env(Env.Os.WINDOWS, home);
        assertEquals(List.of(roaming(home).resolve("gdlauncher_carbon"), roaming(home).resolve("gdlauncher_next")),
                locator.defaultRoots(env));
        List<Source> sources = find(locator, env);
        Path carbon = roaming(home).resolve("gdlauncher_carbon/data/instances/C/instance");
        Path legacy = roaming(home).resolve("gdlauncher_next/instances/L");
        assertEquals(List.of(carbon.resolve("logs"), legacy.resolve("logs")), logDirs(sources));
        assertEquals(List.of(Optional.of(carbon), Optional.of(legacy)), sources.stream().map(Source::gameDir).toList());
        assertEquals(List.of("C", "L"), labels(sources));
        assertEquals("GDLauncher", sources.get(0).launcher());
    }

    @Test
    void macAndLinuxRoots(@TempDir Path home) {
        Path support = home.resolve("Library").resolve("Application Support");
        assertEquals(List.of(support.resolve("gdlauncher_carbon"), support.resolve("gdlauncher_next")),
                locator.defaultRoots(env(Env.Os.MAC, home)));
        assertEquals(List.of(home.resolve(CARBON), home.resolve(LEGACY)), locator.defaultRoots(env(Env.Os.LINUX, home)));
    }

    @Test
    void foldersWithoutTheMarkerAreIgnored(@TempDir Path home) {
        Tree.at(home).dir(CARBON + "/data/instances/NoMarker/instance/logs")
                .file(CARBON + "/data/instances/Real/instance.json", "{}")
                .dir(CARBON + "/data/instances/Real/instance/logs")
                .dir(CARBON + "/data/instances/OnlyRoot/logs")
                .file(CARBON + "/data/instances/OnlyRoot/instance.json", "{}")
                .dir(LEGACY + "/instances/NoCfg/logs")
                .file(LEGACY + "/instances/OldReal/config.json", "{}")
                .dir(LEGACY + "/instances/OldReal/logs");
        assertEquals(List.of("Real", "OldReal"), labels(find(locator, env(Env.Os.LINUX, home))));
    }

    @Test
    void launcherLogFilesDoNotChangeTheResult(@TempDir Path home) {
        Tree.at(home).file(CARBON + "/data/instances/C/instance.json", "{}")
                .log(CARBON + "/data/instances/C/instance/logs", "launcher_log.txt", "x")
                .log(CARBON + "/data/instances/C/instance/logs", "console.log", "x");
        assertEquals(List.of(home.resolve(CARBON + "/data/instances/C/instance/logs")),
                logDirs(find(locator, env(Env.Os.LINUX, home))));
    }

    @Test
    void followsRuntimePathOverride(@TempDir Path home, @TempDir Path other) {
        Tree.at(other).file("instances/X/instance.json", "{}").dir("instances/X/instance/logs");
        Tree.at(home).file(CARBON + "/runtime_path_override", other.toString() + "\n")
                .file(CARBON + "/data/instances/Own/instance.json", "{}")
                .dir(CARBON + "/data/instances/Own/instance/logs");
        assertEquals(List.of("Own", "X"), labels(find(locator, env(Env.Os.LINUX, home))));
    }

    @Test
    void followsLegacyOverrideData(@TempDir Path home, @TempDir Path other) {
        Tree.at(other).file("instances/Y/config.json", "{}").dir("instances/Y/logs");
        Tree.at(home).file(LEGACY + "/override.data", "  " + other + "  \n")
                .file(LEGACY + "/instances/Own/config.json", "{}").dir(LEGACY + "/instances/Own/logs");
        List<Source> sources = find(locator, env(Env.Os.LINUX, home));
        assertEquals(List.of("Own", "Y"), labels(sources));
        assertEquals(other.resolve("instances/Y/logs"), sources.get(1).logDir());
    }

    @Test
    void relativePointerResolvesAgainstTheLauncherRoot(@TempDir Path home) {
        Tree.at(home).file(CARBON + "/runtime_path_override", "../shared")
                .file(".local/share/shared/instances/Extra/instance.json", "{}")
                .dir(".local/share/shared/instances/Extra/instance/logs");
        assertEquals(List.of("Extra"), labels(find(locator, env(Env.Os.LINUX, home))));
    }

    private void hostile(Path home, String pointerFile, String content, List<String> expected) {
        Tree.at(home).file("plain.txt", "x")
                .file(CARBON + "/data/instances/Main/instance.json", "{}")
                .dir(CARBON + "/data/instances/Main/instance/logs")
                .file(LEGACY + "/instances/Old/config.json", "{}")
                .dir(LEGACY + "/instances/Old/logs")
                .file(".local/share/shared/instances/Extra/instance.json", "{}")
                .dir(".local/share/shared/instances/Extra/instance/logs")
                .file(".local/share/shared/instances/Extra/config.json", "{}")
                .dir(".local/share/shared/instances/Extra/logs")
                .file(pointerFile, content);
        assertEquals(expected, labels(find(locator, env(Env.Os.LINUX, home))), content);
    }

    @Test
    void hostileRuntimePathValuesKeepTheDefaultFolders(@TempDir Path home) {
        List<String> base = List.of("Main", "Old");
        String file = CARBON + "/runtime_path_override";
        hostile(home, file, "", base);
        hostile(home, file, "   \n  ", base);
        hostile(home, file, "rel", base);
        hostile(home, file, "..", base);
        hostile(home, file, "../x", base);
        hostile(home, file, "/nope/absent", base);
        hostile(home, file, home.resolve("plain.txt").toString(), base);
        hostile(home, file, "{not json\n\0\0garbage", base);
        hostile(home, file, "../shared", List.of("Main", "Extra", "Old"));
        hostile(home, file, "../shared\n" + "x".repeat(5 << 20), base);
    }

    @Test
    void hostileLegacyOverrideValuesKeepTheDefaultFolders(@TempDir Path home) {
        List<String> base = List.of("Main", "Old");
        String file = LEGACY + "/override.data";
        hostile(home, file, "", base);
        hostile(home, file, " ", base);
        hostile(home, file, "rel", base);
        hostile(home, file, "..", base);
        hostile(home, file, "/nope/absent", base);
        hostile(home, file, home.resolve("plain.txt").toString(), base);
        hostile(home, file, "\0\0garbage", base);
        hostile(home, file, "../shared", List.of("Main", "Old"));
        hostile(home, file, "../../.local/share/shared", List.of("Main", "Old", "Extra"));
        hostile(home, file, "/" + "x".repeat(5 << 20), base);
    }

    @Test
    void missingRootGivesNothing(@TempDir Path home) {
        for (Env.Os os : Env.Os.values()) {
            assertTrue(find(locator, env(os, home)).isEmpty());
        }
    }
}
