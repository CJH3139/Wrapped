package com.wrapped.scan;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.stream.Stream;
import java.util.zip.GZIPOutputStream;

final class DemoPc {
    static final String NAME = "DemoSteve";
    static final LocalDate TODAY = LocalDate.of(2026, 12, 17);
    static final LocalDate LATEST_DAY = LocalDate.of(2026, 12, 16);
    static final String WORLD = "";
    static final String LATEST = "latest.log";

    enum Shape { VANILLA, OLD, NEOFORGE, MIXED }

    record Folder(String alias, String launcher, String label, String relative, int y2025, int y2026, Shape shape,
            List<String> hosts) {}

    record Play(String folder, String file, LocalDate date, LocalTime start, LocalTime end, String host, int chats,
            int deaths, int kills, Shape shape) {
        long seconds() {
            return Duration.between(start, end).getSeconds();
        }

        int year() {
            return date.getYear();
        }
    }

    static final String SMP = "play.demo-smp.example";
    static final String ARENA = "pvp.demo-arena.example";
    static final String ISLES = "skyblock.demo-isles.example";
    static final String NETWORK = "mc.demo-network.example";
    static final String REALM = "hardcore.demo-realm.example";
    static final String BUILD = "creative.demo-build.example";

    static final String ROAMING = "home/AppData/Roaming/";
    static final String PRISM = ROAMING + "PrismLauncher/instances/";

    static final List<Folder> FOLDERS = List.of(
            new Folder("VAN", "Minecraft Launcher", ".minecraft", ROAMING + ".minecraft/logs", 12, 28, Shape.VANILLA,
                    List.of(SMP, NETWORK, BUILD, WORLD)),
            new Folder("MVAN", "Minecraft Launcher", "ModdedVanilla", "home/Games/ModdedVanilla/logs", 0, 4,
                    Shape.VANILLA, List.of(WORLD, SMP)),
            new Folder("PS", "Prism Launcher", "Survival", PRISM + "Survival/minecraft/logs", 0, 30, Shape.VANILLA,
                    List.of(SMP, SMP, WORLD)),
            new Folder("PP", "Prism Launcher", "PvP 1.8.9", PRISM + "PvP 1.8.9/minecraft/logs", 0, 15, Shape.OLD,
                    List.of(ARENA)),
            new Folder("PSB", "Prism Launcher", "Skyblock", PRISM + "Skyblock/minecraft/logs", 0, 15, Shape.VANILLA,
                    List.of(ISLES)),
            new Folder("LUN", "Lunar Client", "26", "home/.lunarclient/profiles/26/logs", 0, 20, Shape.VANILLA,
                    List.of(ARENA, NETWORK)),
            new Folder("MOD", "Modrinth App", "Fabulously Optimized",
                    ROAMING + "ModrinthApp/profiles/Fabulously Optimized/logs", 0, 10, Shape.VANILLA,
                    List.of(NETWORK, SMP, REALM)),
            new Folder("CF", "CurseForge", "All The Demo Mods",
                    "home/curseforge/minecraft/Instances/All The Demo Mods/logs", 0, 15, Shape.NEOFORGE,
                    List.of(WORLD, WORLD, SMP)),
            new Folder("BE", "PvPLounge", "PvPLounge", ROAMING + ".pvplounge/logs", 0, 5, Shape.OLD, List.of(ARENA)),
            new Folder("GAME", "This instance", "game", "game/logs", 0, 0, Shape.VANILLA, List.of(SMP, WORLD)));

    static final String COPY_FROM = "PS";
    static final String COPY_ALIAS = "PB";
    static final String COPY_RELATIVE = PRISM + "Backup Copy/minecraft/logs";
    static final List<LocalDate> GAME_DAYS = List.of(LocalDate.of(2026, 12, 2), LocalDate.of(2026, 12, 6),
            LocalDate.of(2026, 12, 11));
    static final List<String> PHRASES = List.of("hello everyone", "gg", "anyone want to trade diamonds", "brb",
            "nice build", "lol", "good game", "where is spawn", "thanks", "see you tomorrow", "that was close",
            "who wants to duel");
    static final List<String> OTHERS = List.of("Alex_Demo", "Notch_Fan", "BuilderBee", "PixelPanda");

    private DemoPc() {
    }

    static Folder folder(String alias) {
        return FOLDERS.stream().filter(f -> f.alias().equals(alias)).findFirst().orElseThrow();
    }

    static List<Play> table() {
        Random rnd = new Random(20261214L);
        List<LocalDate> pool2026 = new ArrayList<>();
        for (LocalDate d = LocalDate.of(2026, 1, 1); d.isBefore(LATEST_DAY); d = d.plusDays(1)) {
            if (!GAME_DAYS.contains(d)) {
                pool2026.add(d);
            }
        }
        List<LocalDate> pool2025 = new ArrayList<>();
        for (LocalDate d = LocalDate.of(2025, 6, 1); d.getYear() == 2025; d = d.plusDays(1)) {
            pool2025.add(d);
        }
        List<Play> out = new ArrayList<>();
        for (Folder f : FOLDERS) {
            List<LocalDate> days = new ArrayList<>();
            for (int i = 0; i < f.y2025(); i++) {
                days.add(pool2025.remove(rnd.nextInt(pool2025.size())));
            }
            for (int i = 0; i < f.y2026(); i++) {
                days.add(pool2026.remove(rnd.nextInt(pool2026.size())));
            }
            if (f.alias().equals("GAME")) {
                days.addAll(GAME_DAYS);
            }
            days.sort(Comparator.naturalOrder());
            List<Integer> mixed = new ArrayList<>();
            if (f.shape() == Shape.NEOFORGE) {
                mixed.add(2);
                mixed.add(9);
            }
            for (int i = 0; i < days.size(); i++) {
                LocalDate day = days.get(i);
                Shape shape = mixed.contains(i) ? Shape.MIXED : f.shape();
                out.add(play(f, day, day + "-1.log.gz", i, shape, rnd));
            }
            if (f.alias().equals("LUN")) {
                out.add(play(f, LATEST_DAY, LATEST, days.size(), f.shape(), rnd));
            }
        }
        return out;
    }

    private static Play play(Folder f, LocalDate day, String file, int index, Shape shape, Random rnd) {
        LocalTime start = LocalTime.of(12 + rnd.nextInt(8), rnd.nextInt(12) * 5);
        int minutes = 60 + rnd.nextInt(37) * 5;
        LocalTime end = start.plusMinutes(minutes);
        String host = f.hosts().get(index % f.hosts().size());
        int chats = rnd.nextInt(6);
        int deaths = rnd.nextInt(3);
        int kills = host.equals(ARENA) ? 1 + rnd.nextInt(4) : 0;
        return new Play(f.alias(), file, day, start, end, host, chats, deaths, kills, shape);
    }

    static String text(Play p) {
        List<String> lines = new ArrayList<>();
        Line line = new Line(p);
        LocalTime t = p.start();
        if (p.shape() == Shape.MIXED) {
            lines.add(Line.vanilla(t, "main", "ModLauncher running: args [--username, " + NAME + ", --version, neoforge]"));
            lines.add(Line.vanilla(t, "main", "Loading NeoForge bootstrap for demo pack"));
            lines.add(Line.vanilla(t, "main", "Early display window ready"));
        }
        String render = p.shape() == Shape.OLD ? "Client thread" : "Render thread";
        lines.add(line.at(t, render, "net.minecraft.client.Minecraft", "Setting user: " + NAME));
        lines.add(line.at(t, render, "net.minecraft.client.Minecraft", "Backend library: LWJGL version 3.3.3"));
        boolean world = p.host().equals(WORLD);
        if (world) {
            lines.add(line.at(t, "Server thread", "net.minecraft.server.players.PlayerList",
                    NAME + "[local:E:1a2b3c4d] logged in with entity id 1 at (0.5, 64.0, 0.5)"));
        } else {
            lines.add(line.at(t, render, "net.minecraft.client.gui.screens.ConnectScreen",
                    "Connecting to " + p.host() + ", 25565"));
        }
        String chat = "net.minecraft.client.gui.components.ChatComponent";
        int minute = 1;
        for (int i = 0; i < p.chats(); i++) {
            String phrase = PHRASES.get(Math.floorMod(p.date().getDayOfYear() * 7 + i * 3, PHRASES.size()));
            lines.add(line.at(t.plusMinutes(minute++), render, chat, "[CHAT] <" + NAME + "> " + phrase));
            String other = OTHERS.get(Math.floorMod(p.date().getDayOfMonth() + i, OTHERS.size()));
            lines.add(line.at(t.plusMinutes(minute++), render, chat, "[CHAT] <" + other + "> " + PHRASES.get(
                    Math.floorMod(p.date().getDayOfYear() + i, PHRASES.size()))));
        }
        for (int i = 0; i < p.deaths(); i++) {
            String death = i % 2 == 0 ? NAME + " was slain by Zombie" : NAME + " fell from a high place";
            lines.add(line.at(t.plusMinutes(minute++), render, chat, "[CHAT] " + death));
        }
        for (int i = 0; i < p.kills(); i++) {
            String other = OTHERS.get(Math.floorMod(p.date().getDayOfMonth() + i, OTHERS.size()));
            lines.add(line.at(t.plusMinutes(minute++), render, chat, "[CHAT] " + other + " was slain by " + NAME));
        }
        LocalTime e = p.end();
        if (p.file().equals(LATEST)) {
            lines.add(line.at(e, render, chat, "[CHAT] <" + NAME + "> one more game then bed"));
            return String.join("\n", lines) + "\n";
        }
        if (world) {
            lines.add(line.at(e, "Server thread", "net.minecraft.server.network.ServerCommonPacketListenerImpl",
                    "Stopping singleplayer server as player logged out"));
        }
        lines.add(line.at(e, render, "net.minecraft.client.Minecraft", "Stopping!"));
        return String.join("\n", lines) + "\n";
    }

    private record Line(Play p) {
        private static final DateTimeFormatter DATED = DateTimeFormatter.ofPattern("ddMMMyyyy HH:mm:ss.SSS",
                Locale.ENGLISH);

        static String vanilla(LocalTime t, String thread, String msg) {
            return String.format("[%02d:%02d:%02d] [%s/INFO]: %s", t.getHour(), t.getMinute(), t.getSecond(), thread, msg);
        }

        String at(LocalTime t, String thread, String logger, String msg) {
            if (p.shape() == Shape.NEOFORGE || p.shape() == Shape.MIXED) {
                LocalDateTime when = p.date().atTime(t).withNano((t.getMinute() * 7 % 1000) * 1_000_000);
                return "[" + DATED.format(when) + "] [" + thread + "/INFO] [" + logger + "/]: " + msg;
            }
            return vanilla(t, thread, msg);
        }
    }

    static Path path(Path root, String relative) {
        return root.resolve(relative.replace('/', java.io.File.separatorChar));
    }

    static void build(Path root) throws IOException {
        wipe(root.resolve("home"));
        wipe(root.resolve("game"));
        Path home = Files.createDirectories(root.resolve("home"));
        Files.createDirectories(root.resolve("game"));
        Files.createDirectories(home.resolve("AppData").resolve("Local"));
        Path roaming = Files.createDirectories(home.resolve("AppData").resolve("Roaming"));
        Path modded = home.resolve("Games").resolve("ModdedVanilla");
        Tree.at(roaming)
                .file(".minecraft/launcher_profiles.json", "{\n  \"profiles\": {\n"
                        + "    \"release\": {\"name\": \"Latest release\", \"type\": \"latest-release\", "
                        + "\"lastVersionId\": \"latest-release\"},\n"
                        + "    \"modded\": {\"name\": \"Modded Vanilla\", \"type\": \"custom\", \"gameDir\": \""
                        + modded.toString().replace("\\", "\\\\") + "\", \"lastVersionId\": \"fabric-loader-26.3\"}\n"
                        + "  },\n  \"authenticationDatabase\": {\n    \"0000demo0000\": {\"displayName\": \"" + NAME
                        + "\", \"username\": \"demo@example.invalid\", \"accessToken\": \"FAKE-DEMO-VALUE-NOT-REAL\"}\n"
                        + "  },\n  \"selectedUser\": {\"account\": \"0000demo0000\"}\n}\n")
                .file(".minecraft/launcher_accounts.json",
                        "{\"accounts\":{\"0000demo0000\":{\"accessToken\":\"FAKE-DEMO-DECOY-MUST-NEVER-BE-READ\"}}}\n")
                .file(".minecraft/launcher_msa_credentials.bin", "FAKE DEMO DECOY FILE, MUST NEVER BE READ\n")
                .file("PrismLauncher/prismlauncher.cfg", "[General]\nInstanceDir=instances\nLanguage=en_US\n")
                .file("PrismLauncher/accounts.json", "{\"accounts\":[],\"note\":\"FAKE DEMO DECOY\"}\n")
                .file("ModrinthApp/app.db", "FAKE DEMO DECOY FILE, MUST NEVER BE READ\n");
        for (String instance : List.of("Survival", "PvP 1.8.9", "Skyblock", "Backup Copy")) {
            Tree.at(roaming.resolve("PrismLauncher").resolve("instances").resolve(instance))
                    .file("instance.cfg", "InstanceType=OneSix\nname=" + instance + "\n");
        }
        Tree.at(home).file("curseforge/minecraft/Instances/All The Demo Mods/minecraftinstance.json",
                "{\"name\":\"All The Demo Mods\",\"gameVersion\":\"26.3\",\"baseModLoader\":{\"name\":\"neoforge-26.3.0\"}}\n");
        for (Play p : table()) {
            write(path(root, folder(p.folder()).relative()).resolve(p.file()), p);
        }
        Path from = path(root, folder(COPY_FROM).relative());
        Path to = Files.createDirectories(path(root, COPY_RELATIVE));
        try (Stream<Path> files = Files.list(from)) {
            for (Path file : files.toList()) {
                Files.copy(file, to.resolve(file.getFileName()), StandardCopyOption.COPY_ATTRIBUTES);
            }
        }
        Files.writeString(root.resolve("README.txt"), readme(root), StandardCharsets.UTF_8);
    }

    private static void wipe(Path dir) throws IOException {
        if (!Files.exists(dir)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(p);
            }
        }
    }

    private static void write(Path file, Play p) throws IOException {
        Files.createDirectories(file.getParent());
        byte[] bytes = text(p).getBytes(StandardCharsets.UTF_8);
        if (file.getFileName().toString().endsWith(".gz")) {
            try (OutputStream out = new GZIPOutputStream(Files.newOutputStream(file))) {
                out.write(bytes);
            }
        } else {
            Files.write(file, bytes);
        }
        Files.setLastModifiedTime(file,
                FileTime.from(LocalDateTime.of(p.date(), p.end()).atZone(ZoneId.systemDefault()).toInstant()));
    }

    static Map<Integer, Long> secondsByYear(List<Play> plays) {
        Map<Integer, Long> out = new TreeMap<>();
        plays.forEach(p -> out.merge(p.year(), p.seconds(), Long::sum));
        return out;
    }

    static String hours(long seconds) {
        return String.format(Locale.ROOT, "%.1f h", seconds / 3600.0);
    }

    static String readme(Path root) {
        List<Play> table = table();
        StringBuilder b = new StringBuilder();
        b.append("Wrapped instance scan demo: a fake PC\n");
        b.append("=====================================\n\n");
        b.append("Everything here is invented. Player name in every log: ").append(NAME).append("\n");
        b.append("Fake user.home: ").append(root.resolve("home")).append("\n");
        b.append("Fake APPDATA:   ").append(root.resolve("home").resolve("AppData").resolve("Roaming")).append("\n");
        b.append("Fake LOCALAPPDATA: ").append(root.resolve("home").resolve("AppData").resolve("Local")).append("\n");
        b.append("Game folder of the dev instance (run dir): ").append(root.resolve("game")).append("\n\n");
        b.append("Sources (log folders), logs, and hours of play put in by the generator\n");
        b.append("----------------------------------------------------------------------\n");
        Map<String, long[]> byLauncher = new LinkedHashMap<>();
        for (Folder f : FOLDERS) {
            List<Play> plays = table.stream().filter(p -> p.folder().equals(f.alias())).toList();
            Map<Integer, Long> years = secondsByYear(plays);
            b.append(String.format(Locale.ROOT, "%-20s %-22s %3d logs  2025: %-8s 2026: %-8s %s%n", f.launcher(),
                    f.label(), plays.size(), hours(years.getOrDefault(2025, 0L)), hours(years.getOrDefault(2026, 0L)),
                    f.relative()));
            long[] sums = byLauncher.computeIfAbsent(f.launcher(), k -> new long[2]);
            sums[0] += years.getOrDefault(2025, 0L);
            sums[1] += years.getOrDefault(2026, 0L);
            if (f.alias().equals(COPY_FROM)) {
                b.append(String.format(Locale.ROOT, "%-20s %-22s %3d logs  byte-identical copies of Survival, add 0 h  %s%n",
                        f.launcher(), "Backup Copy", plays.size(), COPY_RELATIVE));
            }
        }
        b.append("\nHours per launcher\n------------------\n");
        byLauncher.forEach((launcher, sums) -> b.append(String.format(Locale.ROOT, "%-20s 2025: %-8s 2026: %s%n",
                launcher, hours(sums[0]), hours(sums[1]))));
        Map<Integer, Long> all = secondsByYear(table);
        Map<Integer, Long> instance = secondsByYear(table.stream().filter(p -> p.folder().equals("GAME")).toList());
        b.append("\nTotals\n------\n");
        b.append("Total 2026 (all sources plus this instance): ").append(hours(all.getOrDefault(2026, 0L))).append("\n");
        b.append("Total 2025: ").append(hours(all.getOrDefault(2025, 0L))).append("\n");
        b.append("Instance view 2026 (this instance only): ").append(hours(instance.getOrDefault(2026, 0L))).append("\n");
        b.append("Survival hours (also in Backup Copy): ").append(hours(secondsByYear(
                table.stream().filter(p -> p.folder().equals(COPY_FROM)).toList()).getOrDefault(2026, 0L))).append("\n\n");
        b.append("Notes\n-----\n");
        b.append("- Lunar Client holds a latest.log (not rotated, no clean end) from ").append(LATEST_DAY)
                .append("; it still counts.\n");
        b.append("- CurseForge 'All The Demo Mods' is a NeoForge pack: dated lines like\n");
        b.append("  [16Mar2026 18:00:00.123] [Render thread/INFO] [net.minecraft.client.Minecraft/]: ...\n");
        b.append("  Two of its files start with a few vanilla-shaped lines and then switch, like real NeoForge files.\n");
        b.append("- PvPLounge is a best-effort client: its row shows the (best effort) label.\n");
        b.append("- The Minecraft Launcher's launcher_profiles.json has a profile whose gameDir is home\\Games\\ModdedVanilla.\n");
        b.append("- Decoys that must never be opened: .minecraft\\launcher_accounts.json, .minecraft\\launcher_msa_credentials.bin,\n");
        b.append("  PrismLauncher\\accounts.json, ModrinthApp\\app.db, and the authenticationDatabase block in launcher_profiles.json\n");
        b.append("  (only profiles.*.gameDir is read from that file).\n\n");
        b.append("What the owner should see\n-------------------------\n");
        b.append("- Prompt launcher names: Minecraft Launcher, Prism Launcher, Modrinth App, CurseForge, Lunar Client, PvPLounge\n");
        b.append("- Settings: 10 sources (.minecraft, ModdedVanilla, Survival, PvP 1.8.9, Skyblock, Backup Copy,\n");
        b.append("  Lunar 26, Fabulously Optimized, All The Demo Mods, PvPLounge (best effort))\n");
        b.append("- Total 2026 about ").append(hours(all.getOrDefault(2026, 0L))).append(", Total 2025 about ")
                .append(hours(all.getOrDefault(2025, 0L))).append(" (cards round hours)\n");
        b.append("- Instance view 2026 about ").append(hours(instance.getOrDefault(2026, 0L)))
                .append(", plus whatever you play during the demo\n");
        b.append("- Turning off Backup Copy changes nothing. Turning off Survival while Backup Copy stays on also changes\n");
        b.append("  nothing (the copies carry the same logs). Turning off both removes the Survival hours.\n");
        b.append("- 6 servers, all *.example hosts.\n");
        return b.toString();
    }
}
