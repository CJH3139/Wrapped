package com.wrapped.server.data;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.zip.GZIPInputStream;

public final class LogIngest {
    public static final String LATEST = "latest.log";

    public record Result(List<Session> sessions, Map<String, Integer> chat, boolean chatRecognised,
            List<Session> openAtEnd, Map<String, LocalDateTime> danglingCloses) {
    }

    public record Limits(int maxLineChars, long maxBytes, int maxLines) {
        public static final Limits DEFAULT = new Limits(512, 256L * 1024 * 1024, 500_000);
    }

    public static final class TooLargeException extends IOException {
        public TooLargeException(String reason) {
            super(reason);
        }
    }

    public static final class CancelledException extends IOException {
        public CancelledException() {
            super("cancelled");
        }
    }

    private LogIngest() {
    }

    public static boolean isLogFile(String name) {
        return name.equals(LATEST) || name.endsWith(".log.gz");
    }

    public static List<String> order(Collection<String> names) {
        List<String> out = new ArrayList<>();
        boolean latest = false;
        for (String name : names) {
            if (name.equals(LATEST)) {
                latest = true;
            } else if (isLogFile(name)) {
                out.add(name);
            }
        }
        out.sort(Comparator.naturalOrder());
        if (latest) {
            out.add(LATEST);
        }
        return out;
    }

    public static LocalDate dateOf(String name, LocalDate lastModified) {
        return ServerLogParser.fileDate(name).orElse(lastModified);
    }

    public static Result ingest(LocalDate date, List<String> lines, Set<String> knownNames) {
        ServerLogParser.Parsed all = ServerLogParser.parseAll(date, lines);
        SessionBuilder.FileSessions built = SessionBuilder.buildFile(all.lines());
        List<Session> sessions = built.sessions();
        List<String> messages = new ArrayList<>();
        for (LogLine l : all.lines()) {
            if (l.kind() == LogLine.Kind.CHAT) {
                messages.add("<" + l.name() + "> " + l.text());
            }
        }
        messages.addAll(all.others());
        Set<String> names = new HashSet<>(knownNames);
        for (Session s : sessions) {
            if (s.name() != null) {
                names.add(s.name());
            }
        }
        ChatTally tally = ChatTally.of(messages, names);
        return new Result(sessions, tally.byName(), tally.recognised(), built.openAtEnd(), built.danglingCloses());
    }

    public static List<String> readLines(Path file) throws IOException {
        return readLines(file, Limits.DEFAULT, () -> false);
    }

    public static List<String> readLines(Path file, Limits limits, BooleanSupplier cancelled) throws IOException {
        CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPLACE)
                .onUnmappableCharacter(CodingErrorAction.REPLACE);
        try (InputStream raw = Files.newInputStream(file);
                InputStream in = file.getFileName().toString().endsWith(".gz") ? new GZIPInputStream(raw) : raw;
                Reader reader = new InputStreamReader(new Capped(in, limits.maxBytes()), decoder)) {
            List<String> lines = new ArrayList<>();
            StringBuilder line = new StringBuilder();
            boolean afterCr = false;
            char[] buf = new char[8192];
            int n;
            while ((n = reader.read(buf)) != -1) {
                if (cancelled.getAsBoolean()) {
                    throw new CancelledException();
                }
                for (int i = 0; i < n; i++) {
                    char c = buf[i];
                    if (afterCr && c == '\n') {
                        afterCr = false;
                        continue;
                    }
                    afterCr = false;
                    if (c == '\n' || c == '\r') {
                        retain(lines, line, limits);
                        line.setLength(0);
                        afterCr = c == '\r';
                    } else if (line.length() < limits.maxLineChars()) {
                        line.append(c);
                    }
                }
            }
            retain(lines, line, limits);
            return lines;
        }
    }

    private static void retain(List<String> lines, StringBuilder line, Limits limits) throws TooLargeException {
        if (line.length() == 0) {
            return;
        }
        String text = line.toString();
        if (!ServerLogParser.isLogLine(text)) {
            return;
        }
        if (lines.size() >= limits.maxLines()) {
            throw new TooLargeException("more than " + limits.maxLines() + " log lines");
        }
        lines.add(text);
    }

    private static final class Capped extends FilterInputStream {
        private final long max;
        private long count;

        Capped(InputStream in, long max) {
            super(in);
            this.max = max;
        }

        @Override
        public int read() throws IOException {
            int b = super.read();
            if (b != -1) {
                add(1);
            }
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n = super.read(b, off, len);
            if (n > 0) {
                add(n);
            }
            return n;
        }

        @Override
        public long skip(long n) throws IOException {
            long skipped = super.skip(n);
            add(skipped);
            return skipped;
        }

        private void add(long n) throws TooLargeException {
            count += n;
            if (count > max) {
                throw new TooLargeException("more than " + max + " bytes");
            }
        }
    }
}
