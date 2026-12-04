package com.wrapped.store;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Set;
import java.util.zip.GZIPInputStream;

public final class Nbt {
    public static final long MAX_FILE = 4L << 20;
    private static final int MAX_DEPTH = 32;

    private Nbt() {
    }

    public static Optional<Long> findLong(Path file, Set<String> names) {
        try {
            if (!Files.isRegularFile(file) || Files.size(file) > MAX_FILE) {
                return Optional.empty();
            }
            try (InputStream raw = new BufferedInputStream(Files.newInputStream(file))) {
                raw.mark(2);
                int b1 = raw.read();
                int b2 = raw.read();
                raw.reset();
                InputStream in = b1 == 0x1f && b2 == 0x8b ? new GZIPInputStream(raw) : raw;
                DataInputStream data = new DataInputStream(in);
                byte type = data.readByte();
                if (type != 10) {
                    return Optional.empty();
                }
                data.skipNBytes(data.readUnsignedShort());
                return findLong(data, names, 1);
            }
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    private static Optional<Long> findLong(DataInputStream in, Set<String> names, int depth) throws IOException {
        if (depth > MAX_DEPTH) {
            throw new IOException("NBT too deep");
        }
        while (true) {
            byte type = in.readByte();
            if (type == 0) {
                return Optional.empty();
            }
            String name = in.readUTF();
            if (type == 4 && names.contains(name)) {
                return Optional.of(in.readLong());
            }
            if (type == 10) {
                Optional<Long> found = findLong(in, names, depth + 1);
                if (found.isPresent()) {
                    return found;
                }
            } else {
                skip(in, type, depth);
            }
        }
    }

    public static void skip(DataInputStream in, byte type, int depth) throws IOException {
        if (depth > MAX_DEPTH) {
            throw new IOException("NBT too deep");
        }
        switch (type) {
            case 1 -> in.skipNBytes(1);
            case 2 -> in.skipNBytes(2);
            case 3, 5 -> in.skipNBytes(4);
            case 4, 6 -> in.skipNBytes(8);
            case 7 -> in.skipNBytes(length(in));
            case 8 -> in.skipNBytes(in.readUnsignedShort());
            case 9 -> {
                byte element = in.readByte();
                int size = length(in);
                for (int i = 0; i < size; i++) {
                    skip(in, element, depth + 1);
                }
            }
            case 10 -> {
                while (true) {
                    byte t = in.readByte();
                    if (t == 0) {
                        return;
                    }
                    in.skipNBytes(in.readUnsignedShort());
                    skip(in, t, depth + 1);
                }
            }
            case 11 -> in.skipNBytes(4L * length(in));
            case 12 -> in.skipNBytes(8L * length(in));
            default -> throw new IOException("Bad NBT tag " + type);
        }
    }

    public static int length(DataInputStream in) throws IOException {
        int n = in.readInt();
        if (n < 0 || n > MAX_FILE) {
            throw new IOException("Bad NBT length " + n);
        }
        return n;
    }
}
