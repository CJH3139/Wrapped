package com.wrapped.server.pack;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Optional;

public final class PackExport {
    private PackExport() {
    }

    public static Pack write(Path target, Optional<byte[]> serverIconPng) throws IOException {
        Pack pack = PackBuilder.build(serverIconPng);
        Path parent = target.toAbsolutePath().getParent();
        Files.createDirectories(parent);
        Path tmp = parent.resolve(target.getFileName() + ".tmp");
        try {
            Files.write(tmp, pack.zip());
            Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(tmp);
        }
        return pack;
    }
}
