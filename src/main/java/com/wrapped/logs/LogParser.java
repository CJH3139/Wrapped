package com.wrapped.logs;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class LogParser {
    private static final Pattern CONNECT = Pattern.compile("^Connecting to ([^,\\s]+), (\\d+)\\s*$");
    private static final Pattern JOIN = Pattern.compile("^(\\S+)\\[local:[^\\]]*\\] logged in with entity id");
    private static final String CONNECTING = "Connecting to ";
    private static final String JOINED = "logged in with entity id";
    private static final String SETTING_USER = "Setting user: ";
    private static final String CHAT = "[CHAT] ";
    private static final String LOST = " lost connection:";
    private static final String DISCONNECTED = "Client disconnected with reason:";
    public static final String MOD_LEFT = "Wrapped: left the server";

    private LogParser() {
    }

    public static final class Lines {
        private final Prefix prefix = new Prefix();
        private int lastSecond = -1;
        private int firstSecond = -1;

        public LogEvent accept(String line) {
            if (!prefix.read(line)) {
                return null;
            }
            int seconds = prefix.seconds;
            if (firstSecond < 0) {
                firstSecond = seconds;
            }
            lastSecond = seconds;
            if (prefix.redirected(line)) {
                return null;
            }
            String thread = line.substring(prefix.threadStart, prefix.threadEnd);
            String msg = line.substring(prefix.messageStart);
            return event(LocalTime.ofSecondOfDay(seconds), thread, msg);
        }

        public Optional<LocalTime> firstTime() {
            return firstSecond < 0 ? Optional.empty() : Optional.of(LocalTime.ofSecondOfDay(firstSecond));
        }

        public Optional<LocalTime> lastTime() {
            return lastSecond < 0 ? Optional.empty() : Optional.of(LocalTime.ofSecondOfDay(lastSecond));
        }
    }

    public static List<LogEvent> parse(List<String> lines) {
        Lines parser = new Lines();
        List<LogEvent> events = new ArrayList<>();
        for (String line : lines) {
            LogEvent event = parser.accept(line);
            if (event != null) {
                events.add(event);
            }
        }
        return events;
    }

    public static Optional<LocalTime> lastTime(List<String> lines) {
        Prefix prefix = new Prefix();
        for (int i = lines.size() - 1; i >= 0; i--) {
            if (prefix.read(lines.get(i))) {
                return Optional.of(LocalTime.ofSecondOfDay(prefix.seconds));
            }
        }
        return Optional.empty();
    }

    private static final class Prefix {
        private static final int DATE_MAX = 16;
        private static final String[] LEVELS = {"INFO", "WARN", "ERROR", "DEBUG", "FATAL", "TRACE"};

        int seconds;
        int threadStart;
        int threadEnd;
        int loggerStart;
        int loggerEnd;
        int messageStart;

        boolean read(String line) {
            int n = line.length();
            if (n < 16 || line.charAt(0) != '[') {
                return false;
            }
            int at = 1;
            if (line.charAt(3) != ':' || line.charAt(6) != ':') {
                at = timeAfterDate(line);
                if (at < 0 || at + 8 >= n || line.charAt(at + 2) != ':' || line.charAt(at + 5) != ':') {
                    return false;
                }
            }
            int h = twoDigits(line, at);
            int m = twoDigits(line, at + 3);
            int s = twoDigits(line, at + 6);
            if (h < 0 || m < 0 || s < 0) {
                return false;
            }
            int end = at + 8;
            if (line.charAt(end) == '.') {
                if (end + 4 >= n || !digit(line.charAt(end + 1)) || !digit(line.charAt(end + 2))
                        || !digit(line.charAt(end + 3))) {
                    return false;
                }
                end += 4;
            }
            if (end + 2 >= n || line.charAt(end) != ']' || line.charAt(end + 1) != ' ' || line.charAt(end + 2) != '[') {
                return false;
            }
            int start = end + 3;
            int close = line.indexOf(']', start);
            if (close <= start || close + 2 >= n) {
                return false;
            }
            int message;
            int logger = close;
            int loggerClose = close;
            if (line.charAt(close + 1) == ':' && line.charAt(close + 2) == ' ') {
                message = close + 3;
            } else if (line.charAt(close + 1) == ' ' && line.charAt(close + 2) == '[') {
                logger = close + 3;
                loggerClose = line.indexOf(']', logger);
                if (loggerClose < 0 || loggerClose + 2 >= n || line.charAt(loggerClose + 1) != ':'
                        || line.charAt(loggerClose + 2) != ' ' || !leveled(line, start, close) || opens(line, start, close)
                        || opens(line, logger, loggerClose)) {
                    return false;
                }
                message = loggerClose + 3;
            } else {
                return false;
            }
            seconds = Math.min(h, 23) * 3600 + Math.min(m, 59) * 60 + Math.min(s, 59);
            threadStart = start;
            threadEnd = close;
            loggerStart = logger;
            loggerEnd = loggerClose;
            messageStart = message;
            return true;
        }

        boolean redirected(String line) {
            int length = loggerEnd - loggerStart;
            if (length < 6 || (length > 6 && line.charAt(loggerStart + 6) != '/')) {
                return false;
            }
            return line.startsWith("STDOUT", loggerStart) || line.startsWith("STDERR", loggerStart);
        }

        private static int timeAfterDate(String line) {
            int limit = Math.min(line.length(), DATE_MAX + 2);
            for (int i = 1; i < limit; i++) {
                char c = line.charAt(i);
                if (c == ' ') {
                    return i > 1 ? i + 1 : -1;
                }
                if (c == ']' || c == '[') {
                    return -1;
                }
            }
            return -1;
        }

        private static boolean leveled(String line, int from, int to) {
            int slash = line.lastIndexOf('/', to - 1);
            if (slash < from) {
                return false;
            }
            int length = to - slash - 1;
            for (String level : LEVELS) {
                if (length == level.length() && line.startsWith(level, slash + 1)) {
                    return true;
                }
            }
            return false;
        }

        private static boolean opens(String line, int from, int to) {
            for (int i = from; i < to; i++) {
                if (line.charAt(i) == '[') {
                    return true;
                }
            }
            return false;
        }
    }

    private static boolean digit(char c) {
        return c >= '0' && c <= '9';
    }

    private static int twoDigits(String line, int at) {
        char a = line.charAt(at);
        char b = line.charAt(at + 1);
        if (!digit(a) || !digit(b)) {
            return -1;
        }
        return (a - '0') * 10 + (b - '0');
    }

    private static LogEvent event(LocalTime time, String thread, String msg) {
        if (msg.startsWith(SETTING_USER)) {
            return new LogEvent.UserSet(time, msg.substring(SETTING_USER.length()).trim());
        }
        if (msg.startsWith(CONNECTING)) {
            Matcher connect = CONNECT.matcher(msg);
            if (connect.matches()) {
                try {
                    return new LogEvent.ServerConnect(time, connect.group(1), Integer.parseInt(connect.group(2)));
                } catch (NumberFormatException ignored) {
                    return null;
                }
            }
        }
        if (msg.contains(JOINED)) {
            Matcher join = JOIN.matcher(msg);
            if (join.find()) {
                return new LogEvent.WorldJoin(time, join.group(1));
            }
        }
        if (msg.startsWith(DISCONNECTED)) {
            return new LogEvent.Leave(time, TransferReasons.ALL.contains(msg.substring(DISCONNECTED.length()).trim()));
        }
        if (msg.equals(MOD_LEFT)) {
            return new LogEvent.Leave(time);
        }
        if (msg.startsWith("Stopping singleplayer server")) {
            return new LogEvent.Leave(time);
        }
        if (thread.startsWith("Server thread") && lostConnection(msg)) {
            return new LogEvent.Leave(time, false, msg.substring(0, msg.indexOf(LOST)));
        }
        if (thread.startsWith("Server Connector") && msg.startsWith("Couldn't connect to server")) {
            return new LogEvent.Leave(time);
        }
        int chat = msg.indexOf(CHAT);
        if (chat >= 0) {
            return new LogEvent.Chat(time, msg.substring(chat + CHAT.length()));
        }
        if (msg.startsWith("Stopping!")) {
            return new LogEvent.GameStop(time);
        }
        return null;
    }

    private static boolean lostConnection(String msg) {
        int at = msg.indexOf(LOST);
        if (at <= 0) {
            return false;
        }
        for (int i = 0; i < at; i++) {
            if (Character.isWhitespace(msg.charAt(i))) {
                return false;
            }
        }
        return true;
    }
}
