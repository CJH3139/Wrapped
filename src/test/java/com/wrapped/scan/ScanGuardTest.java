package com.wrapped.scan;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class ScanGuardTest {
    private static final Pattern LITERAL = Pattern.compile("\"([^\"\\\\]|\\\\.)*\"");

    private static final Pattern CHAR = Pattern.compile("'(\\\\.|[^'\\\\])'");

    private static Path root() {
        Path dir = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        while (dir != null && !Files.exists(dir.resolve("settings.gradle"))) {
            dir = dir.getParent();
        }
        assertTrue(dir != null, "settings.gradle not found");
        return dir;
    }

    private static List<Path> javaFiles(Path base) throws IOException {
        try (Stream<Path> walk = Files.walk(base)) {
            return walk.filter(p -> p.toString().endsWith(".java")).toList();
        }
    }

    private static List<Path> scanFiles() throws IOException {
        List<Path> files = javaFiles(root().resolve("src/main/java/com/wrapped/scan"));
        assertTrue(files.size() >= 3);
        return files;
    }

    private static final List<Pattern> DISK = List.of(
            Pattern.compile("java\\.nio\\.file\\.\\*"),
            Pattern.compile("java\\.nio\\.file\\." + "Files"),
            Pattern.compile("\\b" + "Files\\."),
            Pattern.compile("java\\.io\\." + "File\\b"),
            Pattern.compile("\\.to" + "File\\("),
            Pattern.compile("java\\.nio\\.channels"),
            Pattern.compile("new" + "InputStream"),
            Pattern.compile("new" + "BufferedReader"),
            Pattern.compile("File" + "Reader"),
            Pattern.compile("File" + "Writer"),
            Pattern.compile("File" + "OutputStream"),
            Pattern.compile("File" + "InputStream"),
            Pattern.compile("File" + "Channel"),
            Pattern.compile("RandomAccess" + "File"),
            Pattern.compile("new " + "File\\("));

    @Test
    void onlyScanFilesTouchesTheDisk() throws IOException {
        List<String> offenders = new ArrayList<>();
        for (Path file : scanFiles()) {
            if (file.getFileName().toString().equals("ScanFiles.java")) {
                continue;
            }
            String text = Files.readString(file);
            for (Pattern p : DISK) {
                if (p.matcher(text).find()) {
                    offenders.add(file.getFileName() + " matches " + p);
                }
            }
        }
        assertTrue(offenders.isEmpty(), offenders.toString());
    }

    @Test
    void guardPatternsCatchWildcardImportsAndOtherReaders() {
        for (String sample : List.of("import java.nio.file.*;", "Files.readString(p)", "new FileReader(x)",
                "p.toFile()", "import java.nio.channels.X;", "java.io.File f", "x.newBufferedReader(p)")) {
            assertTrue(DISK.stream().anyMatch(p -> p.matcher(sample).find()), sample);
        }
        for (String sample : List.of("import java.nio.file.Path;", "files.list(dir)", "ScanFiles.Entry", "java.io.Reader")) {
            assertTrue(DISK.stream().noneMatch(p -> p.matcher(sample).find()), sample);
        }
    }

    @Test
    void noBannedApisAnywhereInScanPackage() throws IOException {
        List<String> banned = List.of("Runtime." + "getRuntime", "Process" + "Builder", "java." + "net.", "java." + "sql.",
                "System.getenv" + "()", "Class." + "forName");
        List<String> offenders = new ArrayList<>();
        for (Path file : scanFiles()) {
            String text = Files.readString(file);
            for (String s : banned) {
                if (text.contains(s)) {
                    offenders.add(file.getFileName() + " has " + s);
                }
            }
        }
        assertTrue(offenders.isEmpty(), offenders.toString());
    }

    @Test
    void noSensitiveWordsInScanStringLiterals() throws IOException {
        List<String> banned = List.of("." + "db", "acc" + "ount", "au" + "th", "tok" + "en", "ses" + "sion", "cred" + "ential");
        List<String> offenders = new ArrayList<>();
        for (Path file : scanFiles()) {
            String text = Files.readString(file);
            assertTrue(!text.contains("\"\"\""), file + " has a text block");
            Matcher m = LITERAL.matcher(CHAR.matcher(text).replaceAll("' '"));
            while (m.find()) {
                String literal = m.group().toLowerCase(Locale.ROOT);
                for (String s : banned) {
                    if (literal.contains(s)) {
                        offenders.add(file.getFileName() + " " + m.group() + " has " + s);
                    }
                }
            }
        }
        assertTrue(offenders.isEmpty(), offenders.toString());
    }

    @Test
    void scanFilesTraceIsNeverAssignedInMainSources() throws IOException {
        Pattern assign = Pattern.compile("\\btrace\\s*=");
        List<String> offenders = new ArrayList<>();
        for (Path file : javaFiles(root().resolve("src/main/java"))) {
            String text = Files.readString(file);
            if (file.getFileName().toString().equals("ScanFiles.java")) {
                text = text.replace("volatile BiConsumer<String, Path> trace =", "");
            }
            if (assign.matcher(text).find()) {
                offenders.add(file.toString());
            }
        }
        assertTrue(offenders.isEmpty(), offenders.toString());
        assertTrue(assign.matcher("files.trace = (a, b) -> {};").find());
        assertTrue(assign.matcher("trace=x").find());
    }

    @Test
    void forbiddenFileNamesAppearNowhereInMainSources() throws IOException {
        List<String> banned = List.of("app" + ".db", "gdl_" + "conf", "launcher_" + "accounts", "launcher_msa_" + "credentials",
                "accounts" + ".json", "microsoft_" + "accounts");
        List<String> offenders = new ArrayList<>();
        for (Path file : javaFiles(root().resolve("src/main/java"))) {
            String text = Files.readString(file);
            for (String s : banned) {
                if (text.contains(s)) {
                    offenders.add(file + " has " + s);
                }
            }
        }
        assertTrue(offenders.isEmpty(), offenders.toString());
    }
}
