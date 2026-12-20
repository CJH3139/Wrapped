package com.wrapped;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wrapped.gui.ScanUi;
import com.wrapped.gui.WrappedData;
import com.wrapped.scan.Env;
import com.wrapped.scan.Locator;
import com.wrapped.scan.ScanFiles;
import com.wrapped.scan.ScanService;
import com.wrapped.scan.Source;
import com.wrapped.scan.Tree;
import com.wrapped.store.ScanStore;
import com.wrapped.store.TotalStore;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ScanFlowTest {
    private static final String NAME = "iCJH";
    private static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final LocalDate TODAY = LocalDate.of(2026, 10, 27);
    private static final int SCANNED_YEAR = 2019;
    private static final long PATIENT_MS = 120_000;

    private enum Before { UNDECIDED, MERGED, DECLINED }

    @TempDir
    Path dir;

    private final class Game {
        final Path home;
        final Path game;
        final Path data;
        final Source source;
        final WrappedModel model;
        final ScanStore store;
        final ScanFlow flow;
        final List<Boolean> started = new ArrayList<>();
        final AtomicInteger published = new AtomicInteger();
        final AtomicReference<WrappedData> shown = new AtomicReference<>();
        final AtomicInteger lookups = new AtomicInteger();
        final AtomicBoolean mergeAnswered = new AtomicBoolean();

        Game(Path home) {
            this.home = home;
            this.game = home.resolve("a/b/c/d/game");
            Tree.at(game).log("logs", TODAY.getYear() + "-03-01-1.log.gz", play("here.net"));
            this.data = home.resolve("data");
            Path other = home.resolve("insts").resolve("A");
            this.source = new Source("Test Launcher", false, other.resolve("logs"), Optional.of(other), "A");
            if (!Files.isDirectory(source.logDir())) {
                Tree.at(other).log("logs", SCANNED_YEAR + "-06-01-1.log.gz", play("there.net"));
            }
            Tree.at(home).dir("launcher");
            this.model = TestModels.load(game, data, NAME, ID, TODAY);
            this.store = ScanStore.load(data, ID);
            Env env = new Env(Env.Os.LINUX, home, Map.of(), game, game, Optional.empty());
            ScanService service = ScanService.withListTimeout(env, new ScanFiles(env), store,
                    List.of(locator(home, source)), model, NAME, ID, id -> false, PATIENT_MS);
            this.flow = new ScanFlow(model, service, env, Runnable::run, started::add, next -> {
                published.incrementAndGet();
                shown.set(next);
            }, lookups::incrementAndGet, () -> mergeAnswered.set(true));
        }

        boolean showsScan() {
            return model.years().contains(SCANNED_YEAR);
        }

        void scan() {
            flow.scan(true, progress -> {
            });
        }

        Path scanFile() {
            return data.resolve("scan").resolve(ID + ".json");
        }

        Path totalFile() {
            return data.resolve("total").resolve(ID + ".json");
        }

        TotalStore total() {
            return TotalStore.load(data, ID);
        }
    }

    private static String[] play(String host) {
        return new String[] {
                "[10:00:00] [main/INFO]: Setting user: " + NAME,
                "[10:00:05] [Render thread/INFO]: Connecting to " + host + ", 25565",
                "[11:00:00] [Render thread/INFO]: [CHAT] <" + NAME + "> hello " + host,
                "[11:30:00] [Render thread/INFO]: Stopping!"};
    }

    private static Locator locator(Path home, Source source) {
        return new Locator() {
            @Override
            public String name() {
                return "Test Launcher";
            }

            @Override
            public List<Path> defaultRoots(Env env) {
                return List.of(home.resolve("launcher"));
            }

            @Override
            public List<Source> find(Env env, ScanFiles files) {
                return List.of(source);
            }
        };
    }

    private Game game() {
        return new Game(dir);
    }

    private Game onAndScanned() {
        Game g = game();
        g.store.choose(ScanStore.Choice.ON);
        assertTrue(g.store.save());
        assertTrue(g.flow.setUp());
        g.scan();
        assertTrue(g.showsScan());
        return g;
    }

    private static byte[] bytes(Path file) throws IOException {
        return Files.exists(file) ? Files.readAllBytes(file) : new byte[0];
    }

    @Test
    void firstSetUpOffersThePromptAndWritesNothing() {
        Game g = game();
        assertTrue(g.flow.setUp());
        assertTrue(g.flow.available());
        assertEquals(Optional.of(new ScanUi.Prompt(List.of("Test Launcher"), true, false)), g.flow.prompt());
        assertTrue(g.flow.coversMerge());
        assertFalse(g.flow.on());
        assertFalse(Files.exists(g.scanFile()));
        assertFalse(Files.exists(g.totalFile()));
        assertEquals(List.of(), g.started);
    }

    @Test
    void nineAnswerCases() throws IOException {
        int n = 0;
        for (ScanUi.Answer answer : ScanUi.Answer.values()) {
            for (Before before : Before.values()) {
                Game g = new Game(dir.resolve("case" + n++));
                if (before != Before.UNDECIDED) {
                    TestModels.load(g.game, g.data, NAME, ID, TODAY).answerMerge(before == Before.MERGED);
                }
                Game fresh = new Game(g.home);
                assertTrue(fresh.flow.setUp());
                String label = answer + " " + before;
                assertEquals(before == Before.UNDECIDED,
                        fresh.flow.prompt().orElseThrow().offerOnlyThis(), label);
                byte[] totalBefore = bytes(fresh.totalFile());
                fresh.flow.answer(answer);
                fresh.flow.answer(ScanUi.Answer.YES);
                assertTrue(fresh.mergeAnswered.get(), label);
                assertEquals(Optional.empty(), fresh.flow.prompt(), label);
                ScanStore.Choice expected = answer == ScanUi.Answer.YES ? ScanStore.Choice.ON : ScanStore.Choice.OFF;
                assertEquals(expected, ScanStore.load(fresh.data, ID).choice(), label);
                assertEquals(expected == ScanStore.Choice.ON, fresh.flow.on(), label);
                assertEquals(expected == ScanStore.Choice.ON ? List.of(true) : List.of(), fresh.started, label);
                TotalStore total = fresh.total();
                boolean merged = before == Before.MERGED
                        || (before == Before.UNDECIDED && answer != ScanUi.Answer.NOT_NOW);
                boolean declined = before == Before.DECLINED
                        || (before == Before.UNDECIDED && answer == ScanUi.Answer.NOT_NOW);
                assertEquals(merged, total.isMerged(fresh.game), label);
                assertEquals(declined, total.isDeclined(fresh.game), label);
                if (before != Before.UNDECIDED) {
                    assertArrayEquals(totalBefore, bytes(fresh.totalFile()), label);
                }
                assertTrue(fresh.published.get() > 0, label);
            }
        }
        assertEquals(9, n);
    }

    @Test
    void escapeStoresNothingAndKeepsTheOldPromptAway() throws IOException {
        Game g = game();
        assertTrue(g.flow.setUp());
        g.flow.dismiss();
        assertEquals(Optional.empty(), g.flow.prompt());
        assertTrue(g.flow.coversMerge());
        g.flow.refresh();
        assertEquals(Optional.empty(), g.flow.prompt());
        assertFalse(Files.exists(g.scanFile()));
        assertFalse(Files.exists(g.totalFile()));
        assertFalse(g.mergeAnswered.get());
        Game next = new Game(g.home);
        assertTrue(next.flow.setUp());
        assertTrue(next.flow.prompt().isPresent());
    }

    @Test
    void offThenOnNeverWritesTotal() throws IOException {
        Game g = game();
        assertTrue(g.flow.setUp());
        g.flow.setOn(false);
        assertEquals(ScanStore.Choice.OFF, ScanStore.load(g.data, ID).choice());
        assertFalse(g.mergeAnswered.get());
        g.flow.setOn(true);
        assertEquals(ScanStore.Choice.ON, ScanStore.load(g.data, ID).choice());
        assertFalse(Files.exists(g.totalFile()));
        assertTrue(g.model.shouldAskMerge());
        assertEquals(List.of(true), g.started);
        g.flow.setOn(false);
        g.flow.setOn(true);
        assertFalse(Files.exists(g.totalFile()));
    }

    @Test
    void firstTurnOnMergesTheUndecidedInstance() {
        Game g = game();
        assertTrue(g.flow.setUp());
        g.flow.setOn(true);
        assertTrue(g.mergeAnswered.get());
        assertTrue(g.total().isMerged(g.game));
        assertEquals(ScanStore.Choice.ON, ScanStore.load(g.data, ID).choice());
    }

    @Test
    void runResultIsShownAfterTheRun() {
        Game g = onAndScanned();
        assertTrue(g.published.get() > 0);
        assertTrue(g.shown.get().years().contains(SCANNED_YEAR));
        assertEquals(1, g.flow.rows().size());
        assertTrue(g.flow.rows().get(0).on());
    }

    @Test
    void offInAnotherGameRemovesTheScanOnRefresh() {
        Game g = onAndScanned();
        ScanStore other = ScanStore.load(g.data, ID);
        other.choose(ScanStore.Choice.OFF);
        assertTrue(other.save());
        bumpScanFile(g);
        int before = g.published.get();
        g.flow.refresh();
        assertFalse(g.flow.on());
        assertFalse(g.showsScan());
        assertFalse(g.shown.get().years().contains(SCANNED_YEAR));
        assertTrue(g.published.get() > before);
    }

    @Test
    void offInAnotherGameRemovesTheScanAfterARunAttempt() {
        Game g = onAndScanned();
        ScanStore other = ScanStore.load(g.data, ID);
        other.choose(ScanStore.Choice.OFF);
        assertTrue(other.save());
        bumpScanFile(g);
        g.scan();
        assertFalse(g.showsScan());
    }

    @Test
    void forgetInAnotherGameRemovesTheScanOnRefresh() {
        Game g = onAndScanned();
        ScanStore other = ScanStore.load(g.data, ID);
        other.forget();
        assertTrue(other.save());
        bumpScanFile(g);
        g.flow.refresh();
        assertTrue(g.flow.on());
        assertFalse(g.showsScan());
    }

    private static void bumpScanFile(Game g) {
        try {
            Files.setLastModifiedTime(g.scanFile(), FileTime.fromMillis(System.currentTimeMillis() + 5_000));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void shownScanTriggersTheNameCheck() {
        Game g = onAndScanned();
        assertEquals(1, g.lookups.get());
        g.scan();
        assertEquals(1, g.lookups.get());
    }

    @Test
    void storedHistoryIsShownAtSetUpBeforeAnyRun() {
        onAndScanned();
        Game next = new Game(dir);
        assertFalse(next.showsScan());
        assertTrue(next.flow.setUp());
        assertTrue(next.showsScan());
        assertTrue(next.shown.get().years().contains(SCANNED_YEAR));
        assertEquals(List.of(), next.started);
    }

    @Test
    void failureShowingStoredHistoryKeepsTheScanAvailable() {
        onAndScanned();
        Game next = new Game(dir);
        ScanFlow flow = new ScanFlow(next.model, serviceOf(next), new Env(Env.Os.LINUX, dir, Map.of(), next.game,
                next.game, Optional.empty()), Runnable::run, next.started::add, shown -> {
                    throw new IllegalStateException("publish failed");
                }, next.lookups::incrementAndGet, () -> next.mergeAnswered.set(true));
        assertTrue(flow.setUp());
        assertTrue(flow.available());
        assertTrue(flow.on());
        assertEquals(1, flow.failures());
    }

    private static ScanService serviceOf(Game g) {
        Env env = new Env(Env.Os.LINUX, g.home, Map.of(), g.game, g.game, Optional.empty());
        return ScanService.withListTimeout(env, new ScanFiles(env), g.store, List.of(locator(g.home, g.source)),
                g.model, NAME, ID, id -> false, PATIENT_MS);
    }

    @Test
    void storedHistoryIsNotShownWhenTheScanIsOff() {
        Game first = onAndScanned();
        first.flow.setOn(false);
        Game next = new Game(dir);
        assertTrue(next.flow.setUp());
        assertFalse(next.showsScan());
        assertEquals(0, next.published.get());
    }

    @Test
    void newerScanStoreMakesTheScanUnavailable() throws IOException {
        Game g = game();
        Files.createDirectories(g.scanFile().getParent());
        String newer = "{\"version\": 99, \"choice\": \"ON\"}";
        Files.writeString(g.scanFile(), newer);
        Game fresh = new Game(dir);
        assertFalse(fresh.flow.setUp());
        assertFalse(fresh.flow.available());
        assertEquals(Optional.empty(), fresh.flow.prompt());
        assertFalse(fresh.flow.coversMerge());
        fresh.flow.answer(ScanUi.Answer.YES);
        fresh.flow.setOn(true);
        fresh.flow.forget();
        fresh.scan();
        assertFalse(fresh.mergeAnswered.get());
        assertEquals(List.of(), fresh.started);
        assertEquals(newer, Files.readString(fresh.scanFile()));
        assertFalse(Files.exists(fresh.totalFile()));
        assertFalse(fresh.showsScan());
    }

    @Test
    void scanStoreTurningNewerMidSessionRemovesTheScan() throws IOException {
        Game g = onAndScanned();
        Files.writeString(g.scanFile(), "{\"version\": 99, \"choice\": \"ON\"}");
        bumpScanFile(g);
        g.flow.refresh();
        assertFalse(g.flow.available());
        assertFalse(g.flow.coversMerge());
        assertFalse(g.showsScan());
        assertFalse(g.shown.get().years().contains(SCANNED_YEAR));
        g.started.clear();
        g.flow.refresh();
        g.scan();
        assertEquals(List.of(), g.started);
        assertFalse(g.showsScan());
    }

    @Test
    void forgetWhileOnStartsARunToRefill() {
        Game g = onAndScanned();
        g.started.clear();
        g.flow.forget();
        assertFalse(g.showsScan());
        assertEquals(List.of(true), g.started);
        g.scan();
        assertTrue(g.showsScan());
    }

    @Test
    void forgetWhileOffStartsNoRun() {
        Game g = game();
        assertTrue(g.flow.setUp());
        g.flow.setOn(false);
        g.started.clear();
        g.flow.forget();
        assertEquals(List.of(), g.started);
    }

    @Test
    void sourceToggleHidesAndShowsTheSource() {
        Game g = onAndScanned();
        g.started.clear();
        g.flow.setSource(g.source.key(), false);
        assertFalse(g.showsScan());
        assertEquals(Optional.of(false), ScanStore.load(g.data, ID).toggle(g.source.key()));
        assertEquals(List.of(), g.started);
        g.flow.setSource(g.source.key(), true);
        assertTrue(g.showsScan());
        assertEquals(List.of(true), g.started);
    }

    @Test
    void addFolderReportsWhatHappened() {
        Game g = game();
        assertTrue(g.flow.setUp());
        Path empty = Tree.at(dir).dir("empty").path("empty");
        Path withLogs = Tree.at(dir).log("added/logs", "2020-01-01-1.log.gz", play("x.net")).path("added");
        List<ScanUi.Added> results = new ArrayList<>();
        g.flow.addFolder(empty, results::add);
        g.flow.addFolder(withLogs, results::add);
        assertEquals(List.of(ScanUi.Added.NO_LOGS, ScanUi.Added.ADDED_OFF), results);
        assertEquals(List.of(withLogs.toAbsolutePath().normalize().toString()), ScanStore.load(g.data, ID).added());
        assertEquals(List.of(), g.started);
        g.flow.setOn(true);
        g.started.clear();
        g.flow.addFolder(dir.resolve("added").resolve("logs"), results::add);
        assertEquals(ScanUi.Added.ADDED, results.get(results.size() - 1));
        assertEquals(List.of(true), g.started);
    }
}
