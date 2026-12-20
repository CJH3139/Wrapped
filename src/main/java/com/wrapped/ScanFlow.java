package com.wrapped;

import com.wrapped.gui.ScanUi;
import com.wrapped.gui.WrappedData;
import com.wrapped.scan.Discovery;
import com.wrapped.scan.Env;
import com.wrapped.scan.ScanFiles;
import com.wrapped.scan.ScanService;
import com.wrapped.scan.ScanSnapshot;
import com.wrapped.scan.ScanView;
import com.wrapped.store.ScanStore;
import java.lang.System.Logger.Level;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

final class ScanFlow {
    private static final System.Logger LOGGER = System.getLogger("wrapped");

    private interface Change {
        void apply(ScanStore store);
    }

    private final WrappedModel model;
    private final ScanService service;
    private final Env env;
    private final Executor worker;
    private final Consumer<Boolean> startScan;
    private final Consumer<WrappedData> publish;
    private final Runnable lookUpNames;
    private final Runnable mergeAnswered;
    private final AtomicInteger failures = new AtomicInteger();
    private volatile boolean available;
    private volatile ScanStore.Choice choice = ScanStore.Choice.UNASKED;
    private volatile List<String> launchers = List.of();
    private volatile boolean offerOnlyThis;
    private volatile boolean answered;
    private volatile boolean dismissed;
    private volatile List<ScanView.Row> rows = List.of();

    ScanFlow(WrappedModel model, ScanService service, Env env, Executor worker, Consumer<Boolean> startScan,
            Consumer<WrappedData> publish, Runnable lookUpNames, Runnable mergeAnswered) {
        this.model = model;
        this.service = service;
        this.env = env;
        this.worker = worker;
        this.startScan = startScan;
        this.publish = publish;
        this.lookUpNames = lookUpNames;
        this.mergeAnswered = mergeAnswered;
    }

    boolean setUp() {
        ScanStore store = service.store();
        store.reloadIfChanged();
        if (!store.usable()) {
            LOGGER.log(Level.WARNING, "The instance scan is off this session: its store cannot be saved");
            return false;
        }
        ScanStore.Choice stored = store.choice();
        launchers = service.sandboxed() || stored != ScanStore.Choice.UNASKED ? List.of() : service.launchersPresent();
        choice = stored;
        offerOnlyThis = model.shouldAskMerge();
        refreshRows();
        available = true;
        if (stored == ScanStore.Choice.ON) {
            try {
                show(service.snapshot());
            } catch (RuntimeException | LinkageError e) {
                failures.incrementAndGet();
                LOGGER.log(Level.WARNING, "Could not show stored scan history", e);
            }
        }
        return true;
    }

    private boolean usable() {
        if (service.store().usable()) {
            return true;
        }
        if (available) {
            available = false;
            LOGGER.log(Level.WARNING, "Stopped the instance scan: its store can no longer be saved");
            show(ScanSnapshot.EMPTY);
        }
        return false;
    }

    boolean available() {
        return available;
    }

    boolean sandboxed() {
        return service.sandboxed();
    }

    boolean on() {
        return choice == ScanStore.Choice.ON;
    }

    List<ScanView.Row> rows() {
        return rows;
    }

    int failures() {
        return failures.get();
    }

    void failed() {
        failures.incrementAndGet();
    }

    private boolean promptDue() {
        return available && !answered && choice == ScanStore.Choice.UNASKED && !service.sandboxed()
                && !launchers.isEmpty();
    }

    Optional<ScanUi.Prompt> prompt() {
        if (dismissed || !promptDue()) {
            return Optional.empty();
        }
        return Optional.of(new ScanUi.Prompt(launchers, offerOnlyThis, env.os() == Env.Os.MAC));
    }

    boolean coversMerge() {
        return available && (choice == ScanStore.Choice.ON || promptDue());
    }

    void dismiss() {
        dismissed = true;
    }

    void answer(ScanUi.Answer answer) {
        if (!available || answered || answer == null) {
            return;
        }
        answered = true;
        mergeAnswered.run();
        worker.execute(() -> {
            try {
                ScanStore store = service.store();
                store.reloadIfChanged();
                boolean undecided = model.shouldAskMerge();
                if (store.choice() == ScanStore.Choice.UNASKED) {
                    store.choose(answer == ScanUi.Answer.YES ? ScanStore.Choice.ON : ScanStore.Choice.OFF);
                    store.save();
                }
                choice = store.choice();
                if (undecided) {
                    model.answerMerge(answer != ScanUi.Answer.NOT_NOW);
                }
                publish.accept(model.data());
                refreshRows();
                if (usable() && choice == ScanStore.Choice.ON) {
                    startScan.accept(true);
                }
            } catch (RuntimeException | LinkageError e) {
                LOGGER.log(Level.WARNING, "Could not save the instance scan answer", e);
            }
        });
    }

    private void refreshRows() {
        try {
            rows = List.copyOf(service.rows());
        } catch (RuntimeException | LinkageError e) {
            LOGGER.log(Level.WARNING, "Could not list scanned instances", e);
        }
    }

    private void change(String what, Change work) {
        if (!available) {
            return;
        }
        worker.execute(() -> {
            try {
                ScanStore store = service.store();
                store.reloadIfChanged();
                if (usable()) {
                    work.apply(store);
                    usable();
                }
            } catch (RuntimeException | LinkageError e) {
                failures.incrementAndGet();
                LOGGER.log(Level.WARNING, "Could not " + what, e);
            }
            refreshRows();
        });
    }

    private boolean show(ScanSnapshot snapshot) {
        boolean changed = model.applyScan(snapshot);
        publish.accept(model.data());
        return changed;
    }

    void setOn(boolean on) {
        if (!available) {
            return;
        }
        if (on && choice == ScanStore.Choice.UNASKED) {
            mergeAnswered.run();
        }
        answered = true;
        choice = on ? ScanStore.Choice.ON : ScanStore.Choice.OFF;
        change("change the instance scan setting", store -> {
            if (!on) {
                store.choose(ScanStore.Choice.OFF);
                store.save();
                choice = store.choice();
                show(ScanSnapshot.EMPTY);
                return;
            }
            boolean merge = ScanTurnOn.merges(store.choice(), model.shouldAskMerge());
            if (store.choice() != ScanStore.Choice.ON) {
                store.choose(ScanStore.Choice.ON);
                store.save();
            }
            choice = store.choice();
            if (merge) {
                mergeAnswered.run();
                model.answerMerge(true);
            }
            show(service.snapshot());
            startScan.accept(true);
        });
    }

    void setSource(String key, boolean on) {
        if (key == null) {
            return;
        }
        change("change an instance scan source", store -> {
            store.setToggle(key, on);
            store.save();
            choice = store.choice();
            show(service.snapshot());
            if (on && choice == ScanStore.Choice.ON) {
                startScan.accept(true);
            }
        });
    }

    void forget() {
        change("forget scanned history", store -> {
            store.forget();
            store.save();
            choice = store.choice();
            show(ScanSnapshot.EMPTY);
            if (choice == ScanStore.Choice.ON) {
                startScan.accept(true);
            }
        });
    }

    void addFolder(Path folder, Consumer<ScanUi.Added> result) {
        if (folder == null) {
            return;
        }
        change("add a folder to the instance scan", store -> {
            Path normal = folder.toAbsolutePath().normalize();
            ScanFiles files = new ScanFiles(env);
            files.allowProtected(true);
            if (Discovery.addedFolder(normal, files).isEmpty()) {
                result.accept(ScanUi.Added.NO_LOGS);
                return;
            }
            store.addFolder(normal.toString());
            store.save();
            choice = store.choice();
            if (choice == ScanStore.Choice.ON) {
                result.accept(ScanUi.Added.ADDED);
                startScan.accept(true);
            } else {
                result.accept(ScanUi.Added.ADDED_OFF);
            }
        });
    }

    void scan(boolean force, Consumer<ScanService.Progress> progress) {
        if (!available) {
            return;
        }
        try {
            service.run(LocalDate.now(), force, progress);
        } catch (RuntimeException | LinkageError | OutOfMemoryError e) {
            failures.incrementAndGet();
            LOGGER.log(Level.WARNING, "Could not scan other instances", e);
        }
        worker.execute(this::afterRun);
    }

    private void afterRun() {
        try {
            if (usable() && model.applyScan(service.snapshot())) {
                publish.accept(model.data());
                lookUpNames.run();
            }
        } catch (RuntimeException | LinkageError e) {
            failures.incrementAndGet();
            LOGGER.log(Level.WARNING, "Could not apply the instance scan", e);
        }
        refreshRows();
    }

    void refresh() {
        if (!available) {
            return;
        }
        try {
            service.store().reloadIfChanged();
            if (!usable()) {
                return;
            }
            choice = service.store().choice();
            offerOnlyThis = model.shouldAskMerge();
            if (model.applyScan(service.snapshot())) {
                publish.accept(model.data());
            }
        } catch (RuntimeException | LinkageError e) {
            LOGGER.log(Level.WARNING, "Could not check Total merge state", e);
        }
        refreshRows();
        startScan.accept(false);
    }
}
