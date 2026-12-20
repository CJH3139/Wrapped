package com.wrapped.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wrapped.scan.locators.FeatherLocator;
import com.wrapped.scan.locators.OfficialLocator;
import com.wrapped.testsupport.Links;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DiscoveryTest {
    private record Fixed(String name, List<Source> sources) implements Locator {
        @Override
        public List<Path> defaultRoots(Env env) {
            return List.of();
        }

        @Override
        public List<Source> find(Env env, ScanFiles files) {
            return sources;
        }
    }

    private record Throwing(String name) implements Locator {
        @Override
        public List<Path> defaultRoots(Env env) {
            throw new IllegalStateException("broken roots");
        }

        @Override
        public List<Source> find(Env env, ScanFiles files) {
            throw new IllegalStateException("broken");
        }
    }

    private static Env env(Path home, Map<String, String> vars) {
        Path game = home.resolve("run/a/b/c/game");
        return new Env(Env.Os.WINDOWS, home, vars, game, game, Optional.empty());
    }

    private static Env env(Path home) {
        return env(home, Map.of());
    }

    private static Path roaming(Path home) {
        return home.resolve("AppData").resolve("Roaming");
    }

    private static List<Path> logDirs(List<Source> sources) {
        return sources.stream().map(Source::logDir).toList();
    }

    private static String feather(Path mcPath) {
        return "{\"mcPath\":\"" + mcPath.toString().replace("\\", "\\\\") + "\"}";
    }

    @Test
    void sameFolderFromTwoLocatorsAppearsOnce(@TempDir Path home) {
        Path minecraft = roaming(home).resolve(".minecraft");
        Tree.at(home).dir("AppData/Roaming/.minecraft/logs")
                .file("AppData/Roaming/.feather/settings.json", feather(minecraft));
        Env env = env(home);
        List<Source> feather = new FeatherLocator().find(env, new ScanFiles(env));
        assertEquals(List.of(minecraft.resolve("logs")), logDirs(feather));
        Discovery discovery = new Discovery(env, new ScanFiles(env), List.of(new OfficialLocator(), new FeatherLocator()));
        List<Source> sources = discovery.run(List.of());
        assertEquals(List.of(minecraft.resolve("logs")), logDirs(sources));
        assertEquals("Minecraft Launcher", sources.get(0).launcher());
    }

    @Test
    void linkedAndDirectPathsAreOneSource(@TempDir Path home) throws Exception {
        Tree.at(home).dir("Real/.minecraft/logs").dir("AppData/Roaming");
        Path real = home.resolve("Real/.minecraft");
        Path link = roaming(home).resolve(".minecraft");
        Assumptions.assumeTrue(Links.directoryLink(link, real), "links cannot be created here");
        Locator direct = new Fixed("Direct", List.of(new Source("Direct", false, real.resolve("logs"), Optional.of(real), "real")));
        Env env = env(home);
        Discovery discovery = new Discovery(env, new ScanFiles(env), List.of(new OfficialLocator(), direct));
        List<Source> sources = discovery.run(List.of());
        assertEquals(List.of(link.resolve("logs")), logDirs(sources));
        assertEquals("Minecraft Launcher", sources.get(0).launcher());
        List<Source> reversed = new Discovery(env, new ScanFiles(env), List.of(direct, new OfficialLocator())).run(List.of());
        assertEquals(List.of(real.resolve("logs")), logDirs(reversed));
    }

    @Test
    void duplicateGainsGameDir(@TempDir Path home) {
        Tree.at(home).dir("shared/logs");
        Path logs = home.resolve("shared/logs");
        Path game = home.resolve("shared");
        Locator first = new Fixed("First", List.of(new Source("First", false, logs, Optional.empty(), "one")));
        Locator second = new Fixed("Second", List.of(new Source("Second", false, logs, Optional.of(game), "two")));
        Env env = env(home);
        List<Source> sources = new Discovery(env, new ScanFiles(env), List.of(first, second)).run(List.of());
        assertEquals(List.of(new Source("First", false, logs, Optional.of(game), "one")), sources);
        Locator third = new Fixed("Third", List.of(new Source("Third", false, logs, Optional.of(home), "three")));
        List<Source> kept = new Discovery(env, new ScanFiles(env), List.of(second, third)).run(List.of());
        assertEquals(List.of(new Source("Second", false, logs, Optional.of(game), "two")), kept);
    }

    @Test
    void sandboxFindsNothingButAddedFolders(@TempDir Path home) {
        Tree.at(home).dir("AppData/Roaming/.minecraft/logs")
                .file("AppData/Roaming/PrismLauncher/instances/A/instance.cfg", "")
                .dir("AppData/Roaming/PrismLauncher/instances/A/minecraft/logs")
                .dir("Picked/logs");
        Env env = env(home, Map.of("INSIDE_MODRINTH_SANDBOX", "1"));
        Discovery discovery = new Discovery(env, new ScanFiles(env), Locators.all());
        assertEquals(List.of(), discovery.launchersPresent());
        List<Source> sources = discovery.run(List.of(home.resolve("Picked")));
        assertEquals(List.of(home.resolve("Picked/logs")), logDirs(sources));
        assertEquals("Added folder", sources.get(0).launcher());
        assertEquals(List.of(), discovery.run(List.of()));
    }

    @Test
    void launchersPresentOpensNothing(@TempDir Path home) {
        Tree.at(home).dir("AppData/Roaming/.minecraft/logs")
                .file("AppData/Roaming/.minecraft/launcher_profiles.json", "{}")
                .file("AppData/Roaming/PrismLauncher/prismlauncher.cfg", "")
                .file("AppData/Roaming/PrismLauncher/instances/A/instance.cfg", "")
                .dir("AppData/Roaming/PrismLauncher/instances/A/minecraft/logs")
                .dir("AppData/Roaming/ModrinthApp/profiles/P/logs");
        Env env = env(home);
        ScanFiles files = new ScanFiles(env);
        List<String> operations = new ArrayList<>();
        files.trace = (operation, path) -> operations.add(operation);
        assertEquals(List.of("Minecraft Launcher", "Prism Launcher", "Modrinth App"),
                new Discovery(env, files, Locators.all()).launchersPresent());
        assertFalse(operations.isEmpty());
        assertTrue(operations.stream().allMatch("isDirectory"::equals), operations.toString());
    }

    @Test
    void launchersPresentIgnoresTheRunningGamesOwnRoot(@TempDir Path home) {
        Tree.at(home).dir("AppData/Roaming/.minecraft/logs");
        Path minecraft = roaming(home).resolve(".minecraft");
        Env inOfficial = new Env(Env.Os.WINDOWS, home, Map.of(), minecraft, minecraft, Optional.empty());
        assertEquals(List.of(), new Discovery(inOfficial, new ScanFiles(inOfficial), Locators.all()).launchersPresent());
        Tree.at(home).dir("AppData/Roaming/PrismLauncher/instances");
        assertEquals(List.of("Prism Launcher"),
                new Discovery(inOfficial, new ScanFiles(inOfficial), Locators.all()).launchersPresent());
        Env elsewhere = env(home);
        assertEquals(List.of("Minecraft Launcher", "Prism Launcher"),
                new Discovery(elsewhere, new ScanFiles(elsewhere), Locators.all()).launchersPresent());
    }

    @Test
    void sharedRootNamesOnlyTheFirstLocator(@TempDir Path home) {
        Tree.at(home).dir("AppData/Roaming/.minecraft/logs")
                .file("AppData/Roaming/PrismLauncher/instances/A/instance.cfg", "")
                .dir("AppData/Roaming/PrismLauncher/instances/A/minecraft/logs");
        Path game = roaming(home).resolve("PrismLauncher/instances/A/minecraft");
        Env inPrism = new Env(Env.Os.WINDOWS, home, Map.of(), game, game, Optional.empty());
        assertEquals(List.of("Minecraft Launcher", "Prism Launcher"),
                new Discovery(inPrism, new ScanFiles(inPrism), Locators.all()).launchersPresent());
    }

    @Test
    void throwingLocatorDoesNotStopOthers(@TempDir Path home) {
        Tree.at(home).dir("AppData/Roaming/.minecraft/logs");
        Env env = env(home);
        Discovery discovery = new Discovery(env, new ScanFiles(env), List.of(new Throwing("Broken"), new OfficialLocator()));
        List<LogRecord> records = new ArrayList<>();
        Handler handler = new Handler() {
            @Override
            public void publish(LogRecord record) {
                records.add(record);
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        Logger logger = Logger.getLogger("wrapped");
        boolean parents = logger.getUseParentHandlers();
        logger.addHandler(handler);
        logger.setUseParentHandlers(false);
        try {
            List<Path> expected = List.of(roaming(home).resolve(".minecraft/logs"));
            assertEquals(expected, logDirs(discovery.run(List.of())));
            assertEquals(expected, logDirs(discovery.run(List.of())));
            assertEquals(List.of("Minecraft Launcher"), discovery.launchersPresent());
        } finally {
            logger.removeHandler(handler);
            logger.setUseParentHandlers(parents);
        }
        assertEquals(1, records.size());
        assertEquals(Level.WARNING, records.get(0).getLevel());
        assertTrue(records.get(0).getMessage().contains("Broken"), records.get(0).getMessage());
    }

    @Test
    void addedFolderAcceptsGameFolderAndLogFolder(@TempDir Path home) {
        Tree.at(home).dir("Game/logs").dir("Game/versions/1.20.1/logs").dir("Game/versions/empty")
                .log("Loose", "2026-03-01-1.log.gz", "line");
        Env env = env(home);
        ScanFiles files = new ScanFiles(env);
        Path game = home.resolve("Game");
        List<Source> gameSources = Discovery.addedFolder(game, files).orElseThrow();
        assertEquals(List.of(
                new Source("Added folder", false, game.resolve("logs"), Optional.of(game), "Game"),
                new Source("Added folder", false, game.resolve("versions/1.20.1/logs"), Optional.of(game.resolve("versions/1.20.1")),
                        "1.20.1")), gameSources);
        Path loose = home.resolve("Loose");
        assertEquals(Optional.of(List.of(new Source("Added folder", false, loose, Optional.empty(), "Loose"))),
                Discovery.addedFolder(loose, files));
        Tree.at(home).file("Latest/latest.log", "x");
        assertEquals(Optional.of(List.of(new Source("Added folder", false, home.resolve("Latest"), Optional.empty(), "Latest"))),
                Discovery.addedFolder(home.resolve("Latest"), files));
    }

    @Test
    void addedFolderRejectsFolderWithoutLogs(@TempDir Path home) {
        Tree.at(home).file("Other/launcher_log.txt", "x").file("Other/notes.txt", "x").dir("Other/2026-03-01-1.log")
                .file("Other/sub/latest.log", "x").file("Plain.txt", "x");
        ScanFiles files = new ScanFiles(env(home));
        assertEquals(Optional.empty(), Discovery.addedFolder(home.resolve("Other"), files));
        assertEquals(Optional.empty(), Discovery.addedFolder(home.resolve("Missing"), files));
        assertEquals(Optional.empty(), Discovery.addedFolder(home.resolve("Plain.txt"), files));
    }

    @Test
    void addedDriveRootListsOnlyDirectChildren(@TempDir Path home) {
        Tree.at(home).dir("Drive/x/y/z/logs").log("Drive/x/y/z/logs", "2026-03-01-1.log", "line")
                .log("Drive/x/y/z", "latest.log", "line").file("Drive/readme.txt", "x");
        ScanFiles files = new ScanFiles(env(home));
        List<String> calls = new ArrayList<>();
        files.trace = (operation, path) -> calls.add(operation + " " + home.relativize(path));
        assertEquals(Optional.empty(), Discovery.addedFolder(home.resolve("Drive"), files));
        String sep = home.getFileSystem().getSeparator();
        assertEquals(List.of("isDirectory Drive" + sep + "logs", "list Drive"), calls);
    }
}
