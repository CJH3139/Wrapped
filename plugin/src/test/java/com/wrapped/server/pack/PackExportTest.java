package com.wrapped.server.pack;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PackExportTest {
    @TempDir
    Path dir;

    @Test
    void writesZipAtomicallyAndReplacesOld() throws IOException {
        Path target = dir.resolve("sub").resolve("wrapped-pack.zip");
        PackExport.write(target, Optional.empty());
        Pack pack = PackExport.write(target, Optional.of(new byte[] {1, 2, 3}));
        assertArrayEquals(pack.zip(), Files.readAllBytes(target));
        assertEquals(PackBuilder.build(Optional.of(new byte[] {1, 2, 3})).sha1Hex(), pack.sha1Hex());
        assertFalse(Files.exists(dir.resolve("sub").resolve("wrapped-pack.zip.tmp")));
    }
}
