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
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BestEffortLocatorTest {
    private static BestEffortLocator named(String name) {
        return BestEffortLocator.all().stream().filter(locator -> locator.name().equals(name)).findFirst().orElseThrow();
    }

    private static String bait(Path folder) {
        String path = folder.toString().replace("\\", "\\\\");
        return "{\"mcPath\":\"" + path + "\",\"gameDirectory\":\"" + path + "\",\"data_dir\":\"" + path
                + "\",\"directory\":\"" + path + "\",\"instanceLocation\":\"" + path + "\",\"client_mc_path\":\"" + path
                + "\",\"custom_game_directory\":\"" + path + "\",\"profiles\":{\"x\":{\"gameDir\":\"" + path + "\"}}}";
    }

    @Test
    void everyEntryIsBestEffortAndOpensNoPointer(@TempDir Path home, @TempDir Path baitDir) throws IOException {
        Tree.at(baitDir).dir("logs").dir("versions/v/logs").dir("home/x/logs");
        Set<String> names = new HashSet<>();
        for (BestEffortLocator locator : BestEffortLocator.all()) {
            assertTrue(locator.bestEffort(), locator.name());
            assertTrue(names.add(locator.name()), locator.name());
            for (Env.Os os : Env.Os.values()) {
                Env env = env(os, home);
                for (Path root : locator.defaultRoots(env)) {
                    for (String file : List.of("settings.json", "launcher.json", "launcher_profiles.json", "instances.json",
                            "config.v1.json", "legacy.properties", "root", "installedPacks", "instance.cfg")) {
                        Tree.at(root).file(file, bait(baitDir) + "\nminecraft.gamedir=" + baitDir + "\n" + baitDir);
                    }
                }
                for (Source source : find(locator, env)) {
                    assertFalse(source.logDir().startsWith(baitDir), locator.name() + " " + source.logDir());
                    assertTrue(source.bestEffort(), locator.name());
                    assertEquals(locator.name(), source.launcher());
                }
            }
        }
        Path source = Path.of(System.getProperty("user.dir"));
        while (!Files.exists(source.resolve("settings.gradle"))) {
            source = source.getParent();
        }
        String text = Files.readString(source.resolve("src/main/java/com/wrapped/scan/locators/BestEffortLocator.java"));
        assertFalse(text.contains("pointer"));
        assertFalse(text.contains("Pointer"));
    }

    @Test
    void entriesCoverTheDocumentedClients() {
        assertEquals(List.of("Badlion Client", "TLauncher", "SKlauncher", "Salwyrr", "PCL", "NoRisk Client", "LabyMod 3",
                "PvPLounge"), BestEffortLocator.all().stream().map(BestEffortLocator::name).toList());
    }

    @Test
    void badlionReadsOnlyTheGameLogFolder(@TempDir Path home) {
        Path mc = roaming(home).resolve(".minecraft");
        Tree.at(home).dir("AppData/Roaming/.minecraft/logs/blclient/minecraft")
                .dir("AppData/Roaming/.minecraft/logs/blclient/chat").dir("AppData/Roaming/.minecraft/logs/blclient/js");
        BestEffortLocator badlion = named("Badlion Client");
        List<Source> sources = find(badlion, env(Env.Os.WINDOWS, home));
        assertEquals(List.of(mc.resolve("logs/blclient/minecraft")), logDirs(sources));
        assertEquals(Optional.of(mc), sources.get(0).gameDir());
        assertEquals("Badlion Client", sources.get(0).label());
        assertEquals(List.of(home.resolve("Library/Application Support/minecraft/logs/blclient/minecraft")),
                badlion.defaultRoots(env(Env.Os.MAC, home)));
        assertEquals(List.of(home.resolve(".minecraft/logs/blclient/minecraft")),
                badlion.defaultRoots(env(Env.Os.LINUX, home)));
    }

    @Test
    void sharedMinecraftClientsReadLogsAndVersionLogs(@TempDir Path home) {
        Tree.at(home).dir("AppData/Roaming/.minecraft/logs").dir("AppData/Roaming/.minecraft/versions/v/logs")
                .dir("AppData/Roaming/.minecraft/versions/none");
        Path mc = roaming(home).resolve(".minecraft");
        for (String name : List.of("TLauncher", "LabyMod 3", "PCL")) {
            List<Source> sources = find(named(name), env(Env.Os.WINDOWS, home));
            assertEquals(List.of(mc.resolve("logs"), mc.resolve("versions/v/logs")), logDirs(sources), name);
            assertEquals(List.of(".minecraft", "v"), labels(sources), name);
            assertEquals(Optional.of(mc), sources.get(0).gameDir(), name);
        }
    }

    @Test
    void pclIsWindowsOnly(@TempDir Path home) {
        Tree.at(home).dir(".minecraft/logs").dir("Library/Application Support/minecraft/logs");
        assertTrue(find(named("PCL"), env(Env.Os.LINUX, home)).isEmpty());
        assertTrue(find(named("PCL"), env(Env.Os.MAC, home)).isEmpty());
    }

    @Test
    void sklauncherAlsoReadsInstanceAndProfileFolders(@TempDir Path home) {
        Tree.at(home).dir(".minecraft/logs").dir(".minecraft/versions/v/logs").dir(".minecraft/instances/Pack_One/logs")
                .dir(".minecraft/instances/NoLogs").dir(".minecraft/skprofiles/prof/logs");
        List<Source> sources = find(named("SKlauncher"), env(Env.Os.LINUX, home));
        Path mc = home.resolve(".minecraft");
        assertEquals(List.of(mc.resolve("logs"), mc.resolve("versions/v/logs"), mc.resolve("instances/Pack_One/logs"),
                mc.resolve("skprofiles/prof/logs")), logDirs(sources));
        assertEquals(List.of(".minecraft", "v", "Pack_One", "prof"), labels(sources));
        assertEquals(Optional.of(mc.resolve("instances/Pack_One")), sources.get(2).gameDir());
    }

    @Test
    void pvpLoungeReadsItsOwnLogFolder(@TempDir Path home) {
        BestEffortLocator lounge = named("PvPLounge");
        assertEquals(List.of(roaming(home).resolve(".pvplounge/logs")), lounge.defaultRoots(env(Env.Os.WINDOWS, home)));
        assertEquals(List.of(home.resolve("Library/Application Support/.pvplounge/logs")),
                lounge.defaultRoots(env(Env.Os.MAC, home)));
        assertEquals(List.of(home.resolve(".pvplounge/logs")), lounge.defaultRoots(env(Env.Os.LINUX, home)));
        Tree.at(home).dir(".pvplounge/logs");
        assertEquals(List.of(home.resolve(".pvplounge/logs")), logDirs(find(lounge, env(Env.Os.LINUX, home))));
    }

    @Test
    void salwyrrRootsPerOs(@TempDir Path home) {
        BestEffortLocator salwyrr = named("Salwyrr");
        assertEquals(List.of(home.resolve(".Salwyrr"), roaming(home).resolve(".Salwyrr")),
                salwyrr.defaultRoots(env(Env.Os.WINDOWS, home)));
        assertEquals(List.of(home.resolve("Salwyrr")), salwyrr.defaultRoots(env(Env.Os.MAC, home)));
        assertEquals(List.of(home.resolve(".Salwyrr")), salwyrr.defaultRoots(env(Env.Os.LINUX, home)));
        Tree.at(home).dir(".Salwyrr/logs").dir(".Salwyrr/instances/1.20/logs").dir(".Salwyrr/instances/1.8/mods");
        List<Source> sources = find(salwyrr, env(Env.Os.LINUX, home));
        assertEquals(List.of(home.resolve(".Salwyrr/logs"), home.resolve(".Salwyrr/instances/1.20/logs")),
                logDirs(sources));
        assertEquals(List.of(".Salwyrr", "1.20"), labels(sources));
    }

    @Test
    void noRiskReadsSharedAndGroupProfiles(@TempDir Path home) {
        BestEffortLocator noRisk = named("NoRisk Client");
        Path profiles = roaming(home).resolve("norisk/NoRiskClientV3/data/profiles");
        Tree.at(home).dir("AppData/Roaming/norisk/NoRiskClientV3/data/profiles/noriskclient/new/logs")
                .dir("AppData/Roaming/norisk/NoRiskClientV3/data/profiles/noriskclient/legacy")
                .dir("AppData/Roaming/norisk/NoRiskClientV3/data/profiles/groups/g1/logs")
                .dir("AppData/Roaming/norisk/NoRiskClientV3/data/profiles/groups/g2");
        List<Source> sources = find(noRisk, env(Env.Os.WINDOWS, home));
        assertEquals(List.of(profiles.resolve("groups/g1/logs"), profiles.resolve("noriskclient/new/logs")),
                logDirs(sources));
        assertEquals(List.of("g1", "new"), labels(sources));
        assertTrue(noRisk.defaultRoots(env(Env.Os.MAC, home)).contains(
                home.resolve("Library/Application Support/gg.norisk.NoRiskClientV3/profiles")));
        assertTrue(noRisk.defaultRoots(env(Env.Os.LINUX, home)).contains(
                home.resolve(".local/share/noriskclientv3/profiles")));
    }

    @Test
    void missingFoldersGiveNothing(@TempDir Path home) {
        for (BestEffortLocator locator : BestEffortLocator.all()) {
            for (Env.Os os : Env.Os.values()) {
                assertTrue(find(locator, env(os, home)).isEmpty(), locator.name());
            }
        }
    }
}
