package com.wrapped.server.data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ServerLogParser {
    private static final Pattern ANSI = Pattern.compile("\u001b\\[[0-9;]*m");
    private static final Pattern COLOR = Pattern.compile("\u00a7.");
    private static final Pattern PREFIX = Pattern.compile("^\\[(\\d\\d):(\\d\\d):(\\d\\d)(?: [A-Z]+\\]|\\] \\[[^\\]]+\\]): ");
    private static final String NAME = "([A-Za-z0-9_.]{1,16})";
    private static final Pattern LOGIN = Pattern.compile("^" + NAME + "\\[/[^\\]]*\\] logged in with entity id .*");
    private static final Pattern UUID_LINE = Pattern.compile("^UUID of player " + NAME + " is ([0-9a-fA-F-]{36})$");
    private static final Pattern LOGOUT = Pattern.compile("^" + NAME + " lost connection: .*");
    private static final Pattern JOIN = Pattern.compile("^" + NAME + " joined the game$");
    private static final Pattern LEAVE = Pattern.compile("^" + NAME + " left the game$");
    private static final Pattern CHAT = Pattern.compile("^(?:\\[Not Secure\\] )?<" + NAME + "> (.*)$");
    private static final Pattern FILE_DATE = Pattern.compile("^(\\d{4})-(\\d\\d)-(\\d\\d)-\\d+\\.log(?:\\.gz)?$");

    private static final int ROLLOVER_SECONDS = 12 * 3600;

    private ServerLogParser() {
    }

    public record Parsed(List<LogLine> lines, List<String> others) {
    }

    public static List<LogLine> parse(LocalDate fileDate, List<String> lines) {
        return parseAll(fileDate, lines).lines();
    }

    public static List<String> otherMessages(List<String> lines) {
        return parseAll(LocalDate.MIN, lines).others();
    }

    public static Parsed parseAll(LocalDate fileDate, List<String> lines) {
        List<LogLine> out = new ArrayList<>();
        List<String> others = new ArrayList<>();
        LocalDate date = fileDate;
        LocalTime last = null;
        for (String raw : lines) {
            String line = clean(raw);
            Matcher prefix = PREFIX.matcher(line);
            if (!prefix.find()) {
                continue;
            }
            LocalTime time;
            try {
                time = LocalTime.of(Integer.parseInt(prefix.group(1)), Integer.parseInt(prefix.group(2)), Integer.parseInt(prefix.group(3)));
            } catch (RuntimeException e) {
                continue;
            }
            if (last != null && last.toSecondOfDay() - time.toSecondOfDay() > ROLLOVER_SECONDS) {
                date = date.plusDays(1);
            }
            last = time;
            String body = line.substring(prefix.end()).stripTrailing();
            LogLine parsed = parseBody(LocalDateTime.of(date, time), body);
            if (parsed != null) {
                out.add(parsed);
            } else {
                others.add(body);
            }
        }
        return new Parsed(out, others);
    }

    public static boolean isLogLine(String raw) {
        return PREFIX.matcher(clean(raw)).find();
    }

    private static String clean(String raw) {
        return COLOR.matcher(ANSI.matcher(raw).replaceAll("")).replaceAll("");
    }

    public static Optional<LocalDate> fileDate(String fileName) {
        Matcher m = FILE_DATE.matcher(fileName);
        if (!m.matches()) {
            return Optional.empty();
        }
        try {
            return Optional.of(LocalDate.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3))));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    private static LogLine parseBody(LocalDateTime time, String body) {
        Matcher m = CHAT.matcher(body);
        if (m.matches()) {
            return new LogLine(time, LogLine.Kind.CHAT, m.group(1), null, m.group(2));
        }
        m = LOGIN.matcher(body);
        if (m.matches()) {
            return new LogLine(time, LogLine.Kind.LOGIN, m.group(1), null, null);
        }
        m = UUID_LINE.matcher(body);
        if (m.matches()) {
            try {
                return new LogLine(time, LogLine.Kind.UUID, m.group(1), UUID.fromString(m.group(2)), null);
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
        m = LOGOUT.matcher(body);
        if (m.matches()) {
            return new LogLine(time, LogLine.Kind.LOGOUT, m.group(1), null, null);
        }
        m = JOIN.matcher(body);
        if (m.matches()) {
            return new LogLine(time, LogLine.Kind.JOIN, m.group(1), null, null);
        }
        m = LEAVE.matcher(body);
        if (m.matches()) {
            return new LogLine(time, LogLine.Kind.LEAVE, m.group(1), null, null);
        }
        if (body.startsWith("Starting minecraft server version")) {
            return new LogLine(time, LogLine.Kind.START, null, null, null);
        }
        if (body.equals("Stopping server")) {
            return new LogLine(time, LogLine.Kind.STOP, null, null, null);
        }
        return null;
    }
}
