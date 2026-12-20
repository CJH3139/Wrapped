package com.wrapped.scan.locators;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wrapped.scan.Env;
import com.wrapped.scan.PointerReader;
import com.wrapped.scan.ScanFiles;
import com.wrapped.scan.Source;
import com.wrapped.scan.Tree;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MultiMcLocatorTest {
    private static MultiMcLocator launcher(String name) {
        return MultiMcLocator.family().stream().filter(l -> l.name().equals(name)).findFirst().orElseThrow();
    }

    private static Env env(Env.Os os, Path home) {
        return new Env(os, home, Map.of(), home, home, Optional.empty());
    }

    private static List<Source> find(MultiMcLocator locator, Env env) {
        return locator.find(env, new ScanFiles(env));
    }

    private static List<Path> logDirs(List<Source> sources) {
        return sources.stream().map(Source::logDir).toList();
    }

    @Test
    void familyHasEightNamedLaunchers() {
        assertEquals(List.of("Prism Launcher", "MultiMC", "PolyMC", "UltimMC", "Fjord Launcher", "ElyPrism Launcher",
                "Freesm Launcher", "ManyMC"), MultiMcLocator.family().stream().map(MultiMcLocator::name).toList());
        assertTrue(MultiMcLocator.family().stream().noneMatch(MultiMcLocator::bestEffort));
    }

    @Test
    void prismWindowsDefaultTree(@TempDir Path home) {
        Tree.at(home).file("AppData/Roaming/PrismLauncher/instances/One/instance.cfg", "name=One")
                .dir("AppData/Roaming/PrismLauncher/instances/One/minecraft/logs");
        Env env = env(Env.Os.WINDOWS, home);
        Path root = home.resolve("AppData").resolve("Roaming").resolve("PrismLauncher");
        assertEquals(List.of(root), launcher("Prism Launcher").defaultRoots(env));
        List<Source> sources = find(launcher("Prism Launcher"), env);
        assertEquals(1, sources.size());
        Path instance = root.resolve("instances").resolve("One");
        assertEquals(instance.resolve("minecraft").resolve("logs"), sources.get(0).logDir());
        assertEquals(Optional.of(instance.resolve("minecraft")), sources.get(0).gameDir());
        assertEquals("One", sources.get(0).label());
        assertEquals("Prism Launcher", sources.get(0).launcher());
    }

    @Test
    void prismMacDefaultTree(@TempDir Path home) {
        String base = "Library/Application Support/PrismLauncher/instances/One";
        Tree.at(home).file(base + "/instance.cfg", "").dir(base + "/minecraft/logs");
        Env env = env(Env.Os.MAC, home);
        assertEquals(List.of(home.resolve("Library").resolve("Application Support").resolve("PrismLauncher")),
                launcher("Prism Launcher").defaultRoots(env));
        assertEquals(1, find(launcher("Prism Launcher"), env).size());
    }

    @Test
    void prismLinuxDefaultTreeIncludesFlatpakAndSnap(@TempDir Path home) {
        Env env = env(Env.Os.LINUX, home);
        assertEquals(List.of(
                home.resolve(".local").resolve("share").resolve("PrismLauncher"),
                home.resolve(".var").resolve("app").resolve("org.prismlauncher.PrismLauncher").resolve("data").resolve("PrismLauncher"),
                home.resolve("snap").resolve("prismlauncher").resolve("common")),
                launcher("Prism Launcher").defaultRoots(env));
        String flat = ".var/app/org.prismlauncher.PrismLauncher/data/PrismLauncher/instances/F";
        Tree.at(home).file(".local/share/PrismLauncher/instances/N/instance.cfg", "")
                .dir(".local/share/PrismLauncher/instances/N/minecraft/logs")
                .file(flat + "/instance.cfg", "").dir(flat + "/minecraft/logs");
        assertEquals(List.of("N", "F"), find(launcher("Prism Launcher"), env).stream().map(Source::label).toList());
    }

    @Test
    void multiMcWindowsDefaultTree(@TempDir Path home) {
        Tree.at(home).file("Desktop/MultiMC/instances/Old/instance.cfg", "")
                .dir("Desktop/MultiMC/instances/Old/.minecraft/logs");
        Env env = env(Env.Os.WINDOWS, home);
        assertEquals(List.of(home.resolve("MultiMC"), home.resolve("Desktop").resolve("MultiMC"),
                home.resolve("Downloads").resolve("MultiMC")), launcher("MultiMC").defaultRoots(env));
        List<Source> sources = find(launcher("MultiMC"), env);
        assertEquals(List.of(home.resolve("Desktop/MultiMC/instances/Old/.minecraft/logs")), logDirs(sources));
        assertEquals("MultiMC", sources.get(0).launcher());
    }

    @Test
    void multiMcMacAndLinuxRoots(@TempDir Path home) {
        assertEquals(List.of(Path.of("/Applications/MultiMC.app/Data"),
                home.resolve("Applications").resolve("MultiMC.app").resolve("Data")),
                launcher("MultiMC").defaultRoots(env(Env.Os.MAC, home)));
        assertEquals(List.of(home.resolve(".local/share/multimc"), home.resolve(".local/share/MultiMC")),
                launcher("MultiMC").defaultRoots(env(Env.Os.LINUX, home)));
    }

    @Test
    void polyMcLinuxPutsLegacyLowercaseFirst(@TempDir Path home) {
        assertEquals(List.of(home.resolve(".local/share/polymc"), home.resolve(".local/share/PolyMC"),
                home.resolve(".var/app/org.polymc.PolyMC/data/PolyMC")),
                launcher("PolyMC").defaultRoots(env(Env.Os.LINUX, home)));
    }

    @Test
    void forkRootsUseTheirOwnFolderNames(@TempDir Path home) {
        Env env = env(Env.Os.WINDOWS, home);
        Path roaming = home.resolve("AppData").resolve("Roaming");
        assertEquals(List.of(roaming.resolve("FjordLauncher")), launcher("Fjord Launcher").defaultRoots(env));
        assertEquals(List.of(roaming.resolve("ElyPrismLauncher")), launcher("ElyPrism Launcher").defaultRoots(env));
        assertEquals(List.of(roaming.resolve("FreesmLauncher")), launcher("Freesm Launcher").defaultRoots(env));
        assertEquals(List.of(roaming.resolve("ManyMC")), launcher("ManyMC").defaultRoots(env));
        assertEquals(List.of(roaming.resolve("PolyMC")), launcher("PolyMC").defaultRoots(env));
        assertEquals(List.of(home.resolve("UltimMC"), home.resolve("Desktop").resolve("UltimMC"),
                home.resolve("Downloads").resolve("UltimMC")), launcher("UltimMC").defaultRoots(env));
    }

    @Test
    void followsInstanceDirOnAnotherDrive(@TempDir Path home, @TempDir Path other) {
        Tree.at(other).file("games/Pack/instance.cfg", "").dir("games/Pack/minecraft/logs");
        Tree.at(home).dir(".local/share/PrismLauncher").file(".local/share/PrismLauncher/prismlauncher.cfg",
                "[General]\nInstanceDir=" + other.resolve("games").toString().replace("\\", "\\\\") + "\n");
        List<Source> sources = find(launcher("Prism Launcher"), env(Env.Os.LINUX, home));
        assertEquals(List.of(other.resolve("games/Pack/minecraft/logs")), logDirs(sources));
    }

    @Test
    void followsRelativeInstanceDir(@TempDir Path home) {
        Tree.at(home).file(".local/share/PrismLauncher/prismlauncher.cfg", "InstanceDir=../shared\n")
                .file(".local/share/shared/Pack/instance.cfg", "").dir(".local/share/shared/Pack/minecraft/logs")
                .file(".local/share/PrismLauncher/instances/Own/instance.cfg", "")
                .dir(".local/share/PrismLauncher/instances/Own/minecraft/logs");
        List<Source> sources = find(launcher("Prism Launcher"), env(Env.Os.LINUX, home));
        assertEquals(List.of("Own", "Pack"), sources.stream().map(Source::label).toList());
    }

    @Test
    void followsAdditionalInstanceDirs(@TempDir Path home, @TempDir Path other) {
        Tree.at(other).file("a/A1/instance.cfg", "").dir("a/A1/minecraft/logs")
                .file("b/B1/instance.cfg", "").dir("b/B1/.minecraft/logs");
        Tree.at(home).file(".local/share/PrismLauncher/instances/Main/instance.cfg", "")
                .dir(".local/share/PrismLauncher/instances/Main/minecraft/logs");
        String a = other.resolve("a").toString().replace("\\", "\\\\\\\\");
        String b = other.resolve("b").toString().replace("\\", "\\\\\\\\");
        Tree.at(home).file(".local/share/PrismLauncher/prismlauncher.cfg",
                "[General]\nAdditionalInstanceDirs=\"[\\\"" + a + "\\\",\\\"" + b + "\\\"]\"\n");
        List<Source> sources = find(launcher("Prism Launcher"), env(Env.Os.LINUX, home));
        assertEquals(List.of("Main", "A1", "B1"), sources.stream().map(Source::label).toList());
    }

    @Test
    void followsAdditionalInstanceDirsAsPlainList(@TempDir Path home, @TempDir Path other) {
        Tree.at(other).file("a/A1/instance.cfg", "").dir("a/A1/minecraft/logs")
                .file("b/B1/instance.cfg", "").dir("b/B1/minecraft/logs");
        Tree.at(home).dir(".local/share/PrismLauncher").file(".local/share/PrismLauncher/prismlauncher.cfg",
                "AdditionalInstanceDirs=" + other.resolve("a") + ", " + other.resolve("b") + "\n");
        List<Source> sources = find(launcher("Prism Launcher"), env(Env.Os.LINUX, home));
        assertEquals(List.of("A1", "B1"), sources.stream().map(Source::label).toList());
    }

    @Test
    void ignoresChildrenWithoutInstanceCfg(@TempDir Path home) {
        Tree.at(home).dir(".local/share/PrismLauncher/instances/NoCfg/minecraft/logs")
                .dir(".local/share/PrismLauncher/instances/instance.cfg/minecraft/logs")
                .file(".local/share/PrismLauncher/instances/instgroups.json", "{}")
                .file(".local/share/PrismLauncher/instances/Real/instance.cfg", "")
                .dir(".local/share/PrismLauncher/instances/Real/minecraft/logs");
        List<Source> sources = find(launcher("Prism Launcher"), env(Env.Os.LINUX, home));
        assertEquals(List.of("Real"), sources.stream().map(Source::label).toList());
    }

    @Test
    void findsBothMinecraftAndDotMinecraft(@TempDir Path home) {
        String base = ".local/share/PrismLauncher/instances/Both";
        Tree.at(home).file(base + "/instance.cfg", "").dir(base + "/minecraft/logs").dir(base + "/.minecraft/logs");
        Path instance = home.resolve(base);
        List<Source> sources = find(launcher("Prism Launcher"), env(Env.Os.LINUX, home));
        assertEquals(List.of(instance.resolve("minecraft").resolve("logs"), instance.resolve(".minecraft").resolve("logs")),
                logDirs(sources));
        assertEquals(List.of(Optional.of(instance.resolve("minecraft")), Optional.of(instance.resolve(".minecraft"))),
                sources.stream().map(Source::gameDir).toList());
    }

    @Test
    void forkReadsFallbackCfgName(@TempDir Path home, @TempDir Path other) {
        Tree.at(other).file("x/Pack/instance.cfg", "").dir("x/Pack/minecraft/logs");
        Tree.at(home).dir(".local/share/FjordLauncher").file(".local/share/FjordLauncher/prismlauncher.cfg",
                "InstanceDir=" + other.resolve("x").toString().replace("\\", "\\\\") + "\n");
        List<Source> sources = find(launcher("Fjord Launcher"), env(Env.Os.LINUX, home));
        assertEquals(List.of("Pack"), sources.stream().map(Source::label).toList());
        assertEquals("Fjord Launcher", sources.get(0).launcher());
    }

    @Test
    void missingRootGivesNothing(@TempDir Path home) {
        for (MultiMcLocator locator : MultiMcLocator.family()) {
            for (Env.Os os : Env.Os.values()) {
                assertTrue(find(locator, env(os, home)).isEmpty());
            }
        }
    }

    @Test
    void cfgWithProxyPasswordKeepsNothingButFolders(@TempDir Path home, @TempDir Path other) throws IOException {
        String cfg = "[General]\nProxyPass=hunter2\nProxyUser=bob\nInstanceDir=" + other.resolve("x").toString().replace("\\", "\\\\")
                + "\nAdditionalInstanceDirs=\"[]\"\nJavaPath=/usr/bin/java\n";
        Map<String, String> read = PointerReader.keyValue(new StringReader(cfg), MultiMcLocator.KEYS);
        assertEquals(java.util.Set.of("InstanceDir", "AdditionalInstanceDirs"), read.keySet());
        assertFalse(read.toString().contains("hunter2"));
        Tree.at(other).file("x/Pack/instance.cfg", "").dir("x/Pack/minecraft/logs");
        Tree.at(home).dir(".local/share/PrismLauncher").file(".local/share/PrismLauncher/prismlauncher.cfg", cfg);
        Env env = env(Env.Os.LINUX, home);
        Path cfgFile = home.resolve(".local/share/PrismLauncher/prismlauncher.cfg");
        assertEquals(read, new ScanFiles(env).pointerKeys(cfgFile, MultiMcLocator.KEYS));
        for (Source source : find(launcher("Prism Launcher"), env)) {
            assertFalse(source.toString().contains("hunter2"));
        }
    }

    private static List<Path> hostileCase(Path home, Env.Os os, String data, String value, List<String> expectedLabels) {
        Tree.at(home).file("plain.txt", "x")
                .file(data + "/PrismLauncher/instances/Main/instance.cfg", "")
                .dir(data + "/PrismLauncher/instances/Main/minecraft/logs")
                .file(data + "/shared/Extra/instance.cfg", "")
                .dir(data + "/shared/Extra/minecraft/logs");
        String escaped = value.replace("\\", "\\\\");
        Tree.at(home).file(data + "/PrismLauncher/prismlauncher.cfg",
                "InstanceDir=" + escaped + "\nAdditionalInstanceDirs=" + escaped + "\n");
        Env env = new Env(os, home, Map.of(), home, home, Optional.empty());
        ScanFiles files = new ScanFiles(env);
        List<Path> touched = new ArrayList<>();
        Tree.trace(files, (operation, path) -> touched.add(path));
        assertEquals(expectedLabels, launcher("Prism Launcher").find(env, files).stream().map(Source::label).toList(),
                value);
        return touched;
    }

    private static void assertNoNetworkLookup(List<Path> touched, String value) {
        assertFalse(touched.isEmpty(), value);
        for (Path path : touched) {
            String text = path.toString();
            boolean network = text.length() >= 2 && "/\\".indexOf(text.charAt(0)) >= 0 && "/\\".indexOf(text.charAt(1)) >= 0;
            assertFalse(network, value + " " + text);
        }
    }

    @Test
    void networkPathValuesAreNeverLookedUp(@TempDir Path home) {
        for (String value : List.of("//nas/share", "//nas/share/instances", "\\\\nas\\share", "/\\nas\\share")) {
            assertNoNetworkLookup(hostileCase(home, Env.Os.LINUX, ".local/share", value, List.of("Main")), value);
        }
    }

    @Test
    void hostileInstanceDirValuesKeepTheDefaultFolder(@TempDir Path home) {
        List<String> main = List.of("Main");
        hostileCase(home, Env.Os.LINUX, ".local/share", "", main);
        hostileCase(home, Env.Os.LINUX, ".local/share", "   ", main);
        hostileCase(home, Env.Os.LINUX, ".local/share", "rel", main);
        hostileCase(home, Env.Os.LINUX, ".local/share", "../x", main);
        hostileCase(home, Env.Os.LINUX, ".local/share", "../shared", List.of("Main", "Extra"));
        hostileCase(home, Env.Os.LINUX, ".local/share", "/nope/absent", main);
        hostileCase(home, Env.Os.LINUX, ".local/share", home.resolve("plain.txt").toString(), main);
    }

    @Test
    void windowsStyleHostileValuesKeepTheDefaultFolder(@TempDir Path home) {
        org.junit.jupiter.api.Assumptions.assumeTrue(System.getProperty("os.name").toLowerCase().contains("win"));
        hostileCase(home, Env.Os.WINDOWS, "AppData/Roaming", "Z:\\nope", List.of("Main"));
        for (String value : List.of("\\\\nas\\share", "//nas/share", "\\\\?\\UNC\\nas\\share", "\\/nas\\share")) {
            assertNoNetworkLookup(hostileCase(home, Env.Os.WINDOWS, "AppData/Roaming", value, List.of("Main")), value);
        }
    }

    @Test
    void onlyTheFirstExistingCfgIsRead(@TempDir Path home, @TempDir Path other) {
        Tree.at(other).file("old/Stale/instance.cfg", "").dir("old/Stale/minecraft/logs");
        Tree.at(home).file(".local/share/FjordLauncher/fjordlauncher.cfg", "[General]\nConfigVersion=1.3\n")
                .file(".local/share/FjordLauncher/prismlauncher.cfg",
                        "InstanceDir=" + other.resolve("old").toString().replace("\\", "\\\\") + "\n")
                .file(".local/share/FjordLauncher/instances/Now/instance.cfg", "")
                .dir(".local/share/FjordLauncher/instances/Now/minecraft/logs");
        List<Source> sources = find(launcher("Fjord Launcher"), env(Env.Os.LINUX, home));
        assertEquals(List.of("Now"), sources.stream().map(Source::label).toList());
    }

    @Test
    void plainListDropsBlankEntries(@TempDir Path home, @TempDir Path other) {
        Tree.at(other).file("a/A1/instance.cfg", "").dir("a/A1/minecraft/logs")
                .file("b/B1/instance.cfg", "").dir("b/B1/minecraft/logs");
        Tree.at(home).dir(".local/share/PrismLauncher").file(".local/share/PrismLauncher/prismlauncher.cfg",
                "AdditionalInstanceDirs=" + other.resolve("a") + ", , " + other.resolve("b") + ",\n");
        List<Source> sources = find(launcher("Prism Launcher"), env(Env.Os.LINUX, home));
        assertEquals(List.of("A1", "B1"), sources.stream().map(Source::label).toList());
    }

    @Test
    void hostileAdditionalDirsDoNotThrow(@TempDir Path home) {
        Tree.at(home).file(".local/share/PrismLauncher/instances/Main/instance.cfg", "")
                .dir(".local/share/PrismLauncher/instances/Main/minecraft/logs");
        for (String value : List.of("[", "[1,2", "[null,{},[]]", "\"[\\\"\\\"]\"", ", , ,", "[\"a\\u0000b\"]")) {
            Tree.at(home).file(".local/share/PrismLauncher/prismlauncher.cfg", "AdditionalInstanceDirs=" + value + "\n");
            assertEquals(1, find(launcher("Prism Launcher"), env(Env.Os.LINUX, home)).size(), value);
        }
    }
}
