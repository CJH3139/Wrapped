package com.wrapped.scan.locators;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wrapped.scan.Env;
import com.wrapped.scan.ScanFiles;
import com.wrapped.scan.Source;
import com.wrapped.scan.Tree;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class OfficialLocatorTest {
    private final OfficialLocator locator = new OfficialLocator();

    private static Env env(Env.Os os, Path home) {
        return new Env(os, home, Map.of(), home, home, Optional.empty());
    }

    private List<Source> find(Env env) {
        return locator.find(env, new ScanFiles(env));
    }

    private static List<Path> logDirs(List<Source> sources) {
        return sources.stream().map(Source::logDir).toList();
    }

    private static String json(Path dir) {
        return dir.toString().replace("\\", "\\\\");
    }

    @Test
    void nameIsStable() {
        assertEquals("Minecraft Launcher", locator.name());
        assertFalse(locator.bestEffort());
    }

    @Test
    void windowsDefaultTree(@TempDir Path home) {
        Tree.at(home).dir("AppData/Roaming/.minecraft/logs").dir("AppData/Roaming/.minecraft/versions/1.8/logs");
        Env env = env(Env.Os.WINDOWS, home);
        Path root = home.resolve("AppData").resolve("Roaming").resolve(".minecraft");
        assertEquals(List.of(root), locator.defaultRoots(env));
        List<Source> sources = find(env);
        assertEquals(2, sources.size());
        assertEquals(root.resolve("logs"), sources.get(0).logDir());
        assertEquals(Optional.of(root.resolve("versions").resolve("1.8")), sources.get(1).gameDir());
        assertEquals("Minecraft Launcher", sources.get(0).launcher());
    }

    @Test
    void macDefaultTree(@TempDir Path home) {
        Tree.at(home).dir("Library/Application Support/minecraft/logs");
        Env env = env(Env.Os.MAC, home);
        Path root = home.resolve("Library").resolve("Application Support").resolve("minecraft");
        assertEquals(List.of(root), locator.defaultRoots(env));
        assertEquals(List.of(root.resolve("logs")), logDirs(find(env)));
    }

    @Test
    void linuxDefaultTree(@TempDir Path home) {
        Tree.at(home).dir(".minecraft/logs").dir(".var/app/com.mojang.Minecraft/.minecraft/logs")
                .dir("snap/mc-installer/current/.minecraft/logs");
        Env env = env(Env.Os.LINUX, home);
        assertEquals(3, locator.defaultRoots(env).size());
        assertEquals(List.of(
                home.resolve(".minecraft").resolve("logs"),
                home.resolve(".var").resolve("app").resolve("com.mojang.Minecraft").resolve(".minecraft").resolve("logs"),
                home.resolve("snap").resolve("mc-installer").resolve("current").resolve(".minecraft").resolve("logs")),
                logDirs(find(env)));
    }

    @Test
    void missingRootGivesNothing(@TempDir Path home) {
        assertTrue(find(env(Env.Os.LINUX, home)).isEmpty());
    }

    @Test
    void followsProfileGameDirs(@TempDir Path home) {
        Path outside = home.resolve("games").resolve("pack");
        Path missing = home.resolve("games").resolve("gone");
        Tree tree = Tree.at(home).dir(".minecraft/logs").dir("games/pack/logs");
        tree.file(".minecraft/launcher_profiles.json", "{\"profiles\":{\"a\":{\"name\":\"A\",\"gameDir\":\"" + json(outside) + "\"},"
                + "\"b\":{\"gameDir\":\"" + json(missing) + "\"},\"c\":{\"gameDir\":\"" + json(outside) + "\"},"
                + "\"d\":{\"gameDir\":\"" + json(home.resolve(".minecraft")) + "\"},\"e\":{\"name\":\"none\"}},\"version\":6}");
        tree.file(".minecraft/launcher_profiles_microsoft_store.json",
                "{\"profiles\":{\"x\":{\"gameDir\":\"" + json(outside) + "\"}}}");
        List<Source> sources = find(env(Env.Os.LINUX, home));
        assertEquals(List.of(home.resolve(".minecraft").resolve("logs"), outside.resolve("logs")), logDirs(sources));
        assertEquals(Optional.of(outside), sources.get(1).gameDir());
    }

    @Test
    void oversizedProfilesFileFallsBackToRoot(@TempDir Path home) throws IOException {
        Path outside = home.resolve("games").resolve("pack");
        Tree.at(home).dir(".minecraft/logs").dir("games/pack/logs");
        String head = "{\"profiles\":{\"a\":{\"gameDir\":\"" + json(outside) + "\"}},\"pad\":\"";
        Files.writeString(home.resolve(".minecraft").resolve("launcher_profiles.json"), head + "x".repeat(5 << 20) + "\"}");
        assertEquals(List.of(home.resolve(".minecraft").resolve("logs")), logDirs(find(env(Env.Os.LINUX, home))));
    }

    @Test
    void malformedProfilesFileFallsBackToRoot(@TempDir Path home) {
        Tree.at(home).dir(".minecraft/logs").file(".minecraft/launcher_profiles.json", "{\"profiles\":{\"a\":{\"gameDir\":");
        assertEquals(List.of(home.resolve(".minecraft").resolve("logs")), logDirs(find(env(Env.Os.LINUX, home))));
    }

    @Test
    void hostileGameDirValuesFallBackToRoot(@TempDir Path home) {
        Path file = home.resolve("plain.txt");
        Tree tree = Tree.at(home).dir(".minecraft/logs").file("plain.txt", "x");
        List<String> values = List.of("", "rel", "../x", "\\\\nas\\share", "Z:\\nope", file.toString());
        StringBuilder profiles = new StringBuilder("{\"profiles\":{");
        for (int i = 0; i < values.size(); i++) {
            profiles.append(i == 0 ? "" : ",").append("\"p").append(i).append("\":{\"gameDir\":\"")
                    .append(values.get(i).replace("\\", "\\\\")).append("\"}");
        }
        tree.file(".minecraft/launcher_profiles.json", profiles.append("}}").toString());
        Env env = env(Env.Os.LINUX, home);
        ScanFiles files = new ScanFiles(env);
        List<Path> touched = new java.util.ArrayList<>();
        Tree.trace(files, (operation, path) -> touched.add(path));
        assertEquals(List.of(home.resolve(".minecraft").resolve("logs")), logDirs(locator.find(env, files)));
        assertFalse(touched.isEmpty());
        for (Path path : touched) {
            String text = path.toString();
            assertFalse(text.startsWith("\\\\") || text.startsWith("//"), text);
        }
    }
}
