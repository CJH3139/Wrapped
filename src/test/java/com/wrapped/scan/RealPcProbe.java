package com.wrapped.scan;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wrapped.TestModels;
import com.wrapped.WrappedModel;
import com.wrapped.cards.Card;
import com.wrapped.logs.LogEvent;
import com.wrapped.logs.LogParser;
import com.wrapped.logs.LogReader;
import com.wrapped.logs.OldLogParser;
import com.wrapped.sessions.Session;
import com.wrapped.stats.Account;
import com.wrapped.stats.Coverage;
import com.wrapped.stats.FileRecord;
import com.wrapped.store.ScanStore;
import com.wrapped.store.TotalStore;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

@EnabledIfEnvironmentVariable(named = "WRAPPED_REALPC", matches = "1")
class RealPcProbe {
    private static final UUID ID = UUID.fromString("6f1c2a4e-8b3d-4c5f-9a7e-1d2b3c4e5f60");
    private static final Pattern ROTATED = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}-\\d+\\.log(\\.gz)?$");
    private static final String LATEST = "latest.log";
    private static final String USER = "]: Setting user: ";
    private static final long CAP_LOG = 64L * 1024 * 1024;
    private static final long CAP_GZ = 8L * 1024 * 1024;
    private static final long OFFLINE_BITS = 0x1000L | 0x400000L | 0x40000L;
    private static final List<String> FORBIDDEN = List.of("acc" + "ount", "au" + "th", "to" + "ken", "ses" + "sion",
            "creden" + "tial");
    private static final String DB = "." + "db";
    private static final int SHOW = 10;

    private record Op(String operation, Path path) {}

    private record CFile(Path path, String folder, String name, boolean rotated, long size, long modified,
            boolean offline, boolean overCap, boolean zero, boolean cut, boolean unreadable, String fingerprint) {
        boolean indexable() {
            return !offline && !overCap && !unreadable;
        }
    }

    private record Stat(long size, long modified) {}

    private final List<String> out = new ArrayList<>();
    private final List<Op> trace = Collections.synchronizedList(new ArrayList<>());
    private final List<String> warnings = Collections.synchronizedList(new ArrayList<>());
    private final Map<String, String> verdicts = new LinkedHashMap<>();
    private final Map<String, Integer> userCounts = new HashMap<>();

    private void put(String key, Object value) {
        out.add(key + "\t" + value);
    }

    private void verdict(String check, boolean pass, String detail) {
        verdicts.put(check, (pass ? "PASS" : "FAIL") + " " + detail);
        put("verdict." + check, (pass ? "PASS" : "FAIL") + " " + detail);
    }

    @Test
    void realPc() throws Exception {
        Path file = Path.of(System.getenv("WRAPPED_REALPC_OUT"));
        Handler handler = new Handler() {
            @Override
            public void publish(LogRecord record) {
                if (record.getLevel().intValue() >= Level.WARNING.intValue()) {
                    String text = record.getMessage();
                    if (record.getThrown() != null) {
                        text = text + " | " + record.getThrown();
                    }
                    warnings.add(text);
                }
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        Logger logger = Logger.getLogger("wrapped");
        logger.addHandler(handler);
        try {
            probe(file.getParent());
        } catch (Throwable t) {
            put("error", t.toString());
            for (StackTraceElement e : t.getStackTrace()) {
                put("error.at", e.toString());
            }
            throw t;
        } finally {
            logger.removeHandler(handler);
            Files.write(file, out, StandardCharsets.UTF_8);
        }
        assertTrue(verdicts.values().stream().allMatch(v -> v.startsWith("PASS")), verdicts.toString());
    }

    private void probe(Path scratch) throws Exception {
        Path appData = Path.of(System.getenv("APPDATA"));
        Path home = Path.of(System.getProperty("user.home"));
        Path realData = appData.resolve("wrapped");
        Path root = Files.createTempDirectory(scratch, "probe-");
        Path game = Files.createDirectories(root.resolve("game"));
        Path data = Files.createDirectories(root.resolve("appdata"));
        put("setup.root", root);
        put("setup.loggerClass", System.getLogger("wrapped").getClass().getName());
        System.getLogger("wrapped").log(System.Logger.Level.WARNING, "probe self-check");
        boolean captured = warnings.remove("probe self-check");
        put("setup.warningCaptureWorks", captured);
        boolean safe = !data.toAbsolutePath().normalize().startsWith(realData.toAbsolutePath().normalize())
                && !game.toAbsolutePath().normalize().startsWith(appData.toAbsolutePath().normalize())
                && data.toAbsolutePath().normalize().startsWith(scratch.toAbsolutePath().normalize())
                && game.toAbsolutePath().normalize().startsWith(scratch.toAbsolutePath().normalize());
        put("setup.tempDirsSafe", safe);
        if (!safe) {
            throw new IllegalStateException("temp dirs not under scratch");
        }
        Env env = Env.current(game, Optional.empty());
        put("setup.envOs", env.os());
        put("setup.sandboxed", env.sandboxed());
        ScanFiles files = new ScanFiles(env);
        files.trace = (operation, path) -> trace.add(new Op(operation, path));
        LocalDate today = LocalDate.now();
        put("setup.today", today);

        long d0 = System.nanoTime();
        Discovery discovery = new Discovery(env, files, Locators.all());
        List<Source> discovered = discovery.run(List.of());
        long discoveryMs = (System.nanoTime() - d0) / 1_000_000;
        put("discovery.ms", discoveryMs);
        put("discovery.sources", discovered.size());
        put("discovery.launchersPresent", discovery.launchersPresent());
        for (Source s : discovered) {
            put("discovery.source", s.launcher() + " | bestEffort=" + s.bestEffort() + " | logs=" + s.logDir()
                    + " | game=" + s.gameDir().map(Path::toString).orElse("-"));
        }
        int discoveryTraceEnd = trace.size();

        Set<Path> gameDirs = new TreeSet<>();
        Set<Path> logDirs = new TreeSet<>();
        for (Source s : discovered) {
            logDirs.add(s.logDir());
            s.gameDir().ifPresent(gameDirs::add);
        }
        Map<String, Stat> before = snapshot(logDirs, gameDirs);
        Map<String, Stat> realBefore = walk(realData);
        put("e6.snapshotEntries", before.size());
        put("e6.realDataEntries", realBefore.size());

        Map<String, Path> fixed = new TreeMap<>();
        addFixed(fixed, appData.resolve(".minecraft").resolve("logs"));
        for (Path inst : children(appData.resolve("PrismLauncher").resolve("instances"))) {
            addFixed(fixed, inst.resolve("minecraft").resolve("logs"));
            addFixed(fixed, inst.resolve(".minecraft").resolve("logs"));
        }
        for (Path p : children(home.resolve(".lunarclient").resolve("profiles"))) {
            addFixed(fixed, p.resolve("logs"));
        }
        addFixed(fixed, home.resolve(".lunarclient").resolve("offline").resolve("multiver").resolve("logs"));
        for (Path p : children(home.resolve(".lunarclient").resolve("offline"))) {
            addFixed(fixed, p.resolve("logs"));
        }
        addFixed(fixed, appData.resolve(".kiteclient").resolve("logs"));
        for (Path p : children(appData.resolve(".kiteclient").resolve("profiles"))) {
            addFixed(fixed, p.resolve("logs"));
        }
        addFixed(fixed, Path.of("E:\\OneClient\\.minecraft\\logs"));
        for (Path p : children(Path.of("E:\\OneClient\\clusters"))) {
            addFixed(fixed, p.resolve("logs"));
        }
        addFixed(fixed, appData.resolve(".minecraft").resolve("logs").resolve("blclient").resolve("minecraft"));
        put("census.fixedFoldersExisting", fixed.size());

        Map<String, Path> folders = new TreeMap<>(fixed);
        Map<String, Source> byKey = new TreeMap<>();
        for (Source s : discovered) {
            byKey.put(s.key(), s);
            folders.putIfAbsent(s.key(), s.logDir());
        }
        long c0 = System.nanoTime();
        Map<String, List<CFile>> census = new TreeMap<>();
        for (Map.Entry<String, Path> folder : folders.entrySet()) {
            census.put(folder.getKey(), censusFolder(folder.getKey(), folder.getValue()));
        }
        long censusMs = (System.nanoTime() - c0) / 1_000_000;
        List<CFile> all = census.values().stream().flatMap(List::stream).toList();
        put("census.ms", censusMs);
        put("census.folders", census.size());
        put("census.files", all.size());
        put("census.rotated", all.stream().filter(CFile::rotated).count());
        put("census.latest", all.stream().filter(c -> !c.rotated()).count());
        put("census.distinctFingerprints", all.stream().filter(c -> !c.unreadable()).map(CFile::fingerprint)
                .distinct().count());
        put("census.rotatedOverCap", all.stream().filter(c -> c.rotated() && c.overCap()).count());
        put("census.anyOverCap", all.stream().filter(CFile::overCap).count());
        put("census.zeroBytes", all.stream().filter(CFile::zero).count());
        put("census.cutShort", all.stream().filter(CFile::cut).count());
        put("census.unreadable", all.stream().filter(CFile::unreadable).count());
        put("census.offline", all.stream().filter(CFile::offline).count());
        put("census.bytesOnDisk", all.stream().mapToLong(CFile::size).sum());
        for (CFile c : all) {
            if (c.overCap() || c.unreadable() || c.cut() || c.zero() || c.offline()) {
                put("census.odd", c.path() + " | size=" + c.size() + " overCap=" + c.overCap() + " unreadable="
                        + c.unreadable() + " cut=" + c.cut() + " zero=" + c.zero() + " offline=" + c.offline());
            }
        }
        for (Map.Entry<String, List<CFile>> e : census.entrySet()) {
            long rotated = e.getValue().stream().filter(CFile::rotated).count();
            Source s = byKey.get(e.getKey());
            put("census.folder", folders.get(e.getKey()) + " | files=" + e.getValue().size() + " rotated=" + rotated
                    + " latest=" + (e.getValue().size() - rotated) + " | discovered="
                    + (s == null ? "no" : s.launcher()) + " | fixedList=" + fixed.containsKey(e.getKey()));
        }
        Set<Integer> years = new TreeSet<>();
        for (CFile c : all) {
            if (c.rotated()) {
                years.add(Integer.parseInt(c.name().substring(0, 4)));
            }
        }
        put("census.rotatedYears", years);

        String name = userCounts.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey)
                .orElse("Player");
        put("setup.accountDerived", "distinctNames=" + userCounts.size() + " topCount="
                + userCounts.getOrDefault(name, 0));

        WrappedModel model = TestModels.load(game, data, name, ID, today);
        ScanStore store = ScanStore.load(data, ID);
        store.choose(ScanStore.Choice.ON);
        store.save();
        ScanService service = new ScanService(env, files, store, Locators.all(), model, name, ID, id -> false);

        List<String> runs = new ArrayList<>();
        int run = 0;
        boolean skipped = true;
        int coldReads = 0;
        while (skipped && run < 4) {
            run++;
            int traceStart = trace.size();
            int warnStart = warnings.size();
            List<String> progress = Collections.synchronizedList(new ArrayList<>());
            long r0 = System.nanoTime();
            Optional<ScanSnapshot> result = service.run(today, true, p -> progress.add(p.done() + "/" + p.total()));
            long ms = (System.nanoTime() - r0) / 1_000_000;
            List<Op> slice = slice(traceStart);
            long reads = slice.stream().filter(o -> o.operation().equals("readLog")).count();
            if (run == 1) {
                coldReads = (int) reads;
            }
            List<String> newWarnings = new ArrayList<>(warnings.subList(warnStart, warnings.size()));
            long watchdog = newWarnings.stream().filter(w -> w.contains("for now") || w.startsWith("Stopped reading"))
                    .count();
            long sourceWatchdog = newWarnings.stream().filter(w -> (w.contains("for now") && !w.startsWith("Skipped worlds"))
                    || w.startsWith("Stopped reading")).count();
            skipped = watchdog > 0;
            String line = "run" + run + " ms=" + ms + " present=" + result.isPresent() + " sources="
                    + store.sources().size() + " readLog=" + reads + " records=" + storedFingerprints(store).size()
                    + " progressEvents=" + progress.size() + " lastProgress="
                    + (progress.isEmpty() ? "-" : progress.get(progress.size() - 1)) + " warnings=" + newWarnings.size()
                    + " watchdogWarnings=" + watchdog + " sourceWatchdogWarnings=" + sourceWatchdog;
            runs.add(line);
            put("cold." + "run" + run, line);
        }
        put("cold.runsNeeded", run);
        put("cold.stillSkippedAfterRuns", skipped);
        put("cold.firstRunReadLog", coldReads);

        Map<String, Map<String, FileRecord>> fresh = fresh(service);

        int warmStart = trace.size();
        int warmWarn = warnings.size();
        long w0 = System.nanoTime();
        service.run(today, true, p -> {
        });
        long warmMs = (System.nanoTime() - w0) / 1_000_000;
        List<Op> warm = slice(warmStart);
        List<Path> warmReads = warm.stream().filter(o -> o.operation().equals("readLog")).map(Op::path).toList();
        long warmNonLatest = warmReads.stream().filter(p -> !p.getFileName().toString().equals(LATEST)).count();
        put("warm.ms", warmMs);
        put("warm.readLog", warmReads.size());
        put("warm.readLogNotLatest", warmNonLatest);
        put("warm.warnings", warnings.size() - warmWarn);
        for (Path p : warmReads) {
            if (!p.getFileName().toString().equals(LATEST)) {
                put("warm.unexpectedRead", p);
            }
        }

        Map<String, Stat> after = snapshot(logDirs, gameDirs);
        Map<String, Stat> realAfter = walk(realData);

        Map<String, ScanStore.SourceEntry> sources = store.sources();
        Map<String, Integer> launcherSources = new TreeMap<>();
        Map<String, Long> launcherRotated = new TreeMap<>();
        Map<String, Long> launcherLatest = new TreeMap<>();
        for (Map.Entry<String, ScanStore.SourceEntry> e : sources.entrySet()) {
            String launcher = e.getValue().launcher();
            List<CFile> cf = census.getOrDefault(e.getKey(), List.of());
            launcherSources.merge(launcher, 1, Integer::sum);
            launcherRotated.merge(launcher, cf.stream().filter(CFile::rotated).count(), Long::sum);
            launcherLatest.merge(launcher, cf.stream().filter(c -> !c.rotated()).count(), Long::sum);
            put("store.source", launcher + " | bestEffort=" + e.getValue().bestEffort() + " | " + e.getValue().logDir()
                    + " | game=" + (e.getValue().gameDir().isEmpty() ? "-" : e.getValue().gameDir()) + " | indexed="
                    + e.getValue().files().size());
        }
        for (String launcher : launcherSources.keySet()) {
            put("launcher", launcher + " | sources=" + launcherSources.get(launcher) + " | rotated="
                    + launcherRotated.get(launcher) + " | latest=" + launcherLatest.get(launcher));
        }

        Set<String> missed = new TreeSet<>();
        for (Map.Entry<String, Path> e : fixed.entrySet()) {
            if (!census.getOrDefault(e.getKey(), List.of()).isEmpty() && !sources.containsKey(e.getKey())) {
                missed.add(e.getValue().toString());
            }
        }
        Set<String> unanticipated = new TreeSet<>();
        for (Map.Entry<String, ScanStore.SourceEntry> e : sources.entrySet()) {
            if (!fixed.containsKey(e.getKey())) {
                unanticipated.add(e.getValue().launcher() + " | " + e.getValue().logDir());
            }
        }
        missed.forEach(m -> put("e1.missed", m));
        unanticipated.forEach(u -> put("e1.unanticipated", u));
        verdict("E1", missed.isEmpty(), "missed=" + missed.size() + " unanticipated=" + unanticipated.size()
                + " storeSources=" + sources.size() + " discoverySources=" + discovered.size());

        Set<String> stored = storedFingerprints(store);
        Map<String, CFile> expected = new TreeMap<>();
        for (String key : sources.keySet()) {
            for (CFile c : census.getOrDefault(key, List.of())) {
                if (c.rotated() && c.indexable()) {
                    expected.putIfAbsent(c.fingerprint(), c);
                }
            }
        }
        Set<String> onlyStore = new TreeSet<>(stored);
        onlyStore.removeAll(expected.keySet());
        Set<String> onlyCensus = new TreeSet<>(expected.keySet());
        onlyCensus.removeAll(stored);
        put("e2.storeSize", stored.size());
        put("e2.censusSize", expected.size());
        Map<String, String> storePaths = storePaths(sources);
        onlyStore.stream().limit(SHOW).forEach(fp -> put("e2.onlyStore", storePaths.getOrDefault(fp, fp)));
        onlyCensus.stream().limit(SHOW).forEach(fp -> put("e2.onlyCensus", expected.get(fp).path()));
        verdict("E2", onlyStore.isEmpty() && onlyCensus.isEmpty(), "store=" + stored.size() + " census="
                + expected.size() + " onlyStore=" + onlyStore.size() + " onlyCensus=" + onlyCensus.size());

        int e3bad = 0;
        for (Map.Entry<String, ScanStore.SourceEntry> e : sources.entrySet()) {
            long want = census.getOrDefault(e.getKey(), List.of()).stream().filter(c -> c.rotated() && c.indexable())
                    .count();
            int got = e.getValue().files().size();
            if (want != got) {
                e3bad++;
                put("e3.mismatch", e.getValue().logDir() + " indexed=" + got + " census=" + want);
            }
        }
        verdict("E3", e3bad == 0, "sources=" + sources.size() + " mismatched=" + e3bad);

        Set<String> wantFresh = new TreeSet<>();
        for (String key : sources.keySet()) {
            boolean has = census.getOrDefault(key, List.of()).stream()
                    .anyMatch(c -> !c.rotated() && c.indexable());
            if (has) {
                wantFresh.add(key);
            }
        }
        Set<String> gotFresh = new TreeSet<>();
        int freshCount = 0;
        for (Map.Entry<String, Map<String, FileRecord>> e : fresh.entrySet()) {
            if (!e.getValue().isEmpty()) {
                gotFresh.add(e.getKey());
            }
            freshCount += e.getValue().size();
            for (String n : e.getValue().keySet()) {
                if (!n.equals(LATEST)) {
                    put("e4.freshNotLatest", e.getKey() + " " + n);
                }
            }
        }
        long latestEntries = sources.values().stream().filter(s -> s.files().containsKey(LATEST)).count();
        Path storeFile = data.resolve("scan").resolve(ID + ".json");
        String storeText = Files.exists(storeFile) ? Files.readString(storeFile) : "";
        int latestInFile = count(storeText, "\"" + LATEST + "\"");
        put("e4.storeFileBytes", storeText.length());
        Set<String> freshMissing = new TreeSet<>(wantFresh);
        freshMissing.removeAll(gotFresh);
        Set<String> freshExtra = new TreeSet<>(gotFresh);
        freshExtra.removeAll(wantFresh);
        freshMissing.forEach(k -> put("e4.missing", k));
        freshExtra.forEach(k -> put("e4.extra", k));
        verdict("E4", freshMissing.isEmpty() && freshExtra.isEmpty() && freshCount == wantFresh.size()
                && latestEntries == 0 && latestInFile == 0, "expectedSources=" + wantFresh.size() + " freshRecords="
                + freshCount + " storedLatestEntries=" + latestEntries + " latestInStoreFile=" + latestInFile);

        List<Op> ops;
        synchronized (trace) {
            ops = new ArrayList<>(trace);
        }
        Set<String> operations = new TreeSet<>();
        Map<String, Integer> opCounts = new TreeMap<>();
        Set<String> pointerTried = new TreeSet<>();
        Set<String> pointerOpened = new TreeSet<>();
        List<String> badRead = new ArrayList<>();
        List<String> badPointer = new ArrayList<>();
        List<String> forbidden = new ArrayList<>();
        List<String> underRoot = new ArrayList<>();
        Path rootNorm = root.toAbsolutePath().normalize();
        Path gameNorm = game.toAbsolutePath().normalize();
        Path realNorm = realData.toAbsolutePath().normalize();
        for (Op op : ops) {
            operations.add(op.operation());
            opCounts.merge(op.operation(), 1, Integer::sum);
            Path p = op.path().toAbsolutePath().normalize();
            Path fn = p.getFileName();
            String fname = fn == null ? "" : fn.toString();
            if (op.operation().equals("readLog") && !(fname.equals(LATEST) || ROTATED.matcher(fname).matches())) {
                badRead.add(p.toString());
            }
            if (op.operation().equals("pointer")) {
                if (!ScanFiles.POINTER_NAMES.contains(fname)) {
                    badPointer.add(p.toString());
                }
                pointerTried.add(p.toString());
                if (Files.isRegularFile(p)) {
                    pointerOpened.add(p.toString());
                }
            }
            String lower = fname.toLowerCase(java.util.Locale.ROOT);
            if (lower.endsWith(DB) || FORBIDDEN.stream().anyMatch(lower::contains)) {
                forbidden.add(op.operation() + " " + p);
            }
            if (p.startsWith(rootNorm) && !p.equals(rootNorm) && !p.startsWith(gameNorm)) {
                underRoot.add(op.operation() + " " + p);
            }
            if (p.startsWith(realNorm)) {
                underRoot.add(op.operation() + " " + p);
            }
        }
        opCounts.forEach((k, v) -> put("e5.opCount", k + "=" + v));
        pointerOpened.forEach(p -> put("e5.pointerOpened", p));
        put("e5.pointerTried", pointerTried.size());
        badRead.stream().distinct().limit(SHOW).forEach(p -> put("e5.badRead", p));
        badPointer.stream().distinct().limit(SHOW).forEach(p -> put("e5.badPointer", p));
        forbidden.stream().distinct().limit(50).forEach(p -> put("e5.forbidden", p));
        underRoot.stream().distinct().limit(SHOW).forEach(p -> put("e5.unexpectedPath", p));
        put("e5.discoveryTraceOps", discoveryTraceEnd);
        verdict("E5", badRead.isEmpty() && badPointer.isEmpty() && forbidden.isEmpty() && underRoot.isEmpty(),
                "ops=" + ops.size() + " operations=" + operations + " pointersOpened=" + pointerOpened.size()
                        + " badRead=" + badRead.size() + " badPointer=" + badPointer.size() + " forbiddenNames="
                        + forbidden.size() + " unexpectedPaths=" + underRoot.size());

        List<String> allowed = new ArrayList<>();
        List<String> bad = new ArrayList<>();
        Set<String> keys = new TreeSet<>(before.keySet());
        keys.addAll(after.keySet());
        for (String k : keys) {
            Stat b = before.get(k);
            Stat a = after.get(k);
            if (Objects.equals(a, b)) {
                continue;
            }
            String fname = Path.of(k.substring(k.indexOf(':') + 1)).getFileName().toString();
            String desc = k + " before=" + b + " after=" + a;
            if (fname.equals(LATEST) && a != null && b != null && a.size() >= b.size()) {
                allowed.add(desc);
            } else if (b == null && a != null && ROTATED.matcher(fname).matches()) {
                allowed.add(desc);
            } else {
                bad.add(desc);
            }
        }
        List<String> realDiff = new ArrayList<>();
        Set<String> realKeys = new TreeSet<>(realBefore.keySet());
        realKeys.addAll(realAfter.keySet());
        for (String k : realKeys) {
            if (!Objects.equals(realBefore.get(k), realAfter.get(k))) {
                realDiff.add(k + " before=" + realBefore.get(k) + " after=" + realAfter.get(k));
            }
        }
        allowed.forEach(x -> put("e6.allowed", x));
        bad.forEach(x -> put("e6.bad", x));
        realDiff.forEach(x -> put("e6.realDataChanged", x));
        verdict("E6", bad.isEmpty() && realDiff.isEmpty(), "entries=" + after.size() + " allowedChanges="
                + allowed.size() + " otherChanges=" + bad.size() + " realWrappedChanges=" + realDiff.size()
                + " realWrappedEntries=" + realAfter.size());

        ScanSnapshot snap = service.snapshot();
        boolean applied = model.applyScan(snap);
        put("e7.applied", applied);
        put("e7.snapshotRecords", snap.records().size());
        put("e7.snapshotNames", snap.names().size());
        put("e7.modelYears", model.years());
        Account account = Account.of(name);
        boolean boundsOk = true;
        for (int year : model.years()) {
            List<Card> deck = model.deck(year, true);
            Optional<Card.Summary> summary = deck.stream().filter(Card.Summary.class::isInstance)
                    .map(Card.Summary.class::cast).findFirst();
            Optional<Card.Title> title = deck.stream().filter(Card.Title.class::isInstance).map(Card.Title.class::cast)
                    .findFirst();
            long seconds = summary.map(s -> Arrays.stream(s.extras().secondsByHour()).sum()).orElse(0L);
            long hours = summary.map(Card.Summary::totalHours).orElse(-1L);
            int servers = summary.map(s -> s.extras().servers()).orElse(-1);
            int messages = summary.map(s -> s.extras().messagesSent()).orElse(-1);
            int coverage = title.flatMap(Card.Title::coverage).map(Coverage::files).orElse(0);
            List<Session> trimmed = trim(year, account, snap.records());
            Map<LocalDate, Long> perDay = new TreeMap<>();
            for (Session s : trimmed) {
                LocalDateTime cursor = s.start();
                while (cursor.isBefore(s.end())) {
                    LocalDateTime next = cursor.toLocalDate().plusDays(1).atStartOfDay();
                    if (next.isAfter(s.end())) {
                        next = s.end();
                    }
                    perDay.merge(cursor.toLocalDate(), Duration.between(cursor, next).getSeconds(), Long::sum);
                    cursor = next;
                }
            }
            Map.Entry<LocalDate, Long> busiest = perDay.entrySet().stream().max(Map.Entry.comparingByValue())
                    .orElse(Map.entry(LocalDate.of(year, 1, 1), 0L));
            int days = year < today.getYear() ? LocalDate.of(year, 1, 1).lengthOfYear()
                    : year == today.getYear() ? today.getDayOfYear() : 0;
            boolean ok = seconds <= 24L * 3600 * days && busiest.getValue() <= 24L * 3600;
            boundsOk &= ok;
            put("e7.year", year + " | deckHours=" + hours + " | secondsByHourSum=" + seconds + " (" + (seconds / 3600)
                    + " h) | sessions=" + trimmed.size() + " | servers=" + servers + " | chat=" + messages
                    + " | coverageFiles=" + coverage + " | busiestDay=" + busiest.getKey() + " "
                    + String.format(java.util.Locale.ROOT, "%.2f", busiest.getValue() / 3600.0) + " h | daysElapsed="
                    + days + " | bound=" + (ok ? "ok" : "EXCEEDED"));
        }
        verdict("E7", boundsOk && !model.years().isEmpty(), "years=" + model.years());

        put("e8", "declined and merged states not exercised: temp data dir has none");

        parsers(all);

        put("warnings.total", warnings.size());
        synchronized (warnings) {
            for (String w : warnings) {
                put("warning", w);
            }
        }
    }

    private void parsers(List<CFile> all) {
        long files = 0;
        long lines = 0;
        long oldEvents = 0;
        long newEvents = 0;
        long diffs = 0;
        long kindOne = 0;
        long kindTwo = 0;
        long timeDiffFiles = 0;
        long timeDiffUnexplained = 0;
        long unreadable = 0;
        Map<String, Long> kindOneFiles = new TreeMap<>();
        Map<String, Long> kindOneShapes = new TreeMap<>();
        List<String> shownOne = new ArrayList<>();
        List<String> shownTwo = new ArrayList<>();
        long[] oldNs = new long[3];
        long[] newNs = new long[3];
        long sink = 0;
        List<CFile> sorted = new ArrayList<>(all);
        sorted.sort(Comparator.comparing(c -> c.path().toString()));
        Sampler sampler = new Sampler();
        for (CFile c : sorted) {
            List<String> text = new ArrayList<>();
            if (LogReader.stream(c.path(), text::add).isEmpty()) {
                unreadable++;
                continue;
            }
            files++;
            lines += text.size();
            for (String line : text) {
                sampler.offer(line);
            }
            OldLogParser.Lines o = new OldLogParser.Lines();
            LogParser.Lines n = new LogParser.Lines();
            long fileKindOne = 0;
            long fileKindTwo = 0;
            for (int i = 0; i < text.size(); i++) {
                String line = text.get(i);
                LogEvent a = o.accept(line);
                LogEvent b = n.accept(line);
                if (a != null) {
                    oldEvents++;
                }
                if (b != null) {
                    newEvents++;
                }
                if (Objects.equals(a, b)) {
                    continue;
                }
                diffs++;
                String shape = shape(line);
                String desc = c.path() + ":" + (i + 1) + " | " + masked(line) + " | old="
                        + (a == null ? "null" : a.getClass().getSimpleName()) + " new="
                        + (b == null ? "null" : b.getClass().getSimpleName()) + " | shape=" + shape;
                if (a == null && b != null && !shape.equals("plain")) {
                    kindOne++;
                    fileKindOne++;
                    kindOneShapes.merge(shape, 1L, Long::sum);
                    if (shownOne.size() < 50) {
                        shownOne.add(desc);
                    }
                } else {
                    kindTwo++;
                    fileKindTwo++;
                    if (shownTwo.size() < 50) {
                        shownTwo.add(desc);
                    }
                }
            }
            if (fileKindOne > 0) {
                kindOneFiles.put(c.path().toString(), fileKindOne);
            }
            if (!o.firstTime().equals(n.firstTime()) || !o.lastTime().equals(n.lastTime())) {
                timeDiffFiles++;
                boolean explained = prefixOnlyDiffersOnNewShapes(text);
                if (!explained) {
                    timeDiffUnexplained++;
                }
                put("f.timeDiff", c.path() + " old=" + o.firstTime() + ".." + o.lastTime() + " new=" + n.firstTime()
                        + ".." + n.lastTime() + " explainedByNewShapes=" + explained);
            }
            for (int pass = 0; pass < 3; pass++) {
                boolean oldFirst = pass % 2 == 0;
                for (int side = 0; side < 2; side++) {
                    boolean useOld = (side == 0) == oldFirst;
                    long t = System.nanoTime();
                    if (useOld) {
                        OldLogParser.Lines p = new OldLogParser.Lines();
                        for (String line : text) {
                            if (p.accept(line) != null) {
                                sink++;
                            }
                        }
                        oldNs[pass] += System.nanoTime() - t;
                    } else {
                        LogParser.Lines p = new LogParser.Lines();
                        for (String line : text) {
                            if (p.accept(line) != null) {
                                sink++;
                            }
                        }
                        newNs[pass] += System.nanoTime() - t;
                    }
                }
            }
        }
        put("f.files", files);
        put("f.unreadable", unreadable);
        put("f.lines", lines);
        put("f.oldEvents", oldEvents);
        put("f.newEvents", newEvents);
        put("f.diffLines", diffs);
        put("f.kindOne", kindOne);
        put("f.kindTwo", kindTwo);
        put("f.timeDiffFiles", timeDiffFiles);
        put("f.timeDiffUnexplained", timeDiffUnexplained);
        kindOneShapes.forEach((k, v) -> put("f.kindOneShape", k + "=" + v));
        kindOneFiles.forEach((k, v) -> put("f.kindOneFile", k + " lines=" + v));
        shownOne.forEach(s -> put("f.kindOneExample", s));
        shownTwo.forEach(s -> put("f.kindTwoExample", s));
        verdict("F", kindTwo == 0 && timeDiffUnexplained == 0, "files=" + files + " lines=" + lines + " oldEvents="
                + oldEvents + " newEvents=" + newEvents + " diffLines=" + diffs + " kindOne=" + kindOne + " kindTwo="
                + kindTwo + " timeDiffFiles=" + timeDiffFiles + " unexplainedTimeDiff=" + timeDiffUnexplained);
        long oldMed = median(oldNs);
        long newMed = median(newNs);
        put("g.oldPassNs", Arrays.toString(oldNs));
        put("g.newPassNs", Arrays.toString(newNs));
        put("g.sink", sink);
        double oldS = oldMed / 1e9;
        double newS = newMed / 1e9;
        put("g.oldMedianSeconds", String.format(java.util.Locale.ROOT, "%.3f", oldS));
        put("g.newMedianSeconds", String.format(java.util.Locale.ROOT, "%.3f", newS));
        put("g.oldLinesPerSecond", (long) (lines / oldS));
        put("g.newLinesPerSecond", (long) (lines / newS));
        verdict("G", true, "lines=" + lines + " oldMedian=" + String.format(java.util.Locale.ROOT, "%.3f", oldS)
                + "s newMedian=" + String.format(java.util.Locale.ROOT, "%.3f", newS) + "s oldLps=" + (long) (lines / oldS)
                + " newLps=" + (long) (lines / newS));
        fuzz(sampler);
    }

    private static final int SAMPLE_EVENT = 200_000;
    private static final int SAMPLE_QUIET = 200_000;
    private static final int SAMPLE_REJECTED = 50_000;
    private static final int DAMAGED = 5_250_000;
    private static final int MAX_SAMPLE_LENGTH = 1_000;
    private static final String TIME = "\\d{2}:\\d{2}:\\d{2}(?:\\.\\d{3})?";
    private static final String LEVEL = "/(?:INFO|WARN|ERROR|DEBUG|FATAL|TRACE)";
    private static final Pattern L12 = Pattern.compile("^\\[" + TIME + "\\] \\[[^\\[\\]]*" + LEVEL
            + "\\] \\[[^\\[\\]]*\\]: ");
    private static final Pattern DATED = Pattern.compile("^\\[[^\\[\\] ]{1,16} " + TIME + "\\] \\[[^\\[\\]]*(?:"
            + LEVEL + "\\] \\[[^\\[\\]]*)?\\]: ");

    private static final class Sampler {
        private final java.util.SplittableRandom random = new java.util.SplittableRandom(20261215L);
        final List<String> event = new ArrayList<>();
        final List<String> quiet = new ArrayList<>();
        final List<String> rejected = new ArrayList<>();
        long seenEvent;
        long seenQuiet;
        long seenRejected;

        void offer(String line) {
            if (random.nextInt(16) != 0 || line.length() > MAX_SAMPLE_LENGTH) {
                return;
            }
            OldLogParser.Lines o = new OldLogParser.Lines();
            LogEvent e = o.accept(line);
            if (e != null) {
                seenEvent++;
                keep(event, SAMPLE_EVENT, seenEvent, line);
            } else if (o.lastTime().isPresent()) {
                seenQuiet++;
                keep(quiet, SAMPLE_QUIET, seenQuiet, line);
            } else {
                seenRejected++;
                keep(rejected, SAMPLE_REJECTED, seenRejected, line);
            }
        }

        private void keep(List<String> bucket, int size, long seen, String line) {
            if (bucket.size() < size) {
                bucket.add(line);
                return;
            }
            long slot = random.nextLong(seen);
            if (slot < size) {
                bucket.set((int) slot, line);
            }
        }
    }

    private void fuzz(Sampler sampler) {
        long t0 = System.nanoTime();
        List<String> pool = new ArrayList<>();
        pool.addAll(sampler.event);
        pool.addAll(sampler.quiet);
        pool.addAll(sampler.rejected);
        put("h.sampleEvent", sampler.event.size());
        put("h.sampleQuiet", sampler.quiet.size());
        put("h.sampleRejected", sampler.rejected.size());
        put("h.candidatesSeen", "event=" + sampler.seenEvent + " quiet=" + sampler.seenQuiet + " rejected="
                + sampler.seenRejected);
        java.util.SplittableRandom random = new java.util.SplittableRandom(4242L);
        long[] perOperator = new long[7];
        long generated = 0;
        long same = 0;
        long gained = 0;
        long lost = 0;
        Map<String, Long> gainedShapes = new TreeMap<>();
        Map<String, Long> lostShapes = new TreeMap<>();
        Map<String, String> shapeKinds = new HashMap<>();
        Map<String, Boolean> shapeWellFormed = new HashMap<>();
        while (generated < DAMAGED) {
            int op = random.nextInt(7);
            String a = pool.get(random.nextInt(pool.size()));
            String b = pool.get(random.nextInt(pool.size()));
            List<String> made = damage(op, a, b, random);
            for (String line : made) {
                generated++;
                perOperator[op]++;
                OldLogParser.Lines o = new OldLogParser.Lines();
                LogParser.Lines n = new LogParser.Lines();
                LogEvent x = o.accept(line);
                LogEvent y = n.accept(line);
                if (Objects.equals(x, y) && o.firstTime().equals(n.firstTime()) && o.lastTime().equals(n.lastTime())) {
                    same++;
                    continue;
                }
                String shape = structure(line);
                String kinds = "old=" + (x == null ? (o.lastTime().isPresent() ? "noEvent" : "rejected")
                        : x.getClass().getSimpleName()) + " new=" + (y == null ? (n.lastTime().isPresent() ? "noEvent"
                        : "rejected") : y.getClass().getSimpleName());
                if (o.lastTime().isEmpty() && n.lastTime().isPresent()) {
                    gained++;
                    gainedShapes.merge(shape, 1L, Long::sum);
                    boolean wellFormed = L12.matcher(line).find() || DATED.matcher(line).find();
                    shapeWellFormed.merge(shape, wellFormed, Boolean::logicalAnd);
                } else {
                    lost++;
                    lostShapes.merge(shape, 1L, Long::sum);
                }
                shapeKinds.merge(shape, kinds, (p, q) -> p.contains(q) ? p : p + "; " + q);
            }
        }
        long ms = (System.nanoTime() - t0) / 1_000_000;
        put("h.ms", ms);
        put("h.generated", generated);
        put("h.perOperator", Arrays.toString(perOperator));
        put("h.same", same);
        put("h.oldRejectedNewAccepted", gained);
        put("h.oldAcceptedNewRejectedOrDifferent", lost);
        long notWellFormed = 0;
        int shown = 0;
        List<Map.Entry<String, Long>> gainedSorted = new ArrayList<>(gainedShapes.entrySet());
        gainedSorted.sort(Map.Entry.<String, Long>comparingByValue().reversed());
        for (Map.Entry<String, Long> e : gainedSorted) {
            boolean wf = shapeWellFormed.getOrDefault(e.getKey(), false);
            if (!wf) {
                notWellFormed += e.getValue();
                put("h.gainedNotWellFormed", e.getKey() + " count=" + e.getValue() + " " + shapeKinds.get(e.getKey()));
            }
            if (shown++ < 20) {
                put("h.gainedShape", e.getKey() + " count=" + e.getValue() + " wellFormed=" + wf + " "
                        + shapeKinds.get(e.getKey()));
            }
        }
        put("h.gainedDistinctShapes", gainedShapes.size());
        put("h.gainedNotWellFormedLines", notWellFormed);
        List<Map.Entry<String, Long>> lostSorted = new ArrayList<>(lostShapes.entrySet());
        lostSorted.sort(Map.Entry.<String, Long>comparingByValue().reversed());
        lostSorted.stream().limit(20).forEach(e -> put("h.lostShape", e.getKey() + " count=" + e.getValue() + " "
                + shapeKinds.get(e.getKey())));
        verdict("H", lost == 0 && notWellFormed == 0, "generated=" + generated + " differ=" + (gained + lost)
                + " oldRejectedNewAccepted=" + gained + " oldAcceptedNewRejectedOrDifferent=" + lost
                + " gainedShapes=" + gainedShapes.size() + " gainedNotWellFormed=" + notWellFormed + " ms=" + ms);
    }

    private static List<String> damage(int op, String a, String b, java.util.SplittableRandom random) {
        int head = Math.min(40, a.length());
        switch (op) {
            case 0:
                return List.of(a.substring(0, random.nextInt(a.length() + 1)) + b);
            case 1:
                return List.of(a.substring(0, random.nextInt(head + 1)) + b);
            case 2:
                if (head == 0) {
                    return List.of(a);
                }
                int del = random.nextInt(head);
                return List.of(a.substring(0, del) + a.substring(del + 1));
            case 3:
                if (head == 0) {
                    return List.of(a);
                }
                int dup = random.nextInt(head);
                return List.of(a.substring(0, dup + 1) + a.substring(dup));
            case 4:
                return List.of(a.substring(0, random.nextInt(a.length() + 1)));
            case 5:
                int first = a.indexOf(']');
                if (!a.startsWith("[") || first < 0) {
                    return List.of(a);
                }
                if (random.nextBoolean()) {
                    return List.of(a.substring(0, first + 1) + " " + a);
                }
                int open = a.indexOf('[', first + 1);
                int close = open < 0 ? -1 : a.indexOf(']', open);
                if (close < 0) {
                    return List.of(a.substring(0, first + 1) + " " + a);
                }
                return List.of(a.substring(0, close + 1) + " " + a.substring(open, close + 1) + a.substring(close + 1));
            default:
                return List.of(a + b, a + " " + b, a + ": " + b);
        }
    }

    private static String structure(String line) {
        int cut = line.indexOf("]: ");
        String head = cut < 0 ? line : line.substring(0, cut + 3);
        StringBuilder sb = new StringBuilder();
        char last = 0;
        for (int i = 0; i < head.length() && sb.length() < 120; i++) {
            char c = head.charAt(i);
            char mapped;
            if (Character.isDigit(c)) {
                mapped = '9';
            } else if (Character.isLetter(c)) {
                mapped = 'a';
            } else if (c == '[' || c == ']' || c == ':' || c == '/' || c == '.' || c == ' ') {
                mapped = c;
            } else {
                mapped = '*';
            }
            if ((mapped == '9' || mapped == 'a' || mapped == '*') && mapped == last) {
                continue;
            }
            sb.append(mapped);
            last = mapped;
        }
        return sb.toString();
    }

    private boolean prefixOnlyDiffersOnNewShapes(List<String> text) {
        OldLogParser.Lines o = new OldLogParser.Lines();
        LogParser.Lines n = new LogParser.Lines();
        for (String line : text) {
            Optional<LocalTime> ob = o.lastTime();
            Optional<LocalTime> nb = n.lastTime();
            o.accept(line);
            n.accept(line);
            boolean oldTook = !o.lastTime().equals(ob) || (ob.isEmpty() && o.lastTime().isPresent());
            boolean newTook = !n.lastTime().equals(nb) || (nb.isEmpty() && n.lastTime().isPresent());
            if (oldTook != newTook && (oldTook || shape(line).equals("plain"))) {
                return false;
            }
        }
        return true;
    }

    private static String shape(String line) {
        if (line.length() < 10 || line.charAt(0) != '[') {
            return "plain";
        }
        if (line.charAt(3) != ':' || line.charAt(6) != ':') {
            return "datedFirstBracket";
        }
        if (line.charAt(9) == '.') {
            return "milliseconds";
        }
        int first = line.indexOf(']');
        int second = first < 0 ? -1 : line.indexOf(']', first + 1);
        if (second > 0 && line.startsWith(" [", second + 1)) {
            return "thirdBracket";
        }
        return "plain";
    }

    private static String masked(String line) {
        int first = line.indexOf(']');
        int second = first < 0 ? -1 : line.indexOf(']', first + 1);
        String kept = second < 0 ? line : line.substring(0, second + 1) + "...";
        return kept.length() > 40 ? kept.substring(0, 40) : kept;
    }

    private static long median(long[] values) {
        long[] copy = values.clone();
        Arrays.sort(copy);
        return copy[copy.length / 2];
    }

    private static int count(String text, String needle) {
        int n = 0;
        int at = text.indexOf(needle);
        while (at >= 0) {
            n++;
            at = text.indexOf(needle, at + needle.length());
        }
        return n;
    }

    private static List<Session> trim(int year, Account account, List<FileRecord> records) {
        List<Session> all = new ArrayList<>();
        for (FileRecord r : records) {
            for (Session s : r.sessions()) {
                if (account.matches(s.account()) && s.start().getYear() == year) {
                    all.add(s);
                }
            }
        }
        all.sort(Comparator.comparing(Session::start).thenComparing(Session::end, Comparator.reverseOrder()));
        List<Session> out = new ArrayList<>();
        LocalDateTime covered = null;
        for (Session s : all) {
            if (covered != null && !s.end().isAfter(covered)) {
                continue;
            }
            if (covered != null && s.start().isBefore(covered)) {
                s = s.withStart(covered);
            }
            out.add(s);
            covered = s.end();
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Map<String, FileRecord>> fresh(ScanService service) throws ReflectiveOperationException {
        Field field = ScanService.class.getDeclaredField("last");
        field.setAccessible(true);
        Object last = field.get(service);
        Method method = last.getClass().getDeclaredMethod("fresh");
        method.setAccessible(true);
        return (Map<String, Map<String, FileRecord>>) method.invoke(last);
    }

    private static Set<String> storedFingerprints(ScanStore store) {
        Set<String> out = new TreeSet<>();
        for (ScanStore.SourceEntry s : store.sources().values()) {
            for (ScanStore.FileEntry f : s.files().values()) {
                if (store.record(f.fingerprint()).isPresent()) {
                    out.add(f.fingerprint());
                }
            }
        }
        return out;
    }

    private static Map<String, String> storePaths(Map<String, ScanStore.SourceEntry> sources) {
        Map<String, String> out = new HashMap<>();
        sources.values().forEach(s -> s.files().forEach((n, f) -> out.putIfAbsent(f.fingerprint(),
                Path.of(s.logDir()).resolve(n).toString())));
        return out;
    }

    private List<Op> slice(int from) {
        synchronized (trace) {
            return new ArrayList<>(trace.subList(from, trace.size()));
        }
    }

    private static void addFixed(Map<String, Path> fixed, Path dir) {
        if (Files.isDirectory(dir)) {
            fixed.putIfAbsent(TotalStore.key(dir), dir);
        }
    }

    private static List<Path> children(Path dir) {
        List<Path> out = new ArrayList<>();
        if (!Files.isDirectory(dir)) {
            return out;
        }
        try (DirectoryStream<Path> s = Files.newDirectoryStream(dir)) {
            for (Path p : s) {
                if (Files.isDirectory(p)) {
                    out.add(p);
                }
            }
        } catch (IOException e) {
            return out;
        }
        out.sort(Comparator.naturalOrder());
        return out;
    }

    private static Map<String, Stat> snapshot(Set<Path> logDirs, Set<Path> gameDirs) {
        Map<String, Stat> out = new TreeMap<>();
        for (Path d : logDirs) {
            direct("log:", d, out);
        }
        for (Path d : gameDirs) {
            direct("game:", d, out);
            out.put("wrapped-folder:" + d, new Stat(Files.isDirectory(d.resolve("wrapped")) ? 1 : 0, 0));
        }
        return out;
    }

    private static void direct(String tag, Path dir, Map<String, Stat> out) {
        if (!Files.isDirectory(dir)) {
            return;
        }
        try (DirectoryStream<Path> s = Files.newDirectoryStream(dir)) {
            for (Path p : s) {
                try {
                    BasicFileAttributes a = Files.readAttributes(p, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                    if (a.isRegularFile()) {
                        out.put(tag + p, new Stat(a.size(), a.lastModifiedTime().toMillis()));
                    }
                } catch (IOException e) {
                    out.put(tag + p, new Stat(-1, -1));
                }
            }
        } catch (IOException e) {
            out.put(tag + dir, new Stat(-2, -2));
        }
    }

    private static Map<String, Stat> walk(Path dir) throws IOException {
        Map<String, Stat> out = new TreeMap<>();
        if (!Files.isDirectory(dir)) {
            return out;
        }
        try (Stream<Path> s = Files.walk(dir)) {
            for (Path p : s.toList()) {
                try {
                    BasicFileAttributes a = Files.readAttributes(p, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                    out.put(p.toString(), new Stat(a.isDirectory() ? -1 : a.size(), a.lastModifiedTime().toMillis()));
                } catch (IOException e) {
                    out.put(p.toString(), new Stat(-2, -2));
                }
            }
        }
        return out;
    }

    private List<CFile> censusFolder(String key, Path dir) {
        List<CFile> out = new ArrayList<>();
        List<Path> logs = new ArrayList<>();
        try (DirectoryStream<Path> s = Files.newDirectoryStream(dir)) {
            for (Path p : s) {
                String n = p.getFileName().toString();
                if ((n.equals(LATEST) || ROTATED.matcher(n).matches()) && Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)) {
                    logs.add(p);
                }
            }
        } catch (IOException e) {
            put("census.listFailed", dir + " " + e);
            return out;
        }
        logs.sort(Comparator.naturalOrder());
        for (Path p : logs) {
            out.add(censusFile(key, p));
        }
        return out;
    }

    private CFile censusFile(String key, Path file) {
        String n = file.getFileName().toString();
        boolean gz = n.endsWith(".gz");
        long size;
        long modified;
        boolean offline = false;
        try {
            BasicFileAttributes a = Files.readAttributes(file, BasicFileAttributes.class);
            size = a.size();
            modified = a.lastModifiedTime().toMillis();
        } catch (IOException e) {
            return new CFile(file, key, n, !n.equals(LATEST), -1, -1, false, false, false, false, true, "");
        }
        try {
            Object bits = Files.readAttributes(file, "dos:*").get("attributes");
            offline = bits instanceof Number num && (num.longValue() & OFFLINE_BITS) != 0;
        } catch (IOException | RuntimeException e) {
            offline = false;
        }
        boolean overCap = size > (gz ? CAP_GZ : CAP_LOG);
        MessageDigest md;
        try {
            md = MessageDigest.getInstance("SHA-256");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        boolean cut = false;
        boolean unreadable = false;
        long bytes = 0;
        LineScan scan = new LineScan();
        try (InputStream raw = Files.newInputStream(file)) {
            InputStream in = null;
            try {
                in = gz ? new GZIPInputStream(raw, 1 << 16) : raw;
            } catch (IOException e) {
                unreadable = true;
            }
            if (in != null) {
                byte[] buf = new byte[1 << 16];
                try {
                    int r;
                    while ((r = in.read(buf)) > 0) {
                        md.update(buf, 0, r);
                        bytes += r;
                        scan.feed(buf, r);
                    }
                } catch (EOFException | ZipException e) {
                    cut = true;
                }
                scan.end();
            }
        } catch (IOException e) {
            unreadable = true;
        }
        if (cut && bytes == 0) {
            unreadable = true;
        }
        String fp = unreadable ? "" : HexFormat.of().formatHex(md.digest());
        return new CFile(file, key, n, !n.equals(LATEST), size, modified, offline, overCap, size == 0, cut, unreadable, fp);
    }

    private static final byte[] NEEDLE = USER.getBytes(StandardCharsets.UTF_8);

    private static boolean has(byte[] hay, int limit, byte[] needle) {
        outer:
        for (int i = 0; i + needle.length <= limit; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (hay[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return true;
        }
        return false;
    }

    private final class LineScan {
        private byte[] line = new byte[4096];
        private int length;

        void feed(byte[] buf, int n) {
            for (int i = 0; i < n; i++) {
                byte b = buf[i];
                if (b == '\n') {
                    done();
                } else {
                    if (length == line.length) {
                        line = Arrays.copyOf(line, line.length * 2);
                    }
                    line[length++] = b;
                }
            }
        }

        void end() {
            done();
        }

        private void done() {
            if (length > 16 && line[0] == '[' && has(line, Math.min(length, 80), NEEDLE)) {
                String s = new String(line, 0, Math.min(length, 512), StandardCharsets.UTF_8);
                int at = s.indexOf(USER);
                if (at > 0 && at < 60) {
                    String who = s.substring(at + USER.length()).trim();
                    if (!who.isEmpty() && who.length() <= 16 && who.chars().allMatch(ch -> ch == '_'
                            || Character.isLetterOrDigit(ch))) {
                        userCounts.merge(who, 1, Integer::sum);
                    }
                }
            }
            length = 0;
        }
    }
}
