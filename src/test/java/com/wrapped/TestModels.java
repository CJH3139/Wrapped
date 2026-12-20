package com.wrapped;

import com.wrapped.store.LogDirs;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.UUID;
import java.util.function.Function;

public final class TestModels {
    private TestModels() {
    }

    public static WrappedModel load(Path gameDir, Path dataDir, String name, UUID uuid, LocalDate today) {
        return WrappedModel.load(gameDir, dataDir, name, uuid, k -> false, today, LogDirs::only);
    }

    public static WrappedModel load(Path gameDir, Path dataDir, String name, UUID uuid, LocalDate today,
            Function<Path, LogDirs> logDirs) {
        return WrappedModel.load(gameDir, dataDir, name, uuid, k -> false, today, logDirs);
    }
}
