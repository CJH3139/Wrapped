package com.wrapped.gui;

import com.wrapped.compat.Compat;
import com.wrapped.compat.CompatScreen;
import com.wrapped.compat.Gfx;
import com.wrapped.compat.UiSound;
import com.wrapped.scan.ScanView;
import com.wrapped.store.Settings;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

public final class SettingsScreen extends CompatScreen {
    static final String TITLE = "Settings";
    static final String INCLUDE = "Include other instances";
    static final String HIDE_WORD = "Hide top chat word";
    static final String REDUCE_MOTION = "Reduce motion";
    static final String SCAN_AGAIN = "Scan again";
    static final String FORGET = "Forget scanned history";
    static final String FORGET_CONFIRM = "Click again to forget";
    static final String DONE = "Done";
    static final String SANDBOX = "Other instances can't be read inside the Modrinth sandbox. Add a folder instead.";
    private static final String ON = "ON";
    private static final String OFF = "OFF";
    private static final int MAX_W = 300;
    private static final int PAD = 8;
    private static final int ROW_H = 14;
    private static final int LINE_H = 11;
    private static final int GAP = 4;
    private static final int TOGGLE_W = 40;
    private static final int DONE_W = 60;
    private static final int INDENT = 6;
    private static final int BAR_W = 2;
    private static final int MIN_LINES = 3;
    private static final int LOCKED = 0xFF707070;
    private static final int HOVER = 0x40FFFFFF;
    private static final int BAR = 0xFF707070;

    private record Layout(int x, int y, int w, int h, int titleY, Rect master, int noteY, int note, Rect list,
            int visible, Rect add, Rect again, Rect forget, Rect hide, Rect motion, int infoY, Rect done) {
    }

    private final CompatScreen parent;
    private final ScanUi scan;
    private final Path gameDir;
    private Settings settings = new Settings(false, false);
    private int scroll;
    private boolean confirmForget;
    private boolean picking;
    private volatile String message;
    private int seenFailures;
    private List<ScanView.Row> shownRows;
    private List<SettingsList.Line> lines = List.of();

    public SettingsScreen(CompatScreen parent, ScanUi scan, Path gameDir) {
        super(TITLE);
        this.parent = parent;
        this.scan = scan;
        this.gameDir = gameDir;
    }

    @Override
    protected void init() {
        settings = Settings.load(gameDir);
        seenFailures = scan.failures();
    }

    private List<SettingsList.Line> lines() {
        List<ScanView.Row> rows = scan.rows();
        if (rows != shownRows) {
            shownRows = rows;
            lines = SettingsList.lines(rows);
        }
        return lines;
    }

    private int textW(int panelW) {
        return Math.max(1, panelW - 2 * PAD);
    }

    private int listLines() {
        return Math.max(MIN_LINES, lines().size());
    }

    private int noteLines(int panelW) {
        return scan.sandboxed() ? TextFit.wrap(SANDBOX, textW(panelW), font::width).size() : 0;
    }

    private Layout layout() {
        int lh = font.lineHeight;
        int w = Math.max(1, Math.min(MAX_W, width - 2 * Panels.MARGIN));
        int note = noteLines(w);
        int fixed = PAD + lh + GAP + ROW_H + GAP + note * LINE_H + GAP + ROW_H + GAP + ROW_H + 2 + ROW_H + GAP + lh
                + GAP + ROW_H + PAD;
        int fit = Math.max(1, (height - 2 * Panels.MARGIN - fixed) / LINE_H);
        int visible = Math.max(1, Math.min(listLines(), fit));
        int h = fixed + visible * LINE_H;
        int x = (width - w) / 2;
        int y = Math.max(0, (height - h) / 2);
        int inner = textW(w);
        int right = x + w - PAD;
        int titleY = y + PAD;
        int masterY = titleY + lh + GAP;
        Rect master = new Rect(right - TOGGLE_W, masterY, TOGGLE_W, ROW_H);
        int noteY = masterY + ROW_H + GAP;
        Rect list = new Rect(x + PAD, noteY + note * LINE_H, inner, visible * LINE_H);
        int actionsY = list.y() + list.h() + GAP;
        int third = Math.max(1, (inner - 2 * GAP) * 3 / 10);
        Rect add = new Rect(x + PAD, actionsY, third, ROW_H);
        Rect again = new Rect(add.x() + third + GAP, actionsY, third, ROW_H);
        Rect forget = new Rect(again.x() + third + GAP, actionsY, Math.max(1, right - again.x() - third - GAP), ROW_H);
        int hideY = actionsY + ROW_H + GAP;
        int motionY = hideY + ROW_H + 2;
        int infoY = motionY + ROW_H + GAP;
        Rect done = new Rect(right - DONE_W, infoY + lh + GAP, DONE_W, ROW_H);
        return new Layout(x, y, w, h, titleY, master, noteY, note, list, visible, add, again, forget,
                new Rect(right - TOGGLE_W, hideY, TOGGLE_W, ROW_H),
                new Rect(right - TOGGLE_W, motionY, TOGGLE_W, ROW_H), infoY, done);
    }

    private int clampedScroll(Layout l) {
        scroll = SettingsList.clampScroll(scroll, lines().size(), l.visible());
        return scroll;
    }

    private Optional<SettingsList.Line> lineAt(Layout l, double mx, double my) {
        if (mx < l.list().x() || mx >= l.list().x() + l.list().w()) {
            return Optional.empty();
        }
        OptionalInt index = SettingsList.lineAt(my, l.list().y(), LINE_H, clampedScroll(l), l.visible());
        List<SettingsList.Line> all = lines();
        if (index.isEmpty() || index.getAsInt() >= all.size()) {
            return Optional.empty();
        }
        return Optional.of(all.get(index.getAsInt()));
    }

    @Override
    protected void draw(Gfx g, int mouseX, int mouseY, float delta) {
        int failures = scan.failures();
        if (failures != seenFailures) {
            seenFailures = failures;
            message = SettingsList.FAILED;
        }
        Layout l = layout();
        Panels.panel(g, l.x(), l.y(), l.w(), l.h());
        int left = l.x() + PAD;
        g.text(font, CardDraw.fit(font, TITLE, textW(l.w())), left, l.titleY(), CardDraw.INK, false);
        label(g, INCLUDE, left, l.master());
        CardDraw.button(g, font, scan.on() ? ON : OFF, l.master(), mouseX, mouseY);
        if (l.note() > 0) {
            CardDraw.wrapped(g, font, SANDBOX, l.x() + l.w() / 2, l.noteY(), textW(l.w()), l.note());
        }
        drawList(g, l, mouseX, mouseY);
        CardDraw.button(g, font, SettingsList.addLabel(Compat.canPickFolder()), l.add(), mouseX, mouseY);
        CardDraw.button(g, font, SCAN_AGAIN, l.again(), mouseX, mouseY);
        CardDraw.button(g, font, confirmForget ? FORGET_CONFIRM : FORGET, l.forget(), mouseX, mouseY);
        label(g, HIDE_WORD, left, l.hide());
        CardDraw.button(g, font, settings.hideTopWord() ? ON : OFF, l.hide(), mouseX, mouseY);
        label(g, REDUCE_MOTION, left, l.motion());
        CardDraw.button(g, font, settings.reduceMotion() ? ON : OFF, l.motion(), mouseX, mouseY);
        info(l, mouseX, mouseY).ifPresent(text -> g.text(font, StageLayout.fitText(text, textW(l.w()), font::width),
                left, l.infoY(), CardDraw.INK, false));
        CardDraw.button(g, font, DONE, l.done(), mouseX, mouseY);
        drawWidgets(g, mouseX, mouseY, delta);
    }

    private void label(Gfx g, String text, int x, Rect beside) {
        String t = CardDraw.fit(font, text, Math.max(1, beside.x() - GAP - x));
        g.text(font, t, x, beside.y() + (beside.h() - CardDraw.GLYPH_H) / 2, CardDraw.INK, false);
    }

    private Optional<String> info(Layout l, int mouseX, int mouseY) {
        Optional<String> path = lineAt(l, mouseX, mouseY).map(SettingsList.Line::row).map(ScanView.Row::path);
        if (path.isPresent()) {
            return path;
        }
        return Optional.ofNullable(message);
    }

    private void drawList(Gfx g, Layout l, int mouseX, int mouseY) {
        List<SettingsList.Line> all = lines();
        int top = clampedScroll(l);
        Rect list = l.list();
        boolean bar = SettingsList.maxScroll(all.size(), l.visible()) > 0;
        int right = list.x() + list.w() - (bar ? BAR_W + GAP : 0);
        int textY = (LINE_H - CardDraw.GLYPH_H) / 2;
        Optional<SettingsList.Line> hovered = lineAt(l, mouseX, mouseY);
        for (int i = 0; i < l.visible() && top + i < all.size(); i++) {
            SettingsList.Line line = all.get(top + i);
            int y = list.y() + i * LINE_H;
            if (line.header()) {
                g.text(font, CardDraw.fit(font, line.text(), Math.max(1, right - list.x())), list.x(), y + textY,
                        CardDraw.INK, false);
                continue;
            }
            ScanView.Row row = line.row();
            boolean clickable = SettingsList.clickable(row);
            if (clickable && hovered.filter(h -> h == line).isPresent()) {
                g.fill(list.x(), y, right, y + LINE_H, HOVER);
            }
            int color = clickable ? CardDraw.INK : LOCKED;
            String detail = SettingsList.detail(row);
            int detailW = font.width(detail);
            int detailX = Math.max(list.x() + INDENT, right - detailW);
            g.text(font, detail, detailX, y + textY, color, false);
            int nameW = Math.max(1, detailX - GAP - list.x() - INDENT);
            g.text(font, CardDraw.fit(font, line.text(), nameW), list.x() + INDENT, y + textY, color, false);
        }
        if (bar) {
            int span = Math.max(1, all.size());
            int thumbH = Math.max(4, list.h() * l.visible() / span);
            int thumbY = list.y() + (list.h() - thumbH) * top / Math.max(1, SettingsList.maxScroll(span, l.visible()));
            g.fill(list.x() + list.w() - BAR_W, thumbY, list.x() + list.w(), thumbY + thumbH, BAR);
        }
    }

    @Override
    protected boolean onClick(double x, double y, int button) {
        if (button != Compat.MOUSE_LEFT) {
            return false;
        }
        Layout l = layout();
        boolean confirming = confirmForget;
        confirmForget = false;
        if (l.master().contains(x, y)) {
            scan.setOn(!scan.on());
        } else if (l.add().contains(x, y)) {
            addFolder();
        } else if (l.again().contains(x, y)) {
            boolean on = scan.on();
            message = SettingsList.scanAgainMessage(on);
            if (on) {
                scan.scanAgain();
            }
        } else if (l.forget().contains(x, y)) {
            if (confirming) {
                message = SettingsList.FORGOTTEN;
                scan.forget();
            } else {
                confirmForget = true;
            }
        } else if (l.hide().contains(x, y)) {
            settings = new Settings(!settings.hideTopWord(), settings.reduceMotion());
            settings.save(gameDir);
        } else if (l.motion().contains(x, y)) {
            settings = new Settings(settings.hideTopWord(), !settings.reduceMotion());
            settings.save(gameDir);
        } else if (l.done().contains(x, y)) {
            click();
            onClose();
            return true;
        } else {
            Optional<ScanView.Row> row = lineAt(l, x, y).map(SettingsList.Line::row).filter(SettingsList::clickable);
            if (row.isEmpty()) {
                return false;
            }
            scan.setSource(row.get().key(), !row.get().on());
        }
        click();
        return true;
    }

    private void addFolder() {
        if (picking) {
            return;
        }
        message = null;
        if (!Compat.canPickFolder()) {
            Optional<String> pasted = SettingsList.pastedPath(Compat.clipboard());
            if (pasted.isEmpty()) {
                message = SettingsList.PASTE_FIRST;
                return;
            }
            add(Path.of(pasted.get()));
            return;
        }
        picking = true;
        FolderPicker.pick(SettingsList.ADD_FOLDER, picked -> {
            picking = false;
            picked.ifPresent(this::add);
        }, () -> {
            picking = false;
            message = SettingsList.PICKER_FAILED;
        });
    }

    private void add(Path folder) {
        scan.addFolder(folder, added -> message = SettingsList.addedMessage(added));
    }

    @Override
    protected boolean onScroll(double x, double y, double amount) {
        Layout l = layout();
        if (!l.list().contains(x, y)) {
            return false;
        }
        scroll = SettingsList.scrolled(clampedScroll(l), amount, lines().size(), l.visible());
        return true;
    }

    private static void click() {
        Compat.playUi(UiSound.CLICK, 1.0f, 1.0f);
    }

    @Override
    public void onClose() {
        Compat.setScreen(minecraft, parent);
    }
}
