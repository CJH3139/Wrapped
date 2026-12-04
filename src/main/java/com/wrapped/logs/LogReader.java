package com.wrapped.logs;

import java.io.BufferedReader;
import java.io.EOFException;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipException;

public final class LogReader {
    private static final int BUFFER = 1 << 16;

    private LogReader() {
    }

    public static Optional<String> stream(Path file, Consumer<String> lines) {
        MessageDigest digest = sha256();
        try (InputStream raw = Files.newInputStream(file);
                InputStream in = file.getFileName().toString().endsWith(".gz")
                        ? new CutShort(new GZIPInputStream(raw, BUFFER)) : raw;
                DigestInputStream digesting = new DigestInputStream(in, digest);
                BufferedReader reader = new BufferedReader(new InputStreamReader(digesting, StandardCharsets.UTF_8.newDecoder()
                        .onMalformedInput(CodingErrorAction.REPLACE)
                        .onUnmappableCharacter(CodingErrorAction.REPLACE)), BUFFER)) {
            String line;
            boolean any = false;
            while ((line = reader.readLine()) != null) {
                lines.accept(line);
                any = true;
            }
            if (in instanceof CutShort cut && cut.cut && !any) {
                return Optional.empty();
            }
            return Optional.of(HexFormat.of().formatHex(digest.digest()));
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    // A log the game was killed while compressing ends early; keep everything before the damage.
    private static final class CutShort extends FilterInputStream {
        boolean cut;

        CutShort(InputStream in) {
            super(in);
        }

        @Override
        public int read() throws IOException {
            if (cut) {
                return -1;
            }
            try {
                return super.read();
            } catch (EOFException | ZipException e) {
                cut = true;
                return -1;
            }
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (cut) {
                return -1;
            }
            try {
                return super.read(b, off, len);
            } catch (EOFException | ZipException e) {
                cut = true;
                return -1;
            }
        }
    }

    public static Optional<List<String>> readLines(Path file) {
        List<String> lines = new ArrayList<>();
        return stream(file, lines::add).map(fingerprint -> lines);
    }

    public static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
