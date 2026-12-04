package com.wrapped.server.bukkit;

import com.wrapped.server.show.ViewerState;
import com.wrapped.server.show.ViewerStateStore;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

final class StateKeeper {
    private final ViewerStateStore store;
    private final Logger log;
    private final ExecutorService io;

    StateKeeper(ViewerStateStore store, Logger log) {
        this.store = store;
        this.log = log;
        this.io = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "Wrapped viewer state");
            t.setDaemon(true);
            return t;
        });
    }

    CompletableFuture<Void> save(List<ViewerState> states) {
        try {
            return CompletableFuture.runAsync(() -> states.forEach(store::save), io);
        } catch (RejectedExecutionException e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    CompletableFuture<Optional<ViewerState>> load(UUID id) {
        try {
            return CompletableFuture.supplyAsync(() -> store.load(id), io);
        } catch (RejectedExecutionException e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    void delete(UUID id) {
        Runnable task = () -> {
            try {
                store.delete(id);
            } catch (RuntimeException | LinkageError e) {
                log.log(Level.WARNING, "Could not delete saved viewer state " + id, e);
            }
        };
        try {
            io.execute(task);
        } catch (RejectedExecutionException e) {
            task.run();
        }
    }

    void shutdown() {
        io.shutdown();
        try {
            if (!io.awaitTermination(5, TimeUnit.SECONDS)) {
                log.warning("Saved viewer state was not cleaned up in time; it is restored on next join");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
