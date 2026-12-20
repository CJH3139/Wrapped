package com.wrapped.scan;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.BiConsumer;
import java.util.zip.GZIPOutputStream;

public final class Tree {
    private final Path root;

    private Tree(Path root) {
        this.root = root;
    }

    public static Tree at(Path root) {
        return new Tree(root);
    }

    public static void trace(ScanFiles files, BiConsumer<String, Path> trace) {
        files.trace = trace;
    }

    public Path path(String relative) {
        return root.resolve(relative);
    }

    public Tree dir(String relative) {
        try {
            Files.createDirectories(root.resolve(relative));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return this;
    }

    public Tree file(String relative, String text) {
        Path file = root.resolve(relative);
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, text, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return this;
    }

    public Tree log(String dirRelative, String name, String... lines) {
        Path file = root.resolve(dirRelative).resolve(name);
        String text = String.join("\n", lines) + "\n";
        try {
            Files.createDirectories(file.getParent());
            if (name.endsWith(".gz")) {
                try (OutputStream out = new GZIPOutputStream(Files.newOutputStream(file))) {
                    out.write(text.getBytes(StandardCharsets.UTF_8));
                }
            } else {
                Files.writeString(file, text, StandardCharsets.UTF_8);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return this;
    }
}
