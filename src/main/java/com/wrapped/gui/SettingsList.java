package com.wrapped.gui;

import com.wrapped.scan.ScanView;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;

final class SettingsList {
    static final String BEST_EFFORT = " (best effort)";
    static final String ADD_FOLDER = "Add folder";
    static final String PASTE_FOLDER = "Paste folder path";
    static final String PASTE_FIRST = "Copy a folder path first, then click here.";
    static final String PICKER_FAILED = "Could not open the folder picker.";
    static final String FORGOTTEN = "Scanned history forgotten.";
    static final String SCANNING = "Scanning...";
    static final String TURN_ON_FIRST = "Turn on Include other instances first.";
    static final String FAILED = "Something went wrong. See the game log.";
    static final String ADDED = "Added.";
    static final String ADDED_OFF = "Added. Turn on Include other instances to read it.";
    static final String NO_LOGS = "No Minecraft logs in that folder.";

    record Line(boolean header, String text, ScanView.Row row) {
    }

    private SettingsList() {
    }

    static List<Line> lines(List<ScanView.Row> rows) {
        Map<String, List<ScanView.Row>> byLauncher = new LinkedHashMap<>();
        Map<String, Boolean> bestEffort = new LinkedHashMap<>();
        for (ScanView.Row row : rows) {
            byLauncher.computeIfAbsent(row.launcher(), k -> new ArrayList<>()).add(row);
            bestEffort.merge(row.launcher(), row.bestEffort(), Boolean::logicalOr);
        }
        List<Line> out = new ArrayList<>();
        byLauncher.forEach((launcher, group) -> {
            out.add(new Line(true, bestEffort.get(launcher) ? launcher + BEST_EFFORT : launcher, null));
            for (ScanView.Row row : group) {
                out.add(new Line(false, box(row) + " " + row.label(), row));
            }
        });
        return List.copyOf(out);
    }

    static String box(ScanView.Row row) {
        return row.on() ? "[x]" : "[ ]";
    }

    static String detail(ScanView.Row row) {
        String count = row.logs() + (row.logs() == 1 ? " log" : " logs");
        String suffix = switch (row.state()) {
            case DECLINED -> "(you said no)";
            case IN_TOTAL -> "in Total";
            case THIS_INSTANCE -> "this instance";
            case NORMAL -> "";
        };
        return suffix.isEmpty() ? count : count + "  " + suffix;
    }

    static String addLabel(boolean canPick) {
        return canPick ? ADD_FOLDER : PASTE_FOLDER;
    }

    static Optional<String> pastedPath(String clipboard) {
        if (clipboard == null) {
            return Optional.empty();
        }
        String text = clipboard.trim();
        if (text.length() >= 2 && text.startsWith("\"") && text.endsWith("\"")) {
            text = text.substring(1, text.length() - 1);
        }
        if (text.isEmpty() || text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0) {
            return Optional.empty();
        }
        try {
            return Path.of(text).isAbsolute() ? Optional.of(text) : Optional.empty();
        } catch (InvalidPathException e) {
            return Optional.empty();
        }
    }

    static String addedMessage(ScanUi.Added added) {
        return switch (added) {
            case ADDED -> ADDED;
            case ADDED_OFF -> ADDED_OFF;
            case NO_LOGS -> NO_LOGS;
        };
    }

    static String scanAgainMessage(boolean on) {
        return on ? SCANNING : TURN_ON_FIRST;
    }

    static boolean clickable(ScanView.Row row) {
        return row.state() == ScanView.State.NORMAL || row.state() == ScanView.State.DECLINED;
    }

    static int maxScroll(int lineCount, int visibleLines) {
        return Math.max(0, lineCount - Math.max(0, visibleLines));
    }

    static int clampScroll(int scroll, int lineCount, int visibleLines) {
        return Math.max(0, Math.min(scroll, maxScroll(lineCount, visibleLines)));
    }

    static int scrolled(int scroll, double amount, int lineCount, int visibleLines) {
        int step = amount > 0 ? -1 : amount < 0 ? 1 : 0;
        return clampScroll(scroll + step, lineCount, visibleLines);
    }

    static OptionalInt lineAt(double y, int top, int lineHeight, int scroll, int visibleLines) {
        if (lineHeight <= 0 || visibleLines <= 0 || y < top || y >= top + (double) visibleLines * lineHeight) {
            return OptionalInt.empty();
        }
        return OptionalInt.of(scroll + (int) ((y - top) / lineHeight));
    }
}
