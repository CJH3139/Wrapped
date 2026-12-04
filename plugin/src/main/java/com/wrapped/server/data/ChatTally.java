package com.wrapped.server.data;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public record ChatTally(Map<String, Integer> byName, boolean recognised) {
    private static final Pattern VANILLA = Pattern.compile("^(?:\\[Not Secure\\] )?<([A-Za-z0-9_.]{1,16})> .*$");
    private static final int CANDIDATE_CHARS = 40;

    public static ChatTally of(List<String> rawMessages, Set<String> knownNames) {
        Set<String> known = new HashSet<>();
        for (String name : knownNames) {
            known.add(name.toLowerCase(Locale.ROOT));
        }
        Map<String, Integer> byName = new HashMap<>();
        int vanilla = 0;
        int other = 0;
        for (String message : rawMessages) {
            Matcher m = VANILLA.matcher(message);
            if (m.matches()) {
                vanilla++;
                byName.merge(m.group(1), 1, Integer::sum);
                continue;
            }
            String token = candidate(message);
            if (token != null && known.contains(token.toLowerCase(Locale.ROOT))) {
                other++;
            }
        }
        boolean recognised = vanilla > 0 && vanilla * 10 >= (vanilla + other) * 8;
        return new ChatTally(Map.copyOf(byName), recognised);
    }

    static String candidate(String message) {
        int limit = Math.min(message.length(), CANDIDATE_CHARS);
        int end = -1;
        for (int i = 0; i < limit; i++) {
            char c = message.charAt(i);
            if (c == '>' || c == ':' || c == '»') {
                end = i;
                break;
            }
        }
        if (end < 0) {
            return null;
        }
        String head = message.substring(0, end).strip();
        while (head.startsWith("[")) {
            int close = head.indexOf(']');
            if (close < 0) {
                break;
            }
            head = head.substring(close + 1).strip();
        }
        int space = head.lastIndexOf(' ');
        if (space >= 0) {
            head = head.substring(space + 1);
        }
        int from = 0;
        int to = head.length();
        while (from < to && !nameChar(head.charAt(from))) {
            from++;
        }
        while (to > from && !nameChar(head.charAt(to - 1))) {
            to--;
        }
        return from < to ? head.substring(from, to) : null;
    }

    private static boolean nameChar(char c) {
        return c == '_' || c == '.' || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9');
    }
}
