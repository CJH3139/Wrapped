package com.wrapped.server.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LogIngestTest {
    private static final UUID STEVE = UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5");
    private static final String SHORT_LINE = "[10:00:00 INFO]: x";

    @TempDir
    Path dir;

    private Path gzip(String name, String content) throws IOException {
        Path gz = dir.resolve(name);
        try (OutputStream out = new GZIPOutputStream(Files.newOutputStream(gz))) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
        }
        return gz;
    }

    @Test
    void orderKeepsLogFilesWithLatestLast() {
        assertEquals(List.of("2026-01-02-1.log.gz", "2026-03-04-1.log.gz", "latest.log"),
                LogIngest.order(List.of("latest.log", "2026-03-04-1.log.gz", "debug.log", "notes.txt",
                        "2026-01-02-1.log.gz")));
        assertEquals(List.of(), LogIngest.order(List.of("debug.log")));
    }

    @Test
    void largeFileWithManyKnownNamesIsFast() {
        Set<String> names = new java.util.HashSet<>();
        for (int i = 0; i < 2000; i++) {
            names.add("Player" + i);
        }
        List<String> lines = new ArrayList<>();
        for (int i = 0; i < 200_000; i++) {
            String time = String.format("[%02d:%02d:%02d INFO]: ", (i / 3600) % 24, (i / 60) % 60, i % 60);
            lines.add(time + (i % 2 == 0 ? "<Player" + (i % 2000) + "> hello" : "Can't keep up! Running 2000ms"));
        }
        long start = System.nanoTime();
        LogIngest.Result r = LogIngest.ingest(LocalDate.of(2026, 3, 4), lines, names);
        long ms = (System.nanoTime() - start) / 1_000_000;
        assertTrue(ms < 3000, "took " + ms + " ms");
        assertTrue(r.chatRecognised());
        assertEquals(100, r.chat().get("Player0"));
    }

    @Test
    void dateFromNameElseLastModified() {
        LocalDate fallback = LocalDate.of(2026, 5, 5);
        assertEquals(LocalDate.of(2026, 3, 4), LogIngest.dateOf("2026-03-04-2.log.gz", fallback));
        assertEquals(fallback, LogIngest.dateOf("latest.log", fallback));
    }

    @Test
    void vanillaFileGivesSessionsAndRecognisedChat() {
        LogIngest.Result r = LogIngest.ingest(LocalDate.of(2026, 3, 4), List.of(
                "[10:00:00] [User Authenticator #1/INFO]: UUID of player Steve is " + STEVE,
                "[10:00:01] [Server thread/INFO]: Steve[/127.0.0.1:5555] logged in with entity id 1 at (0, 64, 0)",
                "[10:01:00] [Async Chat Thread - #0/INFO]: <Steve> hello",
                "[10:02:00] [Async Chat Thread - #0/INFO]: [Not Secure] <Steve> again",
                "[11:00:01] [Server thread/INFO]: Steve lost connection: Disconnected"), Set.of());
        assertEquals(List.of(new Session(STEVE, "Steve", LocalDateTime.of(2026, 3, 4, 10, 0, 1),
                LocalDateTime.of(2026, 3, 4, 11, 0, 1))), r.sessions());
        assertEquals(Map.of("Steve", 2), r.chat());
        assertTrue(r.chatRecognised());
    }

    @Test
    void pluginChatFormatIsNotRecognised() {
        LogIngest.Result r = LogIngest.ingest(LocalDate.of(2026, 3, 4), List.of(
                "[10:00:05 INFO]: Alex joined the game",
                "[10:01:00 INFO]: [Member] Alex: hi",
                "[10:02:00 INFO]: [Member] Alex: hello",
                "[10:03:00 INFO]: Alex left the game"), Set.of());
        assertEquals(1, r.sessions().size());
        assertEquals(Map.of(), r.chat());
        assertFalse(r.chatRecognised());
    }

    @Test
    void knownNamesFromUserCacheCountTowardTheRatioOnly() {
        List<String> lines = List.of("[10:00:00 INFO]: <Steve> hi", "[10:01:00 INFO]: [Member] Kai: hi");
        LogIngest.Result known = LogIngest.ingest(LocalDate.of(2026, 3, 4), lines, Set.of("Kai"));
        assertEquals(Map.of("Steve", 1), known.chat());
        assertFalse(known.chatRecognised());
        assertTrue(LogIngest.ingest(LocalDate.of(2026, 3, 4), lines, Set.of()).chatRecognised());
    }

    @Test
    void readsGzipAndPlainWithBadBytes() throws IOException {
        Path gz = gzip("2026-03-04-1.log.gz", "[10:00:00 INFO]: one\n[10:00:01 INFO]: two\n");
        assertEquals(List.of("[10:00:00 INFO]: one", "[10:00:01 INFO]: two"), LogIngest.readLines(gz));
        Path plain = dir.resolve("latest.log");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        bytes.write("[10:00:00 INFO]: a".getBytes(StandardCharsets.US_ASCII));
        bytes.write(0xC3);
        bytes.write("\n[10:00:01 INFO]: b".getBytes(StandardCharsets.US_ASCII));
        Files.write(plain, bytes.toByteArray());
        assertEquals(List.of("[10:00:00 INFO]: a�", "[10:00:01 INFO]: b"), LogIngest.readLines(plain));
    }

    @Test
    void unprefixedJunkIsNotRetained() throws IOException {
        Path file = dir.resolve("latest.log");
        Files.writeString(file, "java.lang.RuntimeException: boom\n\tat a.b.C(C.java:1)\n\n"
                + "[10:00:00 INFO]: kept\r\nplain junk\r[10:00:01] [Server thread/WARN]: also kept\n");
        assertEquals(List.of("[10:00:00 INFO]: kept", "[10:00:01] [Server thread/WARN]: also kept"),
                LogIngest.readLines(file));
    }

    @Test
    void retainedLinesAreTruncatedTo512Chars() throws IOException {
        Path file = dir.resolve("latest.log");
        String longLine = "[10:00:00 INFO]: " + "x".repeat(2000);
        Files.writeString(file, longLine + "\n" + SHORT_LINE + "\n");
        List<String> lines = LogIngest.readLines(file);
        assertEquals(2, lines.size());
        assertEquals(512, LogIngest.Limits.DEFAULT.maxLineChars());
        assertEquals(longLine.substring(0, 512), lines.get(0));
        assertEquals(SHORT_LINE, lines.get(1));
    }

    @Test
    void retainedLineCapIsTooLarge() throws IOException {
        Path file = dir.resolve("latest.log");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 10; i++) {
            sb.append(SHORT_LINE).append('\n').append("junk line ").append(i).append('\n');
        }
        Files.writeString(file, sb.toString());
        assertThrows(LogIngest.TooLargeException.class,
                () -> LogIngest.readLines(file, new LogIngest.Limits(512, 1_000_000, 9), () -> false));
        assertEquals(10, LogIngest.readLines(file, new LogIngest.Limits(512, 1_000_000, 10), () -> false).size());
    }

    @Test
    void fileOverByteCapIsTooLarge() throws IOException {
        Path gz = gzip("2026-03-04-1.log.gz", (SHORT_LINE + "\n").repeat(300));
        assertThrows(LogIngest.TooLargeException.class,
                () -> LogIngest.readLines(gz, new LogIngest.Limits(512, 4096, 500_000), () -> false));
        assertEquals(300, LogIngest.readLines(gz, new LogIngest.Limits(512, 10_000, 500_000), () -> false).size());
    }

    @Test
    void cancelledReadStops() throws IOException {
        Path file = dir.resolve("latest.log");
        Files.writeString(file, SHORT_LINE + "\n" + SHORT_LINE + "\n");
        assertThrows(LogIngest.CancelledException.class,
                () -> LogIngest.readLines(file, LogIngest.Limits.DEFAULT, () -> true));
    }

    @Test
    void mixedLogGivesSameSessionsAndChatAsUnfilteredLines() throws IOException {
        List<String> raw = new ArrayList<>(List.of(
                "[09:59:00] [Server thread/INFO]: Starting minecraft server version 1.21.4",
                "[10:00:00] [User Authenticator #1/INFO]: UUID of player Steve is " + STEVE,
                "[10:00:01] [Server thread/INFO]: Steve[/127.0.0.1:5555] logged in with entity id 1 at (0, 64, 0)",
                "[10:00:01] [Server thread/INFO]: Steve joined the game",
                "[10:00:30] [Server thread/ERROR]: Something broke",
                "java.lang.IllegalStateException: broke",
                "\tat com.example.Thing.run(Thing.java:42)",
                "",
                "[10:01:00] [Async Chat Thread - #0/INFO]: <Steve> hello",
                "[10:01:30 INFO]: [Discord] Alex: from discord",
                "    continuation of a multi-line message",
                "[10:02:00] [Async Chat Thread - #0/INFO]: [Not Secure] <Steve> again",
                "[11:00:01] [Server thread/INFO]: Steve lost connection: Disconnected",
                "[11:00:01] [Server thread/INFO]: Steve left the game",
                "[11:05:00] [Server thread/INFO]: Stopping server"));
        Path file = dir.resolve("latest.log");
        Files.writeString(file, String.join("\n", raw) + "\n");
        LocalDate date = LocalDate.of(2026, 3, 4);
        LogIngest.Result unfiltered = LogIngest.ingest(date, raw, Set.of("Alex"));
        LogIngest.Result streamed = LogIngest.ingest(date, LogIngest.readLines(file), Set.of("Alex"));
        assertEquals(unfiltered, streamed);
        assertEquals(1, streamed.sessions().size());
        assertEquals(Map.of("Steve", 2), streamed.chat());
    }
}
