package com.wrapped.scan;

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public final class PointerReader {
    private static final int MAX_LINE = 4096;

    private PointerReader() {
    }

    public static Map<String, List<String>> json(Reader in, Set<String> paths) throws IOException {
        Map<String, List<String>> found = new LinkedHashMap<>();
        List<String[]> patterns = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (String path : paths) {
            patterns.add(path.split("\\.", -1));
            names.add(path);
        }
        try (JsonReader reader = new JsonReader(in)) {
            walk(reader, new ArrayList<>(), patterns, names, found);
        } catch (IOException | RuntimeException e) {
            return found;
        }
        return found;
    }

    private static void walk(JsonReader reader, List<String> path, List<String[]> patterns, List<String> names,
            Map<String, List<String>> found) throws IOException {
        JsonToken token = reader.peek();
        if (token == JsonToken.STRING) {
            String value = reader.nextString();
            for (int i = 0; i < patterns.size(); i++) {
                if (patterns.get(i).length == path.size() && prefixMatches(patterns.get(i), path)) {
                    found.computeIfAbsent(names.get(i), k -> new ArrayList<>()).add(value);
                }
            }
            return;
        }
        boolean object = token == JsonToken.BEGIN_OBJECT;
        if ((!object && token != JsonToken.BEGIN_ARRAY) || !anyDeeper(patterns, path)) {
            reader.skipValue();
            return;
        }
        if (object) {
            reader.beginObject();
            while (reader.hasNext()) {
                path.add(reader.nextName());
                walk(reader, path, patterns, names, found);
                path.remove(path.size() - 1);
            }
            reader.endObject();
        } else {
            reader.beginArray();
            int index = 0;
            while (reader.hasNext()) {
                path.add(Integer.toString(index++));
                walk(reader, path, patterns, names, found);
                path.remove(path.size() - 1);
            }
            reader.endArray();
        }
    }

    private static boolean anyDeeper(List<String[]> patterns, List<String> path) {
        for (String[] pattern : patterns) {
            if (pattern.length > path.size() && prefixMatches(pattern, path)) {
                return true;
            }
        }
        return false;
    }

    private static boolean prefixMatches(String[] pattern, List<String> path) {
        for (int i = 0; i < path.size(); i++) {
            if (!pattern[i].equals("*") && !pattern[i].equals(path.get(i))) {
                return false;
            }
        }
        return true;
    }

    public static Map<String, String> keyValue(Reader in, Set<String> keys) throws IOException {
        Map<String, String> found = new LinkedHashMap<>();
        BufferedReader reader = new BufferedReader(in);
        String line;
        while ((line = reader.readLine()) != null) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("[") || trimmed.startsWith("#") || trimmed.startsWith(";")) {
                continue;
            }
            int eq = trimmed.indexOf('=');
            if (eq < 0) {
                continue;
            }
            String key = trimmed.substring(0, eq).trim();
            if (!keys.contains(key)) {
                continue;
            }
            String value = trimmed.substring(eq + 1).trim();
            if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
                value = value.substring(1, value.length() - 1);
            }
            found.put(key, unescape(value));
        }
        return found;
    }

    public static Map<String, String> properties(Reader in, Set<String> keys) throws IOException {
        Map<String, String> found = new LinkedHashMap<>();
        BufferedReader reader = new BufferedReader(in);
        StringBuilder logical = new StringBuilder();
        boolean continuing = false;
        boolean overflow = false;
        String line;
        while ((line = reader.readLine()) != null) {
            String text = stripLeading(line);
            if (!continuing && (text.isEmpty() || text.charAt(0) == '#' || text.charAt(0) == '!')) {
                continue;
            }
            int slashes = 0;
            for (int i = text.length() - 1; i >= 0 && text.charAt(i) == '\\'; i--) {
                slashes++;
            }
            boolean more = slashes % 2 == 1;
            String piece = more ? text.substring(0, text.length() - 1) : text;
            if (logical.length() + piece.length() > MAX_LINE * 2) {
                overflow = true;
            } else if (!overflow) {
                logical.append(piece);
            }
            continuing = more;
            if (more) {
                continue;
            }
            if (!overflow) {
                property(logical.toString(), keys, found);
            }
            logical.setLength(0);
            overflow = false;
        }
        if (continuing && !overflow) {
            property(logical.toString(), keys, found);
        }
        return found;
    }

    private static String stripLeading(String text) {
        int start = 0;
        while (start < text.length() && (text.charAt(start) == ' ' || text.charAt(start) == '\t'
                || text.charAt(start) == '\f')) {
            start++;
        }
        return text.substring(start);
    }

    private static void property(String logical, Set<String> keys, Map<String, String> found) {
        int i = 0;
        StringBuilder key = new StringBuilder();
        while (i < logical.length()) {
            char c = logical.charAt(i);
            if (c == '\\' && i + 1 < logical.length()) {
                key.append(c).append(logical.charAt(i + 1));
                i += 2;
                continue;
            }
            if (c == '=' || c == ':' || c == ' ' || c == '\t' || c == '\f') {
                break;
            }
            key.append(c);
            i++;
        }
        String name = propertyUnescape(key.toString());
        if (!keys.contains(name)) {
            return;
        }
        while (i < logical.length() && (logical.charAt(i) == ' ' || logical.charAt(i) == '\t' || logical.charAt(i) == '\f')) {
            i++;
        }
        if (i < logical.length() && (logical.charAt(i) == '=' || logical.charAt(i) == ':')) {
            i++;
        }
        while (i < logical.length() && (logical.charAt(i) == ' ' || logical.charAt(i) == '\t' || logical.charAt(i) == '\f')) {
            i++;
        }
        found.put(name, propertyUnescape(logical.substring(i)));
    }

    private static String propertyUnescape(String value) {
        if (value.indexOf('\\') < 0) {
            return value;
        }
        StringBuilder out = new StringBuilder(value.length());
        int i = 0;
        while (i < value.length()) {
            char c = value.charAt(i);
            if (c != '\\') {
                out.append(c);
                i++;
                continue;
            }
            if (i + 1 >= value.length()) {
                i++;
                continue;
            }
            char next = value.charAt(i + 1);
            switch (next) {
                case 't' -> out.append('\t');
                case 'n' -> out.append('\n');
                case 'r' -> out.append('\r');
                case 'f' -> out.append('\f');
                case 'u' -> {
                    int end = i + 2;
                    int code = 0;
                    while (end < value.length() && end < i + 6 && Character.digit(value.charAt(end), 16) >= 0) {
                        code = code * 16 + Character.digit(value.charAt(end), 16);
                        end++;
                    }
                    if (end == i + 6) {
                        out.append((char) code);
                        i = end;
                        continue;
                    }
                    out.append('u');
                }
                default -> out.append(next);
            }
            i += 2;
        }
        return out.toString();
    }

    private static String unescape(String value) {
        if (value.indexOf('\\') < 0) {
            return value;
        }
        StringBuilder out = new StringBuilder(value.length());
        int i = 0;
        while (i < value.length()) {
            char c = value.charAt(i);
            if (c != '\\' || i + 1 >= value.length()) {
                out.append(c);
                i++;
                continue;
            }
            char next = value.charAt(i + 1);
            if (next == '\\' || next == '"') {
                out.append(next);
                i += 2;
            } else if (next == 'x') {
                int end = i + 2;
                int code = 0;
                while (end < value.length() && end < i + 6 && Character.digit(value.charAt(end), 16) >= 0) {
                    code = code * 16 + Character.digit(value.charAt(end), 16);
                    end++;
                }
                if (end == i + 2) {
                    out.append(c);
                    i++;
                } else {
                    out.append((char) code);
                    i = end;
                }
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    public static Optional<String> line(Reader in) throws IOException {
        BufferedReader reader = new BufferedReader(in);
        String line;
        while ((line = reader.readLine()) != null) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty()) {
                return Optional.of(trimmed.length() > MAX_LINE ? trimmed.substring(0, MAX_LINE) : trimmed);
            }
        }
        return Optional.empty();
    }
}
