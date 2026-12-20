package com.wrapped.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wrapped.TestModels;
import com.wrapped.WrappedModel;
import com.wrapped.cards.Card;
import com.wrapped.gui.WrappedData;
import com.wrapped.logs.LogReader;
import com.wrapped.stats.Coverage;
import com.wrapped.store.HistoryLoader;
import com.wrapped.store.InstanceCache;
import com.wrapped.store.LogDirs;
import com.wrapped.store.ScanStore;
import com.wrapped.store.TotalStore;
import com.wrapped.testsupport.Links;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WholePcTest {
    private static final String NAME = "iCJH";
    private static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final LocalDate TODAY = LocalDate.of(2026, 10, 27);
    private static final String LATEST = "latest.log";
    private static final long PATIENT_MS = 120_000;
    private static final List<String> PLANTED = List.of("accounts.json", "launcher_accounts.json",
            "launcher_msa_credentials.bin", "app.db");

    private enum Kind { HEADED, OPEN, CONTINUED }

    private record Play(String id, String folder, String file, LocalDate date, Kind kind, String host,
            LocalTime start, LocalTime end, int chats, String client) {
        long seconds() {
            return Duration.between(start, end).getSeconds();
        }

        int year() {
            return date.getYear();
        }
    }

    private record Op(String operation, Path path) {}

    private record Year(long seconds, int messages, int files) {}

    private static Play rotated(String id, String folder, String file, Kind kind, String host, String start,
            String end, int chats, String client) {
        return new Play(id, folder, file, LocalDate.parse(file.substring(0, 10)), kind, host, LocalTime.parse(start),
                LocalTime.parse(end), chats, client);
    }

    private static Play latest(String id, String folder, String date, String host, String start, String end,
            int chats, String client) {
        return new Play(id, folder, LATEST, LocalDate.parse(date), Kind.HEADED, host, LocalTime.parse(start),
                LocalTime.parse(end), chats, client);
    }

    private static final List<Play> TABLE = List.of(
            rotated("v01", "V", "2025-11-02-1.log.gz", Kind.HEADED, "hypixel.net", "18:00:00", "20:30:00", 3, "Vanilla launcher"),
            rotated("v02", "V", "2025-12-20-1.log.gz", Kind.OPEN, "hypixel.net", "21:00:00", "23:59:30", 2, "Feather"),
            rotated("v03", "V", "2025-12-21-1.log.gz", Kind.CONTINUED, "hypixel.net", "00:00:05", "00:45:00", 1, "Feather"),
            rotated("v04", "V", "2026-01-04-1.log.gz", Kind.HEADED, "minemen.club", "15:00:00", "16:00:00", 0, "Lunar"),
            rotated("v05", "V", "2026-01-04-2.log.gz", Kind.HEADED, "minemen.club", "17:00:00", "18:10:00", 2, "Lunar"),
            rotated("v06", "V", "2026-02-14-1.log.gz", Kind.HEADED, "play.cubecraft.net", "10:00:00", "12:00:00", 4, "Vanilla launcher"),
            rotated("v07", "V", "2026-03-01-1.log.gz", Kind.OPEN, "hypixel.net", "22:00:00", "23:59:50", 1, "Feather"),
            rotated("v08", "V", "2026-03-02-1.log.gz", Kind.CONTINUED, "hypixel.net", "00:00:20", "01:30:00", 2, "Feather"),
            rotated("v09", "V", "2026-04-11-1.log.gz", Kind.HEADED, "hypixel.net", "13:00:00", "14:15:00", 1, "Lunar"),
            rotated("v10", "V", "2026-05-09-1.log.gz", Kind.HEADED, "hypixel.net", "09:00:00", "09:40:00", 2, "Vanilla launcher"),
            rotated("p01", "P26", "2026-06-01-1.log.gz", Kind.HEADED, "hypixel.net", "19:00:00", "21:00:00", 3, "Prism"),
            rotated("p02", "P26", "2026-06-15-1.log.gz", Kind.OPEN, "donutsmp.net", "22:30:00", "23:59:40", 1, "Prism"),
            rotated("p03", "P26", "2026-06-16-1.log.gz", Kind.CONTINUED, "donutsmp.net", "00:00:10", "00:50:00", 1, "Prism"),
            rotated("p04", "P26", "2026-07-04-1.log.gz", Kind.HEADED, "donutsmp.net", "14:00:00", "15:30:00", 2, "Prism"),
            latest("p05", "P26", "2026-10-27", "hypixel.net", "08:00:00", "09:00:00", 2, "Prism"),
            rotated("r01", "RW", "2026-02-20-1.log.gz", Kind.HEADED, "cobblemon.example.net", "16:00:00", "18:00:00", 3, "Prism"),
            rotated("r02", "RW", "2026-02-27-1.log.gz", Kind.OPEN, "cobblemon.example.net", "23:00:00", "23:59:30", 1, "Prism"),
            rotated("r03", "RW", "2026-02-28-1.log.gz", Kind.CONTINUED, "cobblemon.example.net", "00:00:10", "00:30:00", 1, "Prism"),
            rotated("b01", "BW", "2026-01-10-1.log.gz", Kind.HEADED, "bedwarspractice.club", "20:00:00", "21:00:00", 1, "Prism"),
            rotated("b02", "BW", "2026-01-17-1.log.gz", Kind.HEADED, "bedwarspractice.club", "20:00:00", "22:00:00", 2, "Prism"),
            rotated("s01", "SB", "2026-02-01-1.log.gz", Kind.OPEN, "hypixel.net", "23:10:00", "23:59:59", 2, "Prism"),
            rotated("s02", "SB", "2026-02-02-1.log.gz", Kind.CONTINUED, "hypixel.net", "00:00:30", "02:00:00", 1, "Prism"),
            rotated("c01", "CR", "2026-03-15-1.log.gz", Kind.HEADED, "create.example.net", "10:00:00", "13:00:00", 0, "Prism"),
            rotated("f01", "FO", "2026-04-01-1.log.gz", Kind.HEADED, "2b2t.org", "01:00:00", "03:00:00", 1, "Prism"),
            rotated("f02", "FO", "2026-04-01-2.log.gz", Kind.HEADED, "2b2t.org", "05:00:00", "05:30:00", 1, "Prism"),
            rotated("h01", "HC", "2025-12-01-1.log.gz", Kind.HEADED, "hardcore.example.net", "12:00:00", "13:00:00", 2, "Prism"),
            rotated("q01", "PVP", "2026-05-20-1.log.gz", Kind.OPEN, "pvp.land", "22:00:00", "23:59:00", 3, "Prism"),
            rotated("q02", "PVP", "2026-05-21-1.log.gz", Kind.CONTINUED, "pvp.land", "00:00:05", "00:20:00", 1, "Prism"),
            rotated("n01", "SN", "2026-08-08-1.log.gz", Kind.HEADED, "snapshot.example.net", "18:00:00", "18:45:00", 0, "Prism"),
            rotated("w01", "VH", "2026-08-20-1.log.gz", Kind.HEADED, "vault.example.net", "15:00:00", "17:00:00", 2, "Prism"),
            rotated("o01", "OC", "2026-09-01-1.log.gz", Kind.HEADED, "hypixel.net", "20:00:00", "21:00:00", 2, "OneClient"),
            rotated("o02", "OC", "2026-09-05-1.log.gz", Kind.OPEN, "hypixel.net", "23:30:00", "23:59:50", 1, "OneClient"),
            rotated("o03", "OC", "2026-09-06-1.log.gz", Kind.CONTINUED, "hypixel.net", "00:00:15", "01:00:00", 2, "OneClient"),
            rotated("o04", "OC", "2026-09-12-1.log.gz", Kind.HEADED, "hypixel.net", "10:00:00", "11:30:00", 1, "OneClient"),
            rotated("l01", "L26", "2026-07-10-1.log.gz", Kind.HEADED, "hypixel.net", "20:00:00", "22:00:00", 2, "Lunar"),
            rotated("l02", "L26", "2026-07-18-1.log.gz", Kind.OPEN, "hypixel.net", "23:00:00", "23:59:45", 1, "Lunar"),
            rotated("l03", "L26", "2026-07-19-1.log.gz", Kind.CONTINUED, "hypixel.net", "00:00:10", "00:40:00", 1, "Lunar"),
            latest("l04", "L26", "2026-10-20", "hypixel.net", "19:00:00", "20:30:00", 3, "Lunar"),
            rotated("m01", "LMV", "2025-11-20-1.log.gz", Kind.HEADED, "hypixel.net", "18:00:00", "19:00:00", 1, "Lunar"),
            rotated("m02", "LMV", "2025-11-27-1.log.gz", Kind.HEADED, "hypixel.net", "18:00:00", "20:00:00", 2, "Lunar"));

    private static final Play NEXT_LUNAR = latest("l05", "L26", "2026-10-26", "hypixel.net", "18:00:00", "19:00:00", 2,
            "Lunar");

    private static final Map<String, List<String>> COPIES = Map.of("V", List.of("AD"), "OC", List.of("OCA", "OCB"));

    private static final String PRISM = "AppData/Roaming/PrismLauncher/instances/";

    private static final Map<String, String> FOLDERS = Map.ofEntries(
            Map.entry("V", "home:AppData/Roaming/.minecraft/logs"),
            Map.entry("P26", "home:" + PRISM + "26.3/minecraft/logs"),
            Map.entry("AD", "home:" + PRISM + "Ad/minecraft/logs"),
            Map.entry("RW", "home:" + PRISM + "Rowlet/minecraft/logs"),
            Map.entry("BW", "home:" + PRISM + "Bedwars/minecraft/logs"),
            Map.entry("SB", "home:" + PRISM + "Skyblock/.minecraft/logs"),
            Map.entry("CR", "home:" + PRISM + "Create/minecraft/logs"),
            Map.entry("FO", "home:" + PRISM + "Fabulously Optimized/minecraft/logs"),
            Map.entry("HC", "home:" + PRISM + "Hardcore/minecraft/logs"),
            Map.entry("PVP", "home:" + PRISM + "PvP 1.8.9/.minecraft/logs"),
            Map.entry("SN", "home:" + PRISM + "Snapshot/minecraft/logs"),
            Map.entry("VH", "home:" + PRISM + "Vault Hunters/minecraft/logs"),
            Map.entry("EM", "home:" + PRISM + "Empty/minecraft/logs"),
            Map.entry("OC", "second:OneClient/.minecraft/logs"),
            Map.entry("OCA", "second:OneClient/clusters/Skyblock Cluster/logs"),
            Map.entry("OCB", "second:OneClient/clusters/Bedwars Cluster/logs"),
            Map.entry("L26", "home:.lunarclient/profiles/26/logs"),
            Map.entry("LMV", "home:.lunarclient/offline/multiver/logs"));

    @TempDir
    Path home;

    @TempDir
    Path second;

    private Path data;
    private Path running;
    private Path game;
    private Path rowlet;
    private Path vanilla;
    private boolean linked;
    private WrappedModel model;
    private ScanStore store;
    private Map<String, Object> decksBefore;
    private final List<Op> trace = Collections.synchronizedList(new ArrayList<>());

    private Path folder(String alias) {
        String spec = FOLDERS.get(alias);
        int colon = spec.indexOf(':');
        Path root = spec.substring(0, colon).equals("home") ? home : second;
        return root.resolve(spec.substring(colon + 1));
    }

    private static String stamp(LocalTime time) {
        return String.format("[%02d:%02d:%02d]", time.getHour(), time.getMinute(), time.getSecond());
    }

    private static String text(Play p) {
        List<String> lines = new ArrayList<>();
        lines.add(stamp(p.start()) + " [main/INFO]: Launched through " + p.client() + " for fixture log " + p.id());
        if (p.kind() != Kind.CONTINUED) {
            lines.add(stamp(p.start()) + " [main/INFO]: Setting user: " + NAME);
            lines.add(stamp(p.start()) + " [Render thread/INFO]: Connecting to " + p.host() + ", 25565");
        }
        for (int i = 1; i <= p.chats(); i++) {
            lines.add(stamp(p.start().plusMinutes(i)) + " [Render thread/INFO]: [CHAT] <" + NAME + "> gg " + p.id()
                    + " number " + i);
        }
        lines.add(stamp(p.end()) + " [Render thread/INFO]: "
                + (p.kind() == Kind.OPEN ? "Saving chunks for level 'ServerLevel'" : "Stopping!"));
        return String.join("\n", lines) + "\n";
    }

    private static String fingerprint(byte[] decompressed) {
        return HexFormat.of().formatHex(LogReader.sha256().digest(decompressed));
    }

    private static String fingerprint(Play p) {
        return fingerprint(text(p).getBytes(StandardCharsets.UTF_8));
    }

    private static FileTime at(LocalDate date, LocalTime time) {
        return FileTime.from(LocalDateTime.of(date, time).atZone(ZoneId.systemDefault()).toInstant());
    }

    private void write(Path file, Play p) throws IOException {
        Files.createDirectories(file.getParent());
        byte[] bytes = text(p).getBytes(StandardCharsets.UTF_8);
        if (file.getFileName().toString().endsWith(".gz")) {
            try (OutputStream out = new GZIPOutputStream(Files.newOutputStream(file))) {
                out.write(bytes);
            }
        } else {
            Files.write(file, bytes);
        }
        Files.setLastModifiedTime(file, at(p.date(), p.end()));
    }

    private void instance(String name, String gameSub) throws IOException {
        Path dir = home.resolve(PRISM + name);
        Tree.at(dir).file("instance.cfg", "InstanceType=OneSix\nname=" + name + "\n").dir(gameSub);
    }

    private static String json(Path path) {
        return path.toString().replace("\\", "\\\\");
    }

    @BeforeEach
    void setUp() throws Exception {
        Path roaming = home.resolve("AppData/Roaming");
        data = roaming.resolve("wrapped");
        for (String name : List.of("26.3", "Ad", "Rowlet", "Bedwars", "Create", "Fabulously Optimized", "Hardcore",
                "Snapshot", "Vault Hunters", "Empty")) {
            instance(name, "minecraft");
        }
        instance("Skyblock", ".minecraft");
        instance("PvP 1.8.9", ".minecraft");
        running = home.resolve(PRISM + "26.3");
        game = running.resolve("minecraft");
        rowlet = home.resolve(PRISM + "Rowlet/minecraft");
        vanilla = roaming.resolve(".minecraft");
        Tree.at(roaming)
                .file("PrismLauncher/prismlauncher.cfg", "[General]\nInstanceDir=instances\nProxyPass=fixture-value\n")
                .file("PrismLauncher/accounts.json", "{\"accounts\":[]}")
                .file(".minecraft/launcher_profiles.json", "{\"profiles\":{\"a\":{\"name\":\"Latest release\","
                        + "\"type\":\"latest-release\"}},\"authenticationDatabase\":{\"0\":{\"displayName\":\"" + NAME
                        + "\"}}}")
                .file(".minecraft/launcher_accounts.json", "{}")
                .file(".minecraft/launcher_msa_credentials.bin", "fixture")
                .file(".minecraft/feather/options.json", "{}")
                .dir(".feather")
                .file("ModrinthApp/app.db", "fixture")
                .file("Polyfrost/OneClient/settings.json",
                        "{\"data_dir\":\"" + json(second.resolve("OneClient")) + "\",\"theme\":\"dark\"}");
        Tree.at(home).file(".lunarclient/settings/game/accounts.json", "{}")
                .file(PRISM + "Empty/minecraft/logs/debug.log", "[00:00:00] [main/INFO]: debug only\n");
        for (Play p : TABLE) {
            write(folder(p.folder()).resolve(p.file()), p);
        }
        for (Map.Entry<String, List<String>> copy : COPIES.entrySet()) {
            Path from = folder(copy.getKey());
            for (String alias : copy.getValue()) {
                Path to = Files.createDirectories(folder(alias));
                try (Stream<Path> files = Files.list(from)) {
                    for (Path file : files.toList()) {
                        Files.copy(file, to.resolve(file.getFileName()), StandardCopyOption.COPY_ATTRIBUTES);
                    }
                }
            }
        }
        Path clusters = second.resolve("OneClient/clusters");
        for (String cluster : List.of("Skyblock Cluster", "Bedwars Cluster", "Linked Cluster")) {
            Tree.at(clusters.resolve(cluster)).file(".instance.json", "{\"name\":\"" + cluster + "\"}");
        }
        linked = Links.directoryLink(clusters.resolve("Linked Cluster/logs"), folder("OC"));
        TestModels.load(vanilla, data, NAME, ID, TODAY).answerMerge(true);
        TestModels.load(rowlet, data, NAME, ID, TODAY).answerMerge(false);
        model = TestModels.load(game, data, NAME, ID, TODAY);
        model.answerMerge(true);
        decksBefore = decks(model);
    }

    @AfterEach
    void unlink() throws IOException {
        if (linked) {
            Files.delete(second.resolve("OneClient/clusters/Linked Cluster/logs"));
        }
    }

    private Env env() {
        return new Env(Env.Os.WINDOWS, home, Map.of("APPDATA", home.resolve("AppData/Roaming").toString(),
                "LOCALAPPDATA", home.resolve("AppData/Local").toString()), game, game, Optional.empty());
    }

    private ScanService service() {
        Env env = env();
        ScanFiles files = new ScanFiles(env);
        files.trace = (operation, path) -> trace.add(new Op(operation, path));
        store = ScanStore.load(data, ID);
        return new ScanService(env, files, store, Locators.all(), model, NAME, ID, id -> false, ScanService.WORLDS_STAGE,
                PATIENT_MS);
    }

    private ScanService yes() {
        ScanService service = service();
        store.choose(ScanStore.Choice.ON);
        store.save();
        return service;
    }

    private ScanSnapshot run(ScanService service) {
        ScanSnapshot snapshot = service.run(TODAY, true, progress -> {
        }).orElseThrow();
        model.applyScan(service.snapshot());
        return snapshot;
    }

    private List<Op> opened(String operation) {
        synchronized (trace) {
            return trace.stream().filter(op -> op.operation().equals(operation)).toList();
        }
    }

    private static List<Play> plays(Predicate<Play> keep) {
        return TABLE.stream().filter(keep).toList();
    }

    private static Map<Integer, Year> expected(List<Play> plays) {
        Map<Integer, Year> out = new TreeMap<>();
        for (Play p : plays) {
            Year y = out.getOrDefault(p.year(), new Year(0, 0, 0));
            out.put(p.year(), new Year(y.seconds() + p.seconds(), y.messages() + p.chats(), y.files() + 1));
        }
        return out;
    }

    private Map<Integer, Year> measured() {
        Map<Integer, Year> out = new TreeMap<>();
        for (int year : model.years()) {
            List<Card> deck = model.deck(year, true);
            Card.Summary summary = deck.stream().filter(Card.Summary.class::isInstance).map(Card.Summary.class::cast)
                    .findFirst().orElseThrow();
            Card.Title title = deck.stream().filter(Card.Title.class::isInstance).map(Card.Title.class::cast)
                    .findFirst().orElseThrow();
            long seconds = Arrays.stream(summary.extras().secondsByHour()).sum();
            out.put(year, new Year(seconds, summary.extras().messagesSent(),
                    title.coverage().map(Coverage::files).orElse(0)));
        }
        return out;
    }

    private Set<String> totalView(ScanSnapshot snapshot) {
        Set<String> out = new HashSet<>();
        TotalStore.load(data, ID).records().forEach(r -> out.add(r.fingerprint()));
        HistoryLoader.load(LogDirs.only(game), InstanceCache.load(game), TODAY, NAME).forEach(r -> out.add(r.fingerprint()));
        snapshot.records().forEach(r -> out.add(r.fingerprint()));
        return out;
    }

    private static Set<String> fingerprints(List<Play> plays) {
        return plays.stream().map(WholePcTest::fingerprint).collect(Collectors.toSet());
    }

    private Set<String> contentsUnder(Path... roots) throws IOException {
        Set<String> out = new HashSet<>();
        ScanFiles names = new ScanFiles(env());
        for (Path root : roots) {
            try (Stream<Path> walk = Files.walk(root)) {
                for (Path file : walk.filter(Files::isRegularFile).toList()) {
                    if (names.isLogName(file.getFileName().toString())) {
                        out.add(LogReader.stream(file, line -> {
                        }).orElseThrow());
                    }
                }
            }
        }
        return out;
    }

    private Map<String, String> state() throws IOException {
        Map<String, String> out = new TreeMap<>();
        for (Path root : List.of(home, second)) {
            try (Stream<Path> walk = Files.walk(root)) {
                for (Path path : walk.toList()) {
                    if (path.startsWith(running) || path.startsWith(data)) {
                        continue;
                    }
                    BasicFileAttributes attrs = Files.readAttributes(path, BasicFileAttributes.class,
                            LinkOption.NOFOLLOW_LINKS);
                    out.put(path.toString(), attrs.isDirectory() + " " + attrs.size() + " "
                            + attrs.lastModifiedTime().toMillis());
                }
            }
        }
        return out;
    }

    private static Map<String, Object> decks(WrappedModel model) {
        WrappedData data = model.data();
        Map<String, Object> out = new HashMap<>();
        for (int year : data.years()) {
            if (data.instanceYears().contains(year)) {
                out.put("instance " + year, plain(data.instanceDeck().apply(year)));
            }
            out.put("total " + year, plain(data.totalDeck().apply(year)));
        }
        return out;
    }

    private static Map<String, Object> only(Map<String, Object> decks, String prefix) {
        Map<String, Object> out = new LinkedHashMap<>();
        decks.forEach((key, value) -> {
            if (key.startsWith(prefix)) {
                out.put(key, value);
            }
        });
        return out;
    }

    private static Object plain(Object o) {
        if (o instanceof Record r) {
            List<Object> out = new ArrayList<>();
            out.add(r.getClass().getName());
            for (RecordComponent c : r.getClass().getRecordComponents()) {
                try {
                    out.add(plain(c.getAccessor().invoke(r)));
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
            }
            return out;
        }
        if (o instanceof long[] a) {
            return Arrays.stream(a).boxed().toList();
        }
        if (o instanceof Optional<?> op) {
            return op.map(WholePcTest::plain);
        }
        if (o instanceof Set<?> s) {
            return s.stream().map(WholePcTest::plain).collect(Collectors.toSet());
        }
        if (o instanceof Collection<?> c) {
            return c.stream().map(WholePcTest::plain).toList();
        }
        if (o instanceof Map<?, ?> m) {
            Map<Object, Object> out = new HashMap<>();
            m.forEach((k, v) -> out.put(plain(k), plain(v)));
            return out;
        }
        return o;
    }

    @Test
    void everyLogCountsOnce() throws IOException {
        Set<String> tree = contentsUnder(home, second);
        assertEquals(fingerprints(TABLE), tree);
        Set<String> rowletContents = contentsUnder(rowlet.resolve("logs"));
        assertEquals(fingerprints(plays(p -> p.folder().equals("RW"))), rowletContents);
        Set<String> wanted = new HashSet<>(tree);
        wanted.removeAll(rowletContents);
        ScanSnapshot snapshot = run(yes());
        Set<String> view = totalView(snapshot);
        assertEquals(wanted, view);
        assertEquals(tree.size() - rowletContents.size(), view.size());
        Map<Integer, Year> expected = expected(plays(p -> !p.folder().equals("RW")));
        assertEquals(expected, measured());
        assertEquals(view.size(), measured().values().stream().mapToInt(Year::files).sum());
    }

    @Test
    void instanceViewIsUnchangedByScan() {
        Map<String, Object> before = only(decksBefore, "instance ");
        assertFalse(before.isEmpty());
        ScanService service = yes();
        run(service);
        assertNotEquals(only(decksBefore, "total "), only(decks(model), "total "));
        assertEquals(before, only(decks(model), "instance "));
        run(service);
        assertEquals(before, only(decks(model), "instance "));
    }

    @Test
    void declinedInstanceNeverAppears() {
        ScanService service = yes();
        ScanSnapshot first = run(service);
        Set<String> rowletPrints = fingerprints(plays(p -> p.folder().equals("RW")));
        Set<String> without = totalView(first);
        for (String print : rowletPrints) {
            assertFalse(without.contains(print), print);
        }
        Path rowletLogs = rowlet.resolve("logs").toAbsolutePath().normalize();
        for (Op op : opened("readLog")) {
            assertFalse(op.path().toAbsolutePath().normalize().startsWith(rowletLogs), op.toString());
        }
        String key = TotalStore.key(rowlet.resolve("logs"));
        ScanView.Row row = service.rows().stream().filter(r -> r.key().equals(key)).findFirst().orElseThrow();
        assertEquals(ScanView.State.DECLINED, row.state());
        assertFalse(row.on());
        Map<String, ScanView.State> states = service.rows().stream()
                .collect(Collectors.toMap(ScanView.Row::key, ScanView.Row::state));
        assertEquals(ScanView.State.THIS_INSTANCE, states.get(TotalStore.key(game.resolve("logs"))));
        assertEquals(ScanView.State.IN_TOTAL, states.get(TotalStore.key(vanilla.resolve("logs"))));
        store.setToggle(key, true);
        store.save();
        ScanSnapshot again = run(service);
        Set<String> with = totalView(again);
        Set<String> added = new HashSet<>(with);
        added.removeAll(without);
        assertEquals(rowletPrints, added);
        assertTrue(with.containsAll(without));
        assertEquals(expected(TABLE), measured());
    }

    @Test
    void scanOffEqualsBefore() {
        assertFalse(Files.exists(data.resolve("scan")));
        Map<String, Object> control = decks(TestModels.load(game, data, NAME, ID, TODAY));
        assertEquals(control, decksBefore);
        ScanService service = yes();
        run(service);
        assertNotEquals(control, decks(model));
        store.choose(ScanStore.Choice.OFF);
        store.save();
        assertEquals(Optional.empty(), service.run(TODAY, true, progress -> {
        }));
        model.applyScan(service.snapshot());
        assertEquals(control, decks(model));
        assertEquals(control, decks(TestModels.load(game, data, NAME, ID, TODAY)));
    }

    @Test
    void secondRunOpensNoLog() {
        ScanService service = yes();
        ScanSnapshot first = run(service);
        assertFalse(opened("readLog").isEmpty());
        trace.clear();
        ScanSnapshot again = run(service);
        Set<Path> logs = opened("readLog").stream().map(op -> op.path().toAbsolutePath().normalize())
                .collect(Collectors.toSet());
        assertEquals(Set.of(folder("L26").resolve(LATEST).toAbsolutePath().normalize()), logs);
        assertEquals(opened("readLog").size(), logs.size());
        assertEquals(totalView(first), totalView(again));
        assertEquals(expected(plays(p -> !p.folder().equals("RW"))), measured());
    }

    @Test
    void foreignLatestCountsOnceAcrossRotation() throws IOException {
        Play lunar = TABLE.stream().filter(p -> p.id().equals("l04")).findFirst().orElseThrow();
        Map<Integer, Year> expected = expected(plays(p -> !p.folder().equals("RW")));
        ScanService service = yes();
        Set<String> first = totalView(run(service));
        assertTrue(first.contains(fingerprint(lunar)));
        assertEquals(expected, measured());
        Path logs = folder("L26");
        Path rotated = logs.resolve(lunar.date() + "-1.log.gz");
        write(rotated, lunar);
        Files.delete(logs.resolve(LATEST));
        write(logs.resolve(LATEST), NEXT_LUNAR);
        Set<String> afterRotation = totalView(run(service));
        Set<String> grown = new HashSet<>(first);
        grown.add(fingerprint(NEXT_LUNAR));
        assertEquals(grown, afterRotation);
        List<Play> after = new ArrayList<>(plays(p -> !p.folder().equals("RW")));
        after.add(NEXT_LUNAR);
        assertEquals(expected(after), measured());
        String key = TotalStore.key(logs);
        assertEquals(fingerprint(lunar), store.sources().get(key).files().get(rotated.getFileName().toString())
                .fingerprint());
        assertFalse(store.sources().get(key).files().containsKey(LATEST));
        Set<String> third = totalView(run(service));
        assertEquals(grown, third);
        assertEquals(expected(after), measured());
    }

    @Test
    void runningInstanceFoldersAreNeverRead() {
        ScanService service = yes();
        run(service);
        run(service);
        Set<String> own = model.ownLogDirKeys();
        assertTrue(own.contains(TotalStore.key(game.resolve("logs"))));
        List<Op> reads = opened("readLog");
        assertFalse(reads.isEmpty());
        for (Op op : reads) {
            assertFalse(own.contains(TotalStore.key(op.path().getParent())), op.toString());
        }
    }

    @Test
    void nothingIsWrittenInsideOtherInstances() throws IOException {
        Map<String, String> before = state();
        ScanService service = yes();
        run(service);
        run(service);
        store.setToggle(TotalStore.key(rowlet.resolve("logs")), true);
        store.save();
        run(service);
        store.choose(ScanStore.Choice.OFF);
        store.save();
        model.applyScan(service.snapshot());
        assertEquals(before, state());
    }

    @Test
    void onlyAllowlistedFilesWereOpened() {
        ScanService service = yes();
        run(service);
        ScanFiles names = new ScanFiles(env());
        Set<String> operations = new HashSet<>();
        Set<String> pointers = new HashSet<>();
        synchronized (trace) {
            for (Op op : trace) {
                operations.add(op.operation());
                Path name = op.path().getFileName();
                assertFalse(name != null && PLANTED.contains(name.toString()), op.toString());
                if (op.operation().equals("readLog")) {
                    assertTrue(names.isLogName(name.toString()), op.toString());
                } else if (op.operation().equals("pointer")) {
                    assertTrue(ScanFiles.POINTER_NAMES.contains(name.toString()), op.toString());
                    pointers.add(name.toString());
                }
            }
        }
        assertTrue(Set.of("isDirectory", "list", "readLog", "pointer", "userCacheNames", "worlds", "worldIdentities")
                .containsAll(operations),
                operations.toString());
        assertTrue(pointers.containsAll(Set.of("prismlauncher.cfg", "launcher_profiles.json", "settings.json")),
                pointers.toString());
        assertTrue(operations.contains("readLog"));
    }
}
