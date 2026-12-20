package com.wrapped.scan;

import com.wrapped.store.TotalStore;
import java.nio.file.Path;
import java.util.Optional;

public record Source(String launcher, boolean bestEffort, Path logDir, Optional<Path> gameDir, String label) {
    public String key() {
        return TotalStore.key(logDir);
    }
}
