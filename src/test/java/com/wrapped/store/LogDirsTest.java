package com.wrapped.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wrapped.sessions.Session;
import com.wrapped.stats.FileRecord;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.zip.GZIPOutputStream;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Layout;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.FileAppender;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.layout.PatternLayout;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LogDirsTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 4);

    @TempDir
    Path root;

    private static void log(Path dir, String name, String host, String time) throws IOException {
        Files.createDirectories(dir);
        String text = "[" + time + "] [main/INFO]: Setting user: iCJH\n"
                + "[" + time + "] [Render thread/INFO]: Connecting to " + host + ", 25565\n"
                + "[23:00:00] [Render thread/INFO]: Stopping!\n";
        Path f = dir.resolve(name);
        if (name.endsWith(".gz")) {
            try (OutputStream out = new GZIPOutputStream(Files.newOutputStream(f))) {
                out.write(text.getBytes(StandardCharsets.UTF_8));
            }
        } else {
            Files.writeString(f, text, StandardCharsets.UTF_8);
        }
    }

    private static List<String> hosts(List<FileRecord> records) {
        return records.stream().flatMap(r -> r.sessions().stream()).map(s -> s.target().id()).sorted().toList();
    }

    private static FileRecord with(List<FileRecord> records, String host) {
        return records.stream()
                .filter(r -> r.sessions().stream().anyMatch(s -> s.target().id().equals(host)))
                .findFirst().orElseThrow();
    }

    @Test
    void readsOneClientClusterLogsBesideTheSharedGameDir() throws IOException {
        Path game = root.resolve(".minecraft");
        log(game.resolve("logs"), "2026-12-01-1.log.gz", "shared.net", "10:00:00");
        Path cluster = Files.createDirectories(root.resolve("clusters").resolve("26.3 Fabric"));
        Files.writeString(cluster.resolve(".instance.json"), "{}");
        log(cluster.resolve("logs"), "2026-11-28-1.log.gz", "cluster.net", "10:00:00");
        Path stray = Files.createDirectories(root.resolve("clusters").resolve("not a cluster"));
        log(stray.resolve("logs"), "2026-11-29-1.log.gz", "stray.net", "10:00:00");

        LogDirs dirs = LogDirs.find(game, Optional.empty(), root.resolve("nowhere"));
        assertEquals(2, dirs.dirs().size());
        List<FileRecord> records = HistoryLoader.load(dirs, InstanceCache.load(game), TODAY, "iCJH");
        assertEquals(List.of("cluster.net", "shared.net"), hosts(records));
    }

    @Test
    void logsInTheWorkingDirectoryCountAndTheSameFileCountsOnce() throws IOException {
        Path game = root.resolve("game");
        Path work = root.resolve("work");
        log(game.resolve("logs"), "2026-12-01-1.log.gz", "a.net", "10:00:00");
        log(work.resolve("logs"), "2026-12-01-1.log.gz", "a.net", "10:00:00");
        log(work.resolve("logs"), "2026-12-02-1.log.gz", "b.net", "10:00:00");

        LogDirs dirs = LogDirs.find(game, Optional.empty(), work);
        List<FileRecord> records = HistoryLoader.load(dirs, InstanceCache.load(game), TODAY, "iCJH");
        assertEquals(List.of("a.net", "b.net"), hosts(records));
    }

    @Test
    void cacheKeepsSameNamedFilesFromDifferentFoldersApart() throws IOException {
        Path game = root.resolve("game");
        Path work = root.resolve("work");
        log(game.resolve("logs"), "2026-12-01-1.log.gz", "a.net", "10:00:00");
        log(work.resolve("logs"), "2026-12-01-1.log.gz", "b.net", "11:00:00");
        LogDirs dirs = LogDirs.find(game, Optional.empty(), work);
        HistoryLoader.load(dirs, InstanceCache.load(game), TODAY, "iCJH");
        List<FileRecord> cached = HistoryLoader.load(dirs, InstanceCache.load(game), TODAY, "iCJH");
        assertEquals(List.of("a.net", "b.net"), hosts(cached));
    }

    @Test
    void latestLogTheGameIsNotWritingIsAFinishedLogDatedByItsLastChange() throws IOException {
        Path game = root.resolve("game");
        Path other = root.resolve("other").resolve("logs");
        log(game.resolve("logs"), "latest.log", "now.net", "09:00:00");
        log(other, "latest.log", "earlier.net", "10:00:00");
        LocalDateTime written = LocalDateTime.of(2026, 11, 20, 23, 30);
        Files.setLastModifiedTime(other.resolve("latest.log"),
                FileTime.from(written.atZone(ZoneId.systemDefault()).toInstant()));

        Path active = game.resolve("logs").resolve("latest.log").toAbsolutePath();
        LogDirs dirs = LogDirs.find(game, Optional.of(active), other.getParent());
        List<FileRecord> records = HistoryLoader.load(dirs, InstanceCache.load(game), TODAY, "iCJH");
        FileRecord earlier = with(records, "earlier.net");
        assertFalse(earlier.latest());
        Session s = earlier.sessions().get(0);
        assertEquals(LocalDate.of(2026, 11, 20), s.start().toLocalDate());
        FileRecord now = with(records, "now.net");
        assertTrue(now.latest());
        assertEquals(TODAY, now.date());
    }

    @Test
    void activeLatestLogElsewhereMakesTheGameDirOneFinished() throws IOException {
        Path game = root.resolve("game");
        Path cwd = root.resolve("cwd");
        log(game.resolve("logs"), "latest.log", "old.net", "09:00:00");
        log(cwd.resolve("logs"), "latest.log", "live.net", "10:00:00");
        Path active = cwd.resolve("logs").resolve("latest.log").toAbsolutePath();
        LogDirs dirs = LogDirs.find(game, Optional.of(active), cwd);
        List<FileRecord> records = HistoryLoader.load(dirs, InstanceCache.load(game), TODAY, "iCJH");
        assertEquals(2, records.size());
        assertTrue(with(records, "live.net").latest());
        assertFalse(with(records, "old.net").latest());
    }

    @Test
    void dawnProfileAlsoReadsTheLogsFeatherLeftBehind() throws IOException {
        Path roaming = root.resolve("Roaming");
        Path shared = roaming.resolve(".minecraft");
        Files.createDirectories(shared.resolve("feather"));
        log(shared.resolve("logs"), "2026-07-01-1.log.gz", "feather.net", "10:00:00");
        Path profile = roaming.resolve(".dawn").resolve("profiles").resolve("feather-default--1-21-11-copy")
                .resolve(".minecraft");
        log(profile.resolve("logs"), "2026-11-30-1.log.gz", "dawn.net", "10:00:00");

        LogDirs dirs = LogDirs.find(profile, Optional.empty(), profile);
        List<FileRecord> records = HistoryLoader.load(dirs, InstanceCache.load(profile), TODAY, "iCJH");
        assertEquals(List.of("dawn.net", "feather.net"), hosts(records));
    }

    @Test
    void sharedMinecraftFolderWithoutFeatherIsNotDawnHistory() throws IOException {
        Path roaming = root.resolve("Roaming");
        Files.createDirectories(roaming.resolve(".minecraft").resolve("logs"));
        Path profile = Files.createDirectories(roaming.resolve(".dawn").resolve("profiles").resolve("p"));
        assertTrue(LogDirs.featherHistory(profile).isEmpty());
    }

    @Test
    void noOneClientClustersWithoutTheFolder() {
        assertTrue(LogDirs.oneClientClusters(root.resolve(".minecraft")).isEmpty());
    }

    @Test
    void activeLogIsFoundFromLog4jFileAppender() throws IOException, ReflectiveOperationException {
        Assumptions.assumeTrue(LogManager.getContext(false) instanceof LoggerContext, "log4j core is not present");
        LoggerContext context = (LoggerContext) LogManager.getContext(false);
        Configuration config = context.getConfiguration();
        Path latest = Files.createDirectories(root.resolve("logs")).resolve("latest.log");
        Object builder = FileAppender.newBuilder();
        builder = set(builder, String.class, "wrapped-test-latest", "setName", "withName");
        builder = set(builder, String.class, latest.toString(), "setFileName", "withFileName");
        builder = set(builder, Layout.class, PatternLayout.createDefaultLayout(), "setLayout", "withLayout");
        FileAppender appender = (FileAppender) builder.getClass().getMethod("build").invoke(builder);
        appender.start();
        config.addAppender(appender);
        try {
            assertEquals(Optional.of(latest.toAbsolutePath().normalize()), LogDirs.activeLog());
        } finally {
            config.getAppenders().remove(appender.getName());
            appender.stop();
        }
    }

    private static Object set(Object builder, Class<?> type, Object value, String... names)
            throws ReflectiveOperationException {
        for (String name : names) {
            try {
                return builder.getClass().getMethod(name, type).invoke(builder, value);
            } catch (NoSuchMethodException e) {
                continue;
            }
        }
        throw new NoSuchMethodException(String.join(" or ", names));
    }
}
