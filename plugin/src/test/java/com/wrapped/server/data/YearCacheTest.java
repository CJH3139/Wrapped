package com.wrapped.server.data;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Optional;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class YearCacheTest {
    private final Queue<Runnable> queued = new ArrayDeque<>();
    private final Executor manual = queued::add;
    private final AtomicInteger builds = new AtomicInteger();

    private ServerYear empty(int year) {
        builds.incrementAndGet();
        ServerYear.Stat none = new ServerYear.Stat(List.of(), 0, ServerYear.Source.LIVE, null);
        return new ServerYear(year, none, none, none, none, none, none, none, none, 0, 0, null, 0, 0, null, 0, 0, "",
                null);
    }

    private void runQueued() {
        Runnable r;
        while ((r = queued.poll()) != null) {
            r.run();
        }
    }

    @Test
    void buildsOffCallerAndSharesFuture() {
        YearCache cache = new YearCache(manual, this::empty);
        CompletableFuture<ServerYear> a = cache.get(2026);
        CompletableFuture<ServerYear> b = cache.get(2026);
        assertSame(a, b);
        assertEquals(0, builds.get());
        assertFalse(a.isDone());
        assertEquals(Optional.empty(), cache.cached(2026));
        runQueued();
        assertEquals(1, builds.get());
        assertEquals(2026, a.join().year());
        assertTrue(cache.cached(2026).isPresent());
        assertSame(a, cache.get(2026));
    }

    @Test
    void refreshServesStaleResultWhileRebuilding() {
        YearCache cache = new YearCache(manual, this::empty);
        CompletableFuture<ServerYear> done = cache.get(2026);
        runQueued();
        CompletableFuture<ServerYear> pending = cache.get(2025);
        cache.refresh();
        assertSame(pending, cache.get(2025));
        CompletableFuture<ServerYear> stale = cache.get(2026);
        assertTrue(stale.isDone());
        assertSame(done.join(), stale.join());
        assertSame(stale, cache.get(2026));
        assertEquals(2, queued.size());
        runQueued();
        assertEquals(3, builds.get());
        CompletableFuture<ServerYear> fresh = cache.get(2026);
        assertTrue(fresh.isDone());
        assertNotSame(done.join(), fresh.join());
        assertSame(fresh.join(), cache.cached(2026).orElseThrow());
        assertEquals(3, builds.get());
    }

    @Test
    void resultIsCachedBeforeFutureCompletes() {
        AtomicReference<Optional<ServerYear>> seen = new AtomicReference<>();
        YearCache cache = new YearCache(manual, this::empty);
        cache.get(2026).thenAccept(y -> seen.set(cache.cached(2026)));
        runQueued();
        assertTrue(seen.get().isPresent());
    }

    @Test
    void instantFailureDoesNotThrow() {
        YearCache direct = new YearCache(Runnable::run, y -> {
            throw new IllegalStateException("no history");
        });
        CompletableFuture<ServerYear> f = assertDoesNotThrow(() -> direct.get(2026));
        assertTrue(f.isCompletedExceptionally());
        assertTrue(assertDoesNotThrow(() -> direct.get(2026)).isCompletedExceptionally());
        YearCache rejecting = new YearCache(r -> {
            throw new RejectedExecutionException("closing");
        }, this::empty);
        assertTrue(assertDoesNotThrow(() -> rejecting.get(2026)).isCompletedExceptionally());
        YearCache ok = new YearCache(Runnable::run, this::empty);
        assertEquals(2026, assertDoesNotThrow(() -> ok.get(2026)).join().year());
    }

    @Test
    void failedRebuildKeepsLastResult() {
        AtomicInteger calls = new AtomicInteger();
        YearCache cache = new YearCache(Runnable::run, y -> {
            if (calls.incrementAndGet() > 1) {
                throw new IllegalStateException("broken");
            }
            return empty(y);
        });
        ServerYear first = cache.get(2026).join();
        cache.refresh();
        assertSame(first, cache.get(2026).join());
        assertSame(first, cache.get(2026).join());
        assertEquals(3, calls.get());
    }
}
