package com.wrapped.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RunningGameTest {
    private static Env env(Path home, Path gameDir, Map<String, String> vars) {
        return new Env(Env.Os.WINDOWS, home, vars, gameDir, gameDir, Optional.empty());
    }

    private static List<Source> find(Env env) {
        return RunningGame.find(env, new ScanFiles(env));
    }

    private static List<Path> logDirs(List<Source> sources) {
        return sources.stream().map(Source::logDir).toList();
    }

    private static Path elsewhere(Path home) {
        return home.resolve("run").resolve("a").resolve("b").resolve("c").resolve("game");
    }

    @Test
    void walkUpDepthIsFour() {
        assertEquals(4, RunningGame.WALK_UP);
    }

    @Test
    void findsSiblingPrismInstancesFromInstDir(@TempDir Path home) {
        Tree.at(home).file("Custom/Prism/instances/A/instance.cfg", "")
                .dir("Custom/Prism/instances/A/minecraft/logs")
                .file("Custom/Prism/instances/B/instance.cfg", "")
                .dir("Custom/Prism/instances/B/.minecraft/logs")
                .dir("Custom/Prism/instances/C/minecraft/logs");
        Path instances = home.resolve("Custom/Prism/instances");
        Env env = env(home, elsewhere(home), Map.of("INST_DIR", instances.resolve("A").toString()));
        List<Source> sources = find(env);
        assertEquals(List.of(instances.resolve("A/minecraft/logs"), instances.resolve("B/.minecraft/logs")), logDirs(sources));
        assertEquals(List.of("Prism Launcher", "Prism Launcher"), sources.stream().map(Source::launcher).toList());
        assertEquals(List.of("A", "B"), sources.stream().map(Source::label).toList());
        assertEquals(Optional.of(instances.resolve("A/minecraft")), sources.get(0).gameDir());
    }

    @Test
    void instDirNamesTheLauncherFromTheCfgBesideIt(@TempDir Path home) {
        Tree.at(home).file("Tools/MultiMC/multimc.cfg", "InstanceDir=instances")
                .file("Tools/MultiMC/instances/A/instance.cfg", "")
                .dir("Tools/MultiMC/instances/A/.minecraft/logs")
                .file("Tools/Fjord/fjordlauncher.cfg", "")
                .file("Tools/Fjord/prismlauncher.cfg", "")
                .file("Tools/Fjord/instances/F/instance.cfg", "")
                .dir("Tools/Fjord/instances/F/minecraft/logs");
        Env multi = env(home, elsewhere(home), Map.of("INST_DIR", home.resolve("Tools/MultiMC/instances/A").toString()));
        assertEquals(List.of("MultiMC"), find(multi).stream().map(Source::launcher).toList());
        Env fjord = env(home, elsewhere(home), Map.of("INST_DIR", home.resolve("Tools/Fjord/instances/F").toString()));
        assertEquals(List.of("Fjord Launcher"), find(fjord).stream().map(Source::launcher).toList());
    }

    @Test
    void badInstDirFindsNothingAndDoesNotThrow(@TempDir Path home) {
        Tree.at(home).file("file.txt", "x");
        for (String value : List.of("", "   ", "relative/dir", home.resolve("missing/A").toString(),
                home.resolve("file.txt").toString(), "C:\\")) {
            assertEquals(List.of(), find(env(home, elsewhere(home), Map.of("INST_DIR", value))), value);
        }
    }

    @Test
    void findsPortableMultiMcByWalkingUp(@TempDir Path home) {
        Tree.at(home).file("Games/MultiMC/multimc.cfg", "")
                .file("Games/MultiMC/instances/One/instance.cfg", "")
                .dir("Games/MultiMC/instances/One/.minecraft/logs")
                .file("Games/MultiMC/instances/Two/instance.cfg", "")
                .dir("Games/MultiMC/instances/Two/minecraft/logs");
        Path instances = home.resolve("Games/MultiMC/instances");
        List<Source> sources = find(env(home, instances.resolve("One/.minecraft"), Map.of()));
        assertEquals(List.of(instances.resolve("One/.minecraft/logs"), instances.resolve("Two/minecraft/logs")),
                logDirs(sources));
        assertEquals(List.of("MultiMC", "MultiMC"), sources.stream().map(Source::launcher).toList());
    }

    @Test
    void findsMovedModrinthRoot(@TempDir Path home) {
        Tree.at(home).dir("D/Moved/meta")
                .dir("D/Moved/profiles/P1/logs")
                .dir("D/Moved/profiles/P2/logs")
                .dir("D/Moved/profiles/P3/mods");
        Path profiles = home.resolve("D/Moved/profiles");
        List<Source> sources = find(env(home, profiles.resolve("P1"), Map.of()));
        assertEquals(List.of(profiles.resolve("P1/logs"), profiles.resolve("P2/logs")), logDirs(sources));
        assertEquals(List.of("Modrinth App", "Modrinth App"), sources.stream().map(Source::launcher).toList());
    }

    @Test
    void profilesWithoutMetaIsNotModrinth(@TempDir Path home) {
        Tree.at(home).dir("D/Moved/profiles/P1/logs").dir("D/Moved/profiles/P2/logs");
        assertEquals(List.of(), find(env(home, home.resolve("D/Moved/profiles/P1"), Map.of())));
    }

    @Test
    void findsMovedOneClientRoot(@TempDir Path home) {
        Tree.at(home).dir("E/OneClient/.minecraft/logs")
                .file("E/OneClient/clusters/Fabric/.instance.json", "{}")
                .dir("E/OneClient/clusters/Fabric/logs")
                .dir("E/OneClient/clusters/Stray/logs");
        Path data = home.resolve("E/OneClient");
        List<Path> expected = List.of(data.resolve(".minecraft/logs"), data.resolve("clusters/Fabric/logs"));
        List<Source> fromShared = find(env(home, data.resolve(".minecraft"), Map.of()));
        assertEquals(expected, logDirs(fromShared));
        assertEquals(List.of("OneClient", "OneClient"), fromShared.stream().map(Source::launcher).toList());
        assertEquals(expected, logDirs(find(env(home, data.resolve("clusters/Fabric"), Map.of()))));
    }

    @Test
    void findsMovedAtLauncherRoot(@TempDir Path home) {
        Tree.at(home).dir("G/ATL/configs").dir("G/ATL/libraries")
                .file("G/ATL/instances/Pack/instance.json", "{}")
                .dir("G/ATL/instances/Pack/logs")
                .file("G/ATL/instances/Other/instance.json", "{}")
                .dir("G/ATL/instances/Other/logs");
        Path instances = home.resolve("G/ATL/instances");
        List<Source> sources = find(env(home, instances.resolve("Pack"), Map.of()));
        assertEquals(List.of(instances.resolve("Other/logs"), instances.resolve("Pack/logs")), logDirs(sources));
        assertEquals(List.of("ATLauncher", "ATLauncher"), sources.stream().map(Source::launcher).toList());
    }

    @Test
    void failingBranchKeepsTheOthers(@TempDir Path home) {
        Tree.at(home).file("Custom/Prism/instances/A/instance.cfg", "")
                .dir("Custom/Prism/instances/A/minecraft/logs")
                .dir("D/Moved/meta")
                .dir("D/Moved/profiles/P1/logs");
        Path instances = home.resolve("Custom/Prism/instances");
        Path profiles = home.resolve("D/Moved/profiles");
        Env env = env(home, profiles.resolve("P1"), Map.of("INST_DIR", instances.resolve("A").toString()));
        List<Path> both = List.of(instances.resolve("A/minecraft/logs"), profiles.resolve("P1/logs"));
        assertEquals(both, logDirs(find(env)));
        assertEquals(List.of(profiles.resolve("P1/logs")), logDirs(failingOn(env, instances)));
        assertEquals(List.of(instances.resolve("A/minecraft/logs")), logDirs(failingOn(env, profiles)));
    }

    private static List<Source> failingOn(Env env, Path broken) {
        ScanFiles files = new ScanFiles(env);
        files.trace = (operation, path) -> {
            if (path.equals(broken)) {
                throw new IllegalStateException("broken " + operation);
            }
        };
        return RunningGame.find(env, files);
    }

    @Test
    void stopsAfterFourLevels(@TempDir Path home) {
        Tree.at(home).file("Deep/instances/X/instance.cfg", "")
                .dir("Deep/instances/X/minecraft/logs");
        Path instance = home.resolve("Deep/instances/X");
        List<Source> atFour = find(env(home, instance.resolve("a/b/c/d"), Map.of()));
        assertEquals(List.of(instance.resolve("minecraft/logs")), logDirs(atFour));
        assertTrue(find(env(home, instance.resolve("a/b/c/d/e"), Map.of())).isEmpty());
    }
}
