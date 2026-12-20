package com.wrapped.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ScanFilesTest {
    @TempDir
    Path tmp;

    private Env env(Env.Os os) {
        return new Env(os, tmp, Map.of(), tmp.resolve("game"), tmp, Optional.empty());
    }

    private ScanFiles files() {
        return new ScanFiles(env(Env.Os.LINUX));
    }

    @Test
    void listReturnsDirectChildrenOnly() throws IOException {
        Files.createDirectories(tmp.resolve("root/sub/deep"));
        Files.writeString(tmp.resolve("root/file.txt"), "abc");
        Files.writeString(tmp.resolve("root/sub/deep/x.txt"), "x");
        List<ScanFiles.Entry> entries = files().list(tmp.resolve("root"));
        Set<String> names = new HashSet<>();
        for (ScanFiles.Entry e : entries) {
            names.add(e.name());
            if (e.name().equals("sub")) {
                assertTrue(e.directory());
            } else {
                assertFalse(e.directory());
                assertEquals(3, e.size());
                assertFalse(e.offline());
                assertTrue(e.modified() > 0);
            }
        }
        assertEquals(Set.of("sub", "file.txt"), names);
    }

    @Test
    void listStopsAtCap() throws IOException {
        Files.createDirectories(tmp.resolve("many"));
        for (int i = 0; i < 12; i++) {
            Files.createFile(tmp.resolve("many/f" + i));
        }
        assertEquals(5, new ScanFiles(env(Env.Os.LINUX), 5).list(tmp.resolve("many")).size());
        assertEquals(12, files().list(tmp.resolve("many")).size());
    }

    @Test
    void listOfMissingFolderIsEmpty() {
        assertTrue(files().list(tmp.resolve("nope")).isEmpty());
        assertFalse(files().isDirectory(tmp.resolve("nope")));
    }

    @Test
    void listOfAFileIsEmpty() throws IOException {
        Files.writeString(tmp.resolve("f"), "x");
        assertTrue(files().list(tmp.resolve("f")).isEmpty());
    }

    @Test
    void readLogAcceptsLogNames() throws IOException {
        Path dir = Files.createDirectories(tmp.resolve("logs"));
        Files.writeString(dir.resolve("latest.log"), "one\ntwo\n");
        Files.writeString(dir.resolve("2026-01-01-1.log"), "three\n");
        List<String> lines = new ArrayList<>();
        assertTrue(files().readLog(dir.resolve("latest.log"), lines::add).isPresent());
        assertTrue(files().readLog(dir.resolve("2026-01-01-1.log"), lines::add).isPresent());
        assertEquals(List.of("one", "two", "three"), lines);
    }

    @Test
    void readLogRefusesOtherNames() throws IOException {
        Path dir = Files.createDirectories(tmp.resolve("logs"));
        List<String> lines = new ArrayList<>();
        for (String name : List.of("launcher_log.txt", "console.log", "debug.log", "2026-01-01-1.log.bak")) {
            Files.writeString(dir.resolve(name), "secret\n");
            assertEquals(Optional.empty(), files().readLog(dir.resolve(name), lines::add), name);
        }
        assertTrue(lines.isEmpty());
        assertFalse(files().isLogName("console.log"));
        assertTrue(files().isLogName("latest.log"));
        assertTrue(files().isLogName("2026-01-01-1.log.gz"));
    }

    @Test
    void pointerReadsAllowedNames() throws IOException {
        Files.writeString(tmp.resolve("multimc.cfg"), "[General]\nInstanceDir=D:/i\nProxyPass=x\n");
        Files.writeString(tmp.resolve("launcher_profiles.json"), "{\"profiles\":{\"a\":{\"gameDir\":\"G\"}}}");
        Files.writeString(tmp.resolve("root"), "\n  D:/root  \n");
        assertEquals(Map.of("InstanceDir", "D:/i"), files().pointerKeys(tmp.resolve("multimc.cfg"), Set.of("InstanceDir")));
        assertEquals(Map.of("profiles.*.gameDir", List.of("G")),
                files().pointerJson(tmp.resolve("launcher_profiles.json"), Set.of("profiles.*.gameDir")));
        assertEquals(Optional.of("D:/root"), files().pointerLine(tmp.resolve("root")));
    }

    @Test
    void pointerPropertiesReadsAllowedNameOnly() throws IOException {
        Files.writeString(tmp.resolve("legacy.properties"), "#Mon\nminecraft.gamedir=C\\:\\\\x\nother=secret\n");
        Files.writeString(tmp.resolve("notes.properties"), "minecraft.gamedir=C\\:\\\\x\n");
        assertEquals(Map.of("minecraft.gamedir", "C:\\x"),
                files().pointerProperties(tmp.resolve("legacy.properties"), Set.of("minecraft.gamedir")));
        assertTrue(files().pointerProperties(tmp.resolve("notes.properties"), Set.of("minecraft.gamedir")).isEmpty());
        assertTrue(files().pointerProperties(tmp.resolve("absent").resolve("legacy.properties"),
                Set.of("minecraft.gamedir")).isEmpty());
    }

    @Test
    void pointerRefusesNamesNotOnAllowlist() throws IOException {
        for (String name : List.of("other.cfg", "notes.json", "multimc.cfg.bak", "Root")) {
            Files.writeString(tmp.resolve(name), "InstanceDir=D:/i\n{\"a\":\"b\"}");
            assertTrue(files().pointerKeys(tmp.resolve(name), Set.of("InstanceDir")).isEmpty(), name);
            assertTrue(files().pointerJson(tmp.resolve(name), Set.of("a")).isEmpty(), name);
            assertTrue(files().pointerLine(tmp.resolve(name)).isEmpty(), name);
        }
    }

    @Test
    void pointerRefusesOversizeFile() throws IOException {
        Path file = tmp.resolve("multimc.cfg");
        try (RandomAccessFile raf = new RandomAccessFile(file.toFile(), "rw")) {
            raf.write("InstanceDir=D:/i\n".getBytes(StandardCharsets.UTF_8));
            raf.setLength(ScanFiles.MAX_POINTER + 1);
        }
        assertTrue(files().pointerKeys(file, Set.of("InstanceDir")).isEmpty());
        try (RandomAccessFile raf = new RandomAccessFile(file.toFile(), "rw")) {
            raf.setLength(ScanFiles.MAX_POINTER);
        }
        assertEquals(Map.of("InstanceDir", "D:/i"), files().pointerKeys(file, Set.of("InstanceDir")));
    }

    @Test
    void pointerOfMissingOrDirectoryIsEmpty() throws IOException {
        Files.createDirectories(tmp.resolve("root"));
        assertTrue(files().pointerLine(tmp.resolve("root")).isEmpty());
        assertTrue(files().pointerLine(tmp.resolve("settings.json")).isEmpty());
    }

    @Test
    void protectedMacFoldersAreInvisibleUntilAllowed() throws IOException {
        Files.createDirectories(tmp.resolve("Documents/MC/logs"));
        Files.writeString(tmp.resolve("Documents/MC/logs/latest.log"), "hi\n");
        Files.createDirectories(tmp.resolve("Other"));
        ScanFiles files = new ScanFiles(env(Env.Os.MAC));
        assertFalse(files.isDirectory(tmp.resolve("Documents")));
        assertTrue(files.list(tmp.resolve("Documents/MC")).isEmpty());
        assertEquals(Optional.empty(), files.readLog(tmp.resolve("Documents/MC/logs/latest.log"), l -> { }));
        assertTrue(files.isDirectory(tmp.resolve("Other")));
        Files.createDirectories(tmp.resolve("downloads/x"));
        Files.createDirectories(tmp.resolve("DESKTOP"));
        assertFalse(files.isDirectory(tmp.resolve("downloads")));
        assertTrue(files.list(tmp.resolve("downloads")).isEmpty());
        assertFalse(files.isDirectory(tmp.resolve("DESKTOP")));
        files.allowProtected(true);
        assertTrue(files.isDirectory(tmp.resolve("Documents")));
        assertEquals(1, files.list(tmp.resolve("Documents/MC")).size());
        assertTrue(files.readLog(tmp.resolve("Documents/MC/logs/latest.log"), l -> { }).isPresent());
    }

    @Test
    void limitedStreamStopsAtTheCap() throws IOException {
        byte[] data = new byte[100];
        try (java.io.InputStream in = ScanFiles.limited(new java.io.ByteArrayInputStream(data), 10)) {
            assertEquals(10, in.readAllBytes().length);
        }
        try (java.io.InputStream in = ScanFiles.limited(new java.io.ByteArrayInputStream(data), 10)) {
            int count = 0;
            while (in.read() >= 0) {
                count++;
            }
            assertEquals(10, count);
        }
    }

    @Test
    void offlinePointerAndUserCacheFilesReadAsAbsent() throws IOException {
        java.util.UUID id = java.util.UUID.fromString("00000000-0000-0000-0000-000000000001");
        Files.writeString(tmp.resolve("multimc.cfg"), "InstanceDir=D:/i\n");
        Files.writeString(tmp.resolve("launcher_profiles.json"), "{\"profiles\":{\"a\":{\"gameDir\":\"G\"}}}");
        Files.writeString(tmp.resolve("legacy.properties"), "minecraft.gamedir=G\n");
        Files.writeString(tmp.resolve("root"), "D:/root\n");
        Files.writeString(tmp.resolve("usercache.json"), "[{\"name\":\"OldName\",\"uuid\":\"" + id + "\"}]");
        assertEquals(Set.of("OldName"), files().userCacheNames(tmp, id));
        List<Path> checked = new ArrayList<>();
        ScanFiles offline = new ScanFiles(env(Env.Os.WINDOWS), ScanFiles.LIST_CAP, path -> {
            checked.add(path);
            return true;
        });
        assertTrue(offline.pointerKeys(tmp.resolve("multimc.cfg"), Set.of("InstanceDir")).isEmpty());
        assertTrue(offline.pointerJson(tmp.resolve("launcher_profiles.json"), Set.of("profiles.*.gameDir")).isEmpty());
        assertTrue(offline.pointerProperties(tmp.resolve("legacy.properties"), Set.of("minecraft.gamedir")).isEmpty());
        assertEquals(Optional.empty(), offline.pointerLine(tmp.resolve("root")));
        assertEquals(Set.of(), offline.userCacheNames(tmp, id));
        assertEquals(List.of(tmp.resolve("multimc.cfg"), tmp.resolve("launcher_profiles.json"),
                tmp.resolve("legacy.properties"), tmp.resolve("root"), tmp.resolve("usercache.json")), checked);
    }

    @Test
    void unusedPointerNamesAreNotAllowed() {
        assertFalse(ScanFiles.POINTER_NAMES.contains("instance.cfg"));
        assertFalse(ScanFiles.POINTER_NAMES.contains("installedPacks"));
    }

    @Test
    void protectedFoldersAreOnlyHiddenOnMac() throws IOException {
        Files.createDirectories(tmp.resolve("Documents"));
        assertTrue(files().isDirectory(tmp.resolve("Documents")));
    }
}
