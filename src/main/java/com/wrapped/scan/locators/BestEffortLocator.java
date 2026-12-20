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
import java.util.Optional;
import java.util.function.Function;

public final class BestEffortLocator implements Locator {
    public enum Shape { MINECRAFT_SHAPED, LOGS_ONLY }

    private final String name;
    private final Function<Env, List<Path>> roots;
    private final Shape shape;
    private final List<String> containers;
    private final Function<Env, Optional<Path>> gameDir;

    public BestEffortLocator(String name, Function<Env, List<Path>> roots, Shape shape) {
        this(name, roots, shape, List.of());
    }

    private BestEffortLocator(String name, Function<Env, List<Path>> roots, Shape shape, List<String> containers) {
        this(name, roots, shape, containers, env -> Optional.empty());
    }

    private BestEffortLocator(String name, Function<Env, List<Path>> roots, Shape shape, List<String> containers,
            Function<Env, Optional<Path>> gameDir) {
        this.name = name;
        this.roots = roots;
        this.shape = shape;
        this.containers = containers;
        this.gameDir = gameDir;
    }

    public static List<BestEffortLocator> all() {
        return List.of(
                new BestEffortLocator("Badlion Client",
                        env -> List.of(LocatorKit.minecraftDir(env).resolve("logs").resolve("blclient").resolve("minecraft")),
                        Shape.LOGS_ONLY, List.of(), env -> Optional.of(LocatorKit.minecraftDir(env))),
                new BestEffortLocator("TLauncher", env -> List.of(LocatorKit.minecraftDir(env)), Shape.MINECRAFT_SHAPED),
                new BestEffortLocator("SKlauncher", env -> List.of(LocatorKit.minecraftDir(env)), Shape.MINECRAFT_SHAPED,
                        List.of("instances", "skprofiles")),
                new BestEffortLocator("Salwyrr", BestEffortLocator::salwyrr, Shape.MINECRAFT_SHAPED, List.of("instances")),
                new BestEffortLocator("PCL",
                        env -> env.os() == Env.Os.WINDOWS ? List.of(LocatorKit.minecraftDir(env)) : List.of(),
                        Shape.MINECRAFT_SHAPED),
                new BestEffortLocator("NoRisk Client", BestEffortLocator::noRisk, Shape.MINECRAFT_SHAPED, List.of("groups")),
                new BestEffortLocator("LabyMod 3", env -> List.of(LocatorKit.minecraftDir(env)), Shape.MINECRAFT_SHAPED),
                new BestEffortLocator("PvPLounge", BestEffortLocator::pvpLounge, Shape.LOGS_ONLY));
    }

    private static List<Path> salwyrr(Env env) {
        return switch (env.os()) {
            case WINDOWS -> List.of(env.home().resolve(".Salwyrr"), env.appData().resolve(".Salwyrr"));
            case MAC -> List.of(env.home().resolve("Salwyrr"));
            case LINUX -> List.of(env.home().resolve(".Salwyrr"));
        };
    }

    private static List<Path> noRisk(Env env) {
        List<Path> profiles = new ArrayList<>();
        switch (env.os()) {
            case WINDOWS -> {
                Path base = env.appData().resolve("norisk").resolve("NoRiskClientV3");
                profiles.add(base.resolve("data").resolve("profiles"));
                profiles.add(base.resolve("profiles"));
            }
            case MAC -> profiles.add(LocatorKit.appSupport(env).resolve("gg.norisk.NoRiskClientV3").resolve("profiles"));
            case LINUX -> profiles.add(env.dataHome().resolve("noriskclientv3").resolve("profiles"));
        }
        List<Path> roots = new ArrayList<>();
        for (Path folder : profiles) {
            roots.add(folder);
            roots.add(folder.resolve("noriskclient").resolve("legacy"));
            roots.add(folder.resolve("noriskclient").resolve("new"));
        }
        return roots;
    }

    private static List<Path> pvpLounge(Env env) {
        return switch (env.os()) {
            case WINDOWS -> List.of(env.appData().resolve(".pvplounge").resolve("logs"));
            case MAC -> List.of(LocatorKit.appSupport(env).resolve(".pvplounge").resolve("logs"));
            case LINUX -> List.of(env.home().resolve(".pvplounge").resolve("logs"));
        };
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public boolean bestEffort() {
        return true;
    }

    @Override
    public List<Path> defaultRoots(Env env) {
        return roots.apply(env);
    }

    @Override
    public List<Source> find(Env env, ScanFiles files) {
        Map<String, Source> found = new LinkedHashMap<>();
        for (Path root : defaultRoots(env)) {
            List<Source> sources = new ArrayList<>();
            switch (shape) {
                case LOGS_ONLY -> sources.addAll(LocatorKit.logs(this, root, gameDir.apply(env), name, files));
                case MINECRAFT_SHAPED -> {
                    sources.addAll(LocatorKit.minecraftShaped(this, root, files));
                    for (String container : containers) {
                        for (Path child : LocatorKit.childDirs(root.resolve(container), files)) {
                            sources.addAll(LocatorKit.gameDir(this, child, child.getFileName().toString(), files));
                        }
                    }
                }
            }
            sources.forEach(source -> found.putIfAbsent(source.key(), source));
        }
        return List.copyOf(found.values());
    }
}
