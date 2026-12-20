package com.wrapped.scan.locators;

import com.wrapped.scan.Env;
import com.wrapped.scan.Locator;
import com.wrapped.scan.LocatorKit;
import com.wrapped.scan.ScanFiles;
import com.wrapped.scan.Source;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class OfficialLocator implements Locator {
    private static final List<String> PROFILE_FILES = List.of("launcher_profiles.json", "launcher_profiles_microsoft_store.json");
    private static final Set<String> GAME_DIR = Set.of("profiles.*.gameDir");

    @Override
    public String name() {
        return "Minecraft Launcher";
    }

    @Override
    public List<Path> defaultRoots(Env env) {
        List<Path> roots = new ArrayList<>();
        switch (env.os()) {
            case WINDOWS -> roots.add(env.appData().resolve(".minecraft"));
            case MAC -> roots.add(env.home().resolve("Library").resolve("Application Support").resolve("minecraft"));
            case LINUX -> {
                roots.add(env.home().resolve(".minecraft"));
                for (Path flatpak : env.flatpak("com.mojang.Minecraft")) {
                    roots.add(flatpak.resolve(".minecraft"));
                }
                roots.add(env.home().resolve("snap").resolve("mc-installer").resolve("current").resolve(".minecraft"));
            }
        }
        return roots;
    }

    @Override
    public List<Source> find(Env env, ScanFiles files) {
        Map<String, Source> found = new LinkedHashMap<>();
        for (Path root : defaultRoots(env)) {
            if (!files.isDirectory(root)) {
                continue;
            }
            LocatorKit.minecraftShaped(this, root, files).forEach(source -> found.putIfAbsent(source.key(), source));
            for (Path gameDir : profileGameDirs(root, files)) {
                Path name = gameDir.getFileName();
                String label = name == null ? gameDir.toString() : name.toString();
                LocatorKit.gameDir(this, gameDir, label, files).forEach(source -> found.putIfAbsent(source.key(), source));
            }
        }
        return List.copyOf(found.values());
    }

    private List<Path> profileGameDirs(Path root, ScanFiles files) {
        List<Path> out = new ArrayList<>();
        for (String file : PROFILE_FILES) {
            List<String> values = files.pointerJson(root.resolve(file), GAME_DIR).getOrDefault("profiles.*.gameDir", List.of());
            for (String value : values) {
                LocatorKit.folder(value, root)
                        .filter(files::isDirectory)
                        .filter(dir -> !out.contains(dir))
                        .ifPresent(out::add);
            }
        }
        return out;
    }
}
