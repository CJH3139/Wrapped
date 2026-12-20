package com.wrapped.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wrapped.TestModels;
import com.wrapped.WrappedModel;
import com.wrapped.cards.Card;
import com.wrapped.store.ScanStore;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

@EnabledIfEnvironmentVariable(named = "WRAPPED_DEMO_CHECK", matches = ".+")
class DemoPcCheck {
    private static final UUID ID = UUID.nameUUIDFromBytes(("OfflinePlayer:" + DemoPc.NAME).getBytes(StandardCharsets.UTF_8));
    private static final Set<String> DECOYS = Set.of("launcher_accounts.json", "launcher_msa_credentials.bin",
            "accounts.json", "app.db");

    private record Op(String operation, Path path) {}

    private record Numbers(long seconds, int messages, int servers) {}

    @TempDir
    Path data;

    private final List<Op> trace = Collections.synchronizedList(new ArrayList<>());
    private WrappedModel model;
    private ScanService service;
    private ScanStore store;

    private static Optional<Numbers> numbers(WrappedModel model, int year, boolean total) {
        return model.built(year, total).flatMap(deck -> deck.stream().filter(Card.Summary.class::isInstance)
                .map(Card.Summary.class::cast).findFirst())
                .map(s -> new Numbers(Arrays.stream(s.extras().secondsByHour()).sum(), s.extras().messagesSent(),
                        s.extras().servers()));
    }

    private Map<Integer, Numbers> totals() {
        Map<Integer, Numbers> out = new TreeMap<>();
        for (int year : model.years()) {
            numbers(model, year, true).ifPresent(n -> out.put(year, n));
        }
        return out;
    }

    private void rescan() {
        service.run(DemoPc.TODAY, true, progress -> {
        }).orElseThrow();
        model.applyScan(service.snapshot());
    }

    private String key(String label) {
        return service.rows().stream().filter(r -> r.label().equals(label)).findFirst().orElseThrow().key();
    }

    private static void near(long expected, long actual, String what) {
        assertTrue(Math.abs(expected - actual) <= 60, what + ": expected " + DemoPc.hours(expected) + " (" + expected
                + " s) but was " + DemoPc.hours(actual) + " (" + actual + " s)");
    }

    @Test
    void demoPcScansAsPlanned() throws IOException {
        Path root = Path.of(System.getenv("WRAPPED_DEMO_CHECK")).toAbsolutePath().normalize();
        Path own = root.resolve("game").resolve("wrapped");
        boolean existed = Files.exists(own);
        try {
            check(root);
        } finally {
            if (!existed && Files.exists(own)) {
                try (Stream<Path> walk = Files.walk(own)) {
                    for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
                        Files.delete(p);
                    }
                }
            }
        }
    }

    private void check(Path root) {
        Path home = root.resolve("home");
        Path game = root.resolve("game");
        Env env = new Env(Env.Os.WINDOWS, home, Map.of(
                "APPDATA", home.resolve("AppData").resolve("Roaming").toString(),
                "LOCALAPPDATA", home.resolve("AppData").resolve("Local").toString()), game, game, Optional.empty());
        ScanFiles files = new ScanFiles(env);
        files.trace = (operation, path) -> trace.add(new Op(operation, path));
        List<DemoPc.Play> table = DemoPc.table();

        List<Source> discovered = new Discovery(env, files, Locators.all()).run(List.of());
        System.out.println("Discovery.run sources: " + discovered.size());

        store = ScanStore.load(data, ID);
        store.choose(ScanStore.Choice.ON);
        store.save();
        model = TestModels.load(game, data, DemoPc.NAME, ID, DemoPc.TODAY);
        service = new ScanService(env, files, store, Locators.all(), model, DemoPc.NAME, ID, id -> false,
                ScanService.WORLDS_STAGE, 120_000);
        List<String> present = service.launchersPresent();
        System.out.println("Offline UUID of " + DemoPc.NAME + ": " + ID);
        System.out.println("launchersPresent(): " + present);
        rescan();
        System.out.println("Sources (rows):");
        for (ScanView.Row row : service.rows()) {
            System.out.println(String.format("  %-20s %-22s logs=%-3d on=%-5s best=%-5s %s", row.launcher(), row.label(),
                    row.logs(), row.on(), row.bestEffort(), row.path()));
        }

        Map<Integer, Long> expected = DemoPc.secondsByYear(table);
        Map<Integer, Long> instanceExpected = DemoPc.secondsByYear(
                table.stream().filter(p -> p.folder().equals("GAME")).toList());
        Map<Integer, Numbers> totals = totals();
        totals.forEach((year, n) -> System.out.println("Total " + year + ": " + DemoPc.hours(n.seconds()) + " ("
                + n.seconds() + " s), chat sent " + n.messages() + ", servers " + n.servers()));
        Numbers instance = numbers(model, 2026, false).orElseThrow();
        System.out.println("Instance 2026: " + DemoPc.hours(instance.seconds()) + " (" + instance.seconds()
                + " s), chat sent " + instance.messages() + ", servers " + instance.servers());
        expected.forEach((year, s) -> System.out.println("Generator " + year + ": " + DemoPc.hours(s) + " (" + s + " s)"));

        assertEquals(List.of("Minecraft Launcher", "Prism Launcher", "Modrinth App", "CurseForge", "Lunar Client",
                "PvPLounge"), present);
        assertEquals(10, service.rows().size());
        assertEquals(expected.keySet(), totals.keySet());
        expected.forEach((year, s) -> near(s, totals.get(year).seconds(), "Total " + year));
        near(instanceExpected.get(2026), instance.seconds(), "Instance 2026");

        long base = totals.get(2026).seconds();
        long cf = DemoPc.secondsByYear(table.stream().filter(p -> p.folder().equals("CF")).toList()).get(2026);
        long survival = DemoPc.secondsByYear(table.stream().filter(p -> p.folder().equals("PS")).toList()).get(2026);
        String cfKey = key("All The Demo Mods");
        String survivalKey = key("Survival");
        String backupKey = key("Backup Copy");

        store.setToggle(cfKey, false);
        rescan();
        long withoutCf = totals().get(2026).seconds();
        System.out.println("2026 with All The Demo Mods off: " + DemoPc.hours(withoutCf) + ", NeoForge pack adds "
                + DemoPc.hours(base - withoutCf));
        near(cf, base - withoutCf, "NeoForge contribution");
        assertTrue(base - withoutCf > 0);
        store.setToggle(cfKey, true);

        store.setToggle(backupKey, false);
        rescan();
        long noBackup = totals().get(2026).seconds();
        System.out.println("2026 with Backup Copy off: " + DemoPc.hours(noBackup));
        assertEquals(base, noBackup);

        store.setToggle(backupKey, true);
        store.setToggle(survivalKey, false);
        rescan();
        long noSurvival = totals().get(2026).seconds();
        System.out.println("2026 with Survival off, Backup Copy on: " + DemoPc.hours(noSurvival));
        assertEquals(base, noSurvival);

        store.setToggle(backupKey, false);
        rescan();
        long neither = totals().get(2026).seconds();
        System.out.println("2026 with both off: " + DemoPc.hours(neither) + ", removed " + DemoPc.hours(base - neither));
        near(survival, base - neither, "Survival removal");

        List<Op> decoys;
        List<Op> outside;
        synchronized (trace) {
            decoys = trace.stream().filter(op -> op.path().getFileName() != null
                    && DECOYS.contains(op.path().getFileName().toString())).toList();
            outside = trace.stream().filter(op -> !op.path().toAbsolutePath().normalize().startsWith(root)).toList();
            System.out.println("Trace ops: " + trace.size() + ", on decoys: " + decoys.size() + ", outside demo root: "
                    + outside.stream().map(op -> op.operation() + " " + op.path()).distinct().toList());
        }
        assertTrue(decoys.isEmpty(), decoys.toString());
        assertTrue(outside.stream().noneMatch(op -> !op.operation().equals("list") && !op.operation().equals("isDirectory")),
                outside.toString());
    }
}
