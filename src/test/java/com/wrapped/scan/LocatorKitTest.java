package com.wrapped.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LocatorKitTest {
    private static final Locator OWNER = new Locator() {
        @Override
        public String name() {
            return "Test";
        }

        @Override
        public List<Path> defaultRoots(Env env) {
            return List.of();
        }

        @Override
        public List<Source> find(Env env, ScanFiles files) {
            return List.of();
        }
    };

    private static ScanFiles files(Path home) {
        return new ScanFiles(new Env(Env.Os.LINUX, home, Map.of(), home, home, Optional.empty()));
    }

    @Test
    void folderRejectsGarbage(@TempDir Path dir) {
        assertTrue(LocatorKit.folder("", dir).isEmpty());
        assertTrue(LocatorKit.folder("   ", dir).isEmpty());
        assertTrue(LocatorKit.folder("\u0000", dir).isEmpty());
        assertTrue(LocatorKit.folder(null, dir).isEmpty());
    }

    @Test
    void folderRejectsNetworkPaths(@TempDir Path dir) {
        for (String value : java.util.List.of("\\\\nas\\share", "//nas/share", "  //nas/share  ", "\\/nas", "/\\nas",
                "\\\\?\\C:\\x", "//")) {
            assertTrue(LocatorKit.folder(value, dir).isEmpty(), value);
        }
        assertTrue(LocatorKit.folder(dir.toString(), dir).isPresent());
    }

    @Test
    void folderRejectsInvalidSyntaxOnWindows(@TempDir Path dir) {
        Assumptions.assumeTrue(File.separatorChar == '\\');
        assertTrue(LocatorKit.folder("::::", dir).isEmpty());
    }

    @Test
    void folderLeavesExistenceToTheCaller(@TempDir Path dir) {
        Tree.at(dir).file("a.txt", "x");
        Optional<Path> file = LocatorKit.folder(dir.resolve("a.txt").toString(), dir);
        assertTrue(file.isPresent());
        assertFalse(files(dir).isDirectory(file.get()));
    }

    @Test
    void folderResolvesRelative(@TempDir Path dir) {
        String value = " a" + File.separator + ".." + File.separator + "b" + File.separator + "c ";
        assertEquals(Optional.of(dir.resolve("b").resolve("c")), LocatorKit.folder(value, dir));
    }

    @Test
    void minecraftShapedFindsRootAndVersionLogs(@TempDir Path dir) {
        Tree.at(dir).dir("root/logs").dir("root/versions/1.20/logs").dir("root/versions/1.21/logs")
                .dir("root/versions/none").file("root/versions/note.txt", "x");
        Path root = dir.resolve("root");
        List<Source> sources = LocatorKit.minecraftShaped(OWNER, root, files(dir));
        assertEquals(3, sources.size());
        assertEquals(root.resolve("logs"), sources.get(0).logDir());
        assertEquals(Optional.of(root), sources.get(0).gameDir());
        assertEquals(root.resolve("versions").resolve("1.20").resolve("logs"), sources.get(1).logDir());
        assertEquals(Optional.of(root.resolve("versions").resolve("1.21")), sources.get(2).gameDir());
        assertEquals("Test", sources.get(0).launcher());
        assertFalse(sources.get(0).bestEffort());
    }

    @Test
    void gameDirNeedsLogs(@TempDir Path dir) {
        Tree.at(dir).dir("with/logs").dir("without");
        assertEquals(1, LocatorKit.gameDir(OWNER, dir.resolve("with"), "w", files(dir)).size());
        assertTrue(LocatorKit.gameDir(OWNER, dir.resolve("without"), "w", files(dir)).isEmpty());
    }

    @Test
    void childDirsListsOnlyDirectoriesSorted(@TempDir Path dir) {
        Tree.at(dir).dir("b").dir("a").file("f.txt", "x");
        assertEquals(List.of(dir.resolve("a"), dir.resolve("b")), LocatorKit.childDirs(dir, files(dir)));
    }
}
