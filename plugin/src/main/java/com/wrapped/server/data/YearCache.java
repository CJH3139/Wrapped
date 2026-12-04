package com.wrapped.server.data;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Function;

public final class YearCache {
    private record Done(ServerYear value, CompletableFuture<ServerYear> future) {
    }

    private final Executor async;
    private final Function<Integer, ServerYear> build;
    private final Map<Integer, CompletableFuture<ServerYear>> running = new HashMap<>();
    private final Map<Integer, Done> results = new HashMap<>();
    private final Set<Integer> stale = new HashSet<>();

    public YearCache(Executor async, Function<Integer, ServerYear> build) {
        this.async = async;
        this.build = build;
    }

    public CompletableFuture<ServerYear> get(int year) {
        CompletableFuture<ServerYear> start = null;
        CompletableFuture<ServerYear> answer;
        synchronized (this) {
            Done done = results.get(year);
            CompletableFuture<ServerYear> inFlight = running.get(year);
            if (done != null) {
                answer = done.future().isDone() ? done.future() : CompletableFuture.completedFuture(done.value());
                if (inFlight == null && stale.remove(year)) {
                    start = new CompletableFuture<>();
                    running.put(year, start);
                }
            } else if (inFlight != null) {
                answer = inFlight;
            } else {
                start = new CompletableFuture<>();
                running.put(year, start);
                answer = start;
            }
        }
        if (start != null) {
            launch(year, start);
        }
        return answer;
    }

    public synchronized Optional<ServerYear> cached(int year) {
        Done done = results.get(year);
        return done == null ? Optional.empty() : Optional.of(done.value());
    }

    public synchronized void refresh() {
        stale.addAll(results.keySet());
    }

    private void launch(int year, CompletableFuture<ServerYear> out) {
        try {
            async.execute(() -> run(year, out));
        } catch (RuntimeException e) {
            failed(year, out, e);
        }
    }

    private void run(int year, CompletableFuture<ServerYear> out) {
        ServerYear value;
        try {
            value = build.apply(year);
        } catch (RuntimeException | LinkageError e) {
            failed(year, out, e);
            return;
        }
        synchronized (this) {
            running.remove(year, out);
            results.put(year, new Done(value, out));
        }
        out.complete(value);
    }

    private void failed(int year, CompletableFuture<ServerYear> out, Throwable error) {
        synchronized (this) {
            running.remove(year, out);
            if (results.containsKey(year)) {
                stale.add(year);
            }
        }
        out.completeExceptionally(error);
    }
}
