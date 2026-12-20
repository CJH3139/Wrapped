package com.wrapped.scan;

import com.wrapped.logs.LogFileName;
import com.wrapped.stats.FileRecord;
import com.wrapped.stats.FileRecords;
import com.wrapped.store.HistoryLoader;
import com.wrapped.store.ScanStore;
import com.wrapped.store.TotalStore;
import java.lang.System.Logger.Level;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

public final class ScanReader {
    public static final long LIST_TIMEOUT_MS = 5_000;
    public static final long READ_TIMEOUT_MS = 30_000;
    public static final int SAVE_EVERY = 50;

    private static final long POOL_STOP_MS = 1_000;
    private static final int MAX_TIMEOUTS = 2;
    private static final System.Logger LOGGER = System.getLogger("wrapped");
    private static final String LATEST = "latest.log";

    private record Candidate(ScanFiles.Entry entry, LogFileName parsed, boolean latest, boolean parse) {
        String name() {
            return entry.name();
        }
    }

    private final ScanFiles files;
    private final ScanStore store;
    private final String hint;
    private final long maxLog;
    private final long maxGz;
    private final long listTimeoutMs;
    private final long readTimeoutMs;
    private final Function<Path, List<ScanFiles.Entry>> lister;
    private final Set<String> unlisted = ConcurrentHashMap.newKeySet();

    public ScanReader(ScanFiles files, ScanStore store, String accountName) {
        this(files, store, accountName, ScanFiles.MAX_LOG, ScanFiles.MAX_GZ, LIST_TIMEOUT_MS, READ_TIMEOUT_MS, files::list);
    }

    ScanReader(ScanFiles files, ScanStore store, String accountName, long maxLog, long maxGz, long listTimeoutMs,
            long readTimeoutMs, Function<Path, List<ScanFiles.Entry>> lister) {
        this.files = files;
        this.store = store;
        this.hint = accountName == null ? FileRecord.UNKNOWN : accountName;
        this.maxLog = maxLog;
        this.maxGz = maxGz;
        this.listTimeoutMs = listTimeoutMs;
        this.readTimeoutMs = readTimeoutMs;
        this.lister = lister;
    }

    static ScanStore.SourceEntry describe(Source source, Map<String, ScanStore.FileEntry> files) {
        return new ScanStore.SourceEntry(source.launcher(), source.bestEffort(), source.logDir().toString(),
                source.gameDir().map(TotalStore::key).orElse(""), source.label(), files);
    }

    public boolean listFailed(String sourceKey) {
        return unlisted.contains(sourceKey);
    }

    public Map<String, FileRecord> read(Source source, Runnable onFile, BooleanSupplier cancelled) {
        Optional<List<ScanFiles.Entry>> listed = list(source.logDir());
        if (listed.isEmpty() || (listed.get().isEmpty() && !files.isDirectory(source.logDir()))) {
            unlisted.add(source.key());
        }
        if (listed.isEmpty() || listed.get().isEmpty()) {
            return Map.of();
        }
        String key = source.key();
        ScanStore.SourceEntry known = store.sources().get(key);
        Map<String, ScanStore.FileEntry> index = known == null ? Map.of() : known.files();
        List<Candidate> candidates = candidates(source, listed.get(), index);
        Map<String, FileRecord> fresh = new LinkedHashMap<>();
        List<Candidate> pending = candidates.stream().filter(Candidate::parse).toList();
        if (pending.isEmpty()) {
            for (int i = 0; i < candidates.size() && !cancelled.getAsBoolean(); i++) {
                onFile.run();
            }
            return fresh;
        }
        AtomicBoolean stop = new AtomicBoolean();
        int threads = Math.min(HistoryLoader.threads(), pending.size());
        ThreadPoolExecutor pool = new ThreadPoolExecutor(threads, threads, 0L, TimeUnit.MILLISECONDS,
                new LinkedBlockingQueue<>(), daemonFactory());
        try {
            List<Future<Optional<FileRecord>>> futures = new ArrayList<>();
            for (Candidate c : pending) {
                futures.add(pool.submit(() -> stop.get() ? Optional.<FileRecord>empty() : parse(c)));
            }
            int next = 0;
            int stored = 0;
            int timeouts = 0;
            for (Candidate c : candidates) {
                if (cancelled.getAsBoolean()) {
                    break;
                }
                if (c.parse()) {
                    Optional<FileRecord> record;
                    Future<Optional<FileRecord>> future = futures.get(next++);
                    try {
                        record = future.get(readTimeoutMs, TimeUnit.MILLISECONDS);
                    } catch (ExecutionException e) {
                        LOGGER.log(Level.WARNING, "Could not read " + c.entry().path(), e.getCause());
                        record = Optional.empty();
                    } catch (TimeoutException e) {
                        future.cancel(true);
                        if (++timeouts >= MAX_TIMEOUTS) {
                            LOGGER.log(Level.WARNING, "Stopped reading " + source.logDir() + " for now: " + c.name()
                                    + " also took over " + readTimeoutMs + " ms");
                            break;
                        }
                        LOGGER.log(Level.WARNING, "Skipped " + c.name() + " in " + source.logDir() + " for now: it took over "
                                + readTimeoutMs + " ms");
                        pool.setMaximumPoolSize(pool.getMaximumPoolSize() + 1);
                        pool.setCorePoolSize(pool.getCorePoolSize() + 1);
                        record = Optional.empty();
                    }
                    if (record.isPresent()) {
                        if (c.latest()) {
                            fresh.put(c.name(), record.get());
                        } else {
                            synchronized (store) {
                                if (cancelled.getAsBoolean()) {
                                    break;
                                }
                                keep(source, key, c, record.get());
                            }
                            stored++;
                            if (stored % SAVE_EVERY == 0) {
                                store.save();
                            }
                        }
                    }
                }
                onFile.run();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            stop.set(true);
            pool.shutdownNow();
            try {
                pool.awaitTermination(POOL_STOP_MS, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        return fresh;
    }

    private List<Candidate> candidates(Source source, List<ScanFiles.Entry> listed, Map<String, ScanStore.FileEntry> index) {
        List<String> skipped = new ArrayList<>();
        List<Candidate> out = new ArrayList<>();
        for (ScanFiles.Entry e : listed) {
            if (e.directory() || !files.isLogName(e.name())) {
                continue;
            }
            if (e.offline() || e.size() > (e.name().endsWith(".gz") ? maxGz : maxLog)) {
                skipped.add(e.name());
                continue;
            }
            if (e.name().equals(LATEST)) {
                LocalDate date = LocalDate.ofInstant(Instant.ofEpochMilli(e.modified()), ZoneId.systemDefault());
                out.add(new Candidate(e, new LogFileName(date, Integer.MAX_VALUE, false), true, true));
                continue;
            }
            Optional<LogFileName> name = LogFileName.parse(e.name());
            if (name.isPresent()) {
                out.add(new Candidate(e, name.get(), false, !unchanged(e, index.get(e.name()))));
            }
        }
        if (!skipped.isEmpty()) {
            skipped.sort(Comparator.naturalOrder());
            LOGGER.log(Level.WARNING, "Skipped in " + source.logDir() + ": " + String.join(", ", skipped));
        }
        out.sort(Comparator.comparing(Candidate::parsed, HistoryLoader.ORDER).thenComparing(Candidate::name));
        return out;
    }

    private boolean unchanged(ScanFiles.Entry e, ScanStore.FileEntry known) {
        return known != null && known.size() == e.size() && known.modified() == e.modified()
                && store.record(known.fingerprint()).isPresent();
    }

    private void keep(Source source, String key, Candidate c, FileRecord record) {
        store.putRecord(record);
        ScanStore.FileEntry entry = new ScanStore.FileEntry(c.entry().size(), c.entry().modified(), record.fingerprint());
        store.putSource(key, describe(source, Map.of(c.name(), entry)));
    }

    private Optional<FileRecord> parse(Candidate c) {
        try {
            FileRecords.Builder builder = new FileRecords.Builder(c.parsed().date(), hint);
            Optional<String> fingerprint = files.readLog(c.entry().path(), builder::accept);
            return fingerprint.map(fp -> builder.finish(c.name(), false, fp));
        } catch (OutOfMemoryError e) {
            LOGGER.log(Level.WARNING, "Skipped " + c.entry().path() + ": out of memory", e);
            return Optional.empty();
        } catch (RuntimeException e) {
            LOGGER.log(Level.WARNING, "Could not read " + c.entry().path(), e);
            return Optional.empty();
        }
    }

    private Optional<List<ScanFiles.Entry>> list(Path dir) {
        FutureTask<List<ScanFiles.Entry>> task = new FutureTask<>(() -> lister.apply(dir));
        Thread thread = new Thread(task, "Wrapped scan list");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.start();
        try {
            return Optional.ofNullable(task.get(listTimeoutMs, TimeUnit.MILLISECONDS));
        } catch (TimeoutException e) {
            task.cancel(true);
            LOGGER.log(Level.WARNING, "Skipped " + dir + " for now: listing it took over " + listTimeoutMs + " ms");
            return Optional.empty();
        } catch (ExecutionException e) {
            LOGGER.log(Level.WARNING, "Could not list " + dir, e.getCause());
            return Optional.empty();
        } catch (InterruptedException e) {
            task.cancel(true);
            Thread.currentThread().interrupt();
            return Optional.empty();
        }
    }

    private static ThreadFactory daemonFactory() {
        AtomicInteger n = new AtomicInteger();
        return r -> {
            Thread t = new Thread(r, "Wrapped scan reader " + n.incrementAndGet());
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            return t;
        };
    }
}
