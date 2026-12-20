package com.wrapped.gui;

import com.wrapped.cards.Card;
import com.wrapped.compat.Compat;
import com.wrapped.compat.CompatScreen;
import com.wrapped.scan.ScanView;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

final class SelfTestScanSteps {
    interface Out {
        void check(boolean ok, String what);

        void capture(String name);

        void note(String line);
    }

    private interface Action {
        void run() throws Exception;
    }

    private record Step(String name, long waitMs, Action action) {
    }

    static final List<String> THREE = List.of("Yes, include them", "Only this instance", "Not now");
    static final List<String> TWO = List.of("Yes", "No");
    private static final long SETTLE_MS = 3600;
    private static final long PROMPT_MS = 2500;
    private static final long SHOW_MS = 1500;
    private static final long SHORT_MS = 900;
    private static final long ACT_MS = 100;
    private static final int NARROW_W = 320;
    private static final int NARROW_H = 240;
    private static final int SCROLL_LIMIT = 200;
    private static final double[] PARK = {1, 1};

    private final Out out;
    private final Minecraft client;
    private final WrappedData data;
    private final Path gameDir;
    private final List<Step> steps = new ArrayList<>();
    private int next;
    private SelfTestScan scan;
    private SelfTestScan sandboxScan;
    private WrappedScreen title;
    private SettingsScreen settings;
    private WrappedScreen promptParent;
    private ScanPrompt prompt;
    private int mark;
    private int markAvailable;
    private int markAnswers;
    private int markDismiss;
    private int markMutations;
    private double[] mouse = PARK;

    SelfTestScanSteps(Out out, Minecraft client, WrappedData data) {
        this.out = out;
        this.client = client;
        this.data = data;
        this.gameDir = client.gameDirectory.toPath();
        build();
    }

    boolean done() {
        return next >= steps.size();
    }

    long waitMs() {
        return steps.get(next).waitMs();
    }

    void runNext() {
        Step s = steps.get(next++);
        try {
            s.action().run();
        } catch (Throwable t) {
            out.check(false, s.name() + " threw " + stack(t));
        }
    }

    void tick() {
        if (mouse == null) {
            return;
        }
        try {
            SelfTestInput.pointMouse(client, mouse[0], mouse[1]);
        } catch (ReflectiveOperationException | RuntimeException e) {
            out.check(false, "could not set the mouse position: " + e);
            mouse = null;
        }
    }

    private void add(String name, long waitMs, Action action) {
        steps.add(new Step(name, waitMs, action));
    }

    private void build() {
        add("open the recap with the fake scan", 0, this::openTitle);
        add("title-with-settings-button", SETTLE_MS, this::titleButton);
        add("title-with-status-line", 1200, this::titleStatus);
        add("open Settings from the title", ACT_MS, this::openSettings);
        add("settings-top", SHOW_MS, this::settingsTop);
        add("settings row clicks", ACT_MS, this::rowClicks);
        add("settings-hover", SHORT_MS, this::settingsHover);
        add("settings Forget click", ACT_MS, this::forgetClick);
        add("settings-forget-confirm", SHORT_MS, () -> out.capture("settings-forget-confirm"));
        add("settings scroll to bottom", ACT_MS, this::scrollToBottom);
        add("settings-scrolled", SHORT_MS, this::settingsScrolled);
        add("settings narrow layout", ACT_MS, () -> relayout(settings, "settings screen"));
        add("settings-narrow", SHORT_MS, () -> out.capture("settings-narrow"));
        add("settings Done", ACT_MS, () -> done(settings, scan, "settings screen"));
        add("open the sandboxed settings", ACT_MS, this::openSandbox);
        add("settings-sandbox", SHOW_MS, this::settingsSandbox);
        add("sandboxed settings Done", ACT_MS, () -> done(settings, sandboxScan, "sandboxed settings screen"));
        add("open scan-prompt-3", ACT_MS, () -> openPrompt(SelfTestScan.threeButtons(), "scan-prompt-3"));
        add("scan-prompt-3", PROMPT_MS, () -> capturePrompt("scan-prompt-3", THREE));
        add("scan-prompt-3 Yes", ACT_MS, () -> choose("Yes, include them", ScanUi.Answer.YES));
        add("open scan-prompt-9", ACT_MS, () -> openPrompt(SelfTestScan.nineNames(), "scan-prompt-9"));
        add("scan-prompt-9", PROMPT_MS, () -> capturePrompt("scan-prompt-9", THREE));
        add("scan-prompt-9 narrow layout", ACT_MS, () -> relayout(prompt, "scan prompt"));
        add("scan-prompt-9-narrow", SHORT_MS, () -> capturePrompt("scan-prompt-9-narrow", THREE));
        add("scan-prompt-9 Escape", ACT_MS, this::escape);
        add("open scan-prompt-yesno", ACT_MS, () -> openPrompt(SelfTestScan.yesNo(), "scan-prompt-yesno"));
        add("scan-prompt-yesno", PROMPT_MS, () -> capturePrompt("scan-prompt-yesno", TWO));
        add("scan-prompt-yesno No", ACT_MS, () -> choose("No", ScanUi.Answer.NOT_NOW));
        add("open scan-prompt-mac", ACT_MS, () -> openPrompt(SelfTestScan.mac(), "scan-prompt-mac"));
        add("scan-prompt-mac", PROMPT_MS, () -> capturePrompt("scan-prompt-mac", THREE));
        add("scan-prompt-mac Only this", ACT_MS, () -> choose("Only this instance", ScanUi.Answer.ONLY_THIS));
    }

    private boolean open(Screen screen, String what) {
        try {
            Compat.setScreen(client, screen);
        } catch (RuntimeException | LinkageError e) {
            out.check(false, what + " threw during init: " + stack(e));
            return false;
        }
        boolean ok = Compat.screen(client) == screen;
        out.check(ok, what + " opened without throwing during init");
        return ok;
    }

    private WrappedScreen recap() {
        return new WrappedScreen(() -> Optional.of(data), () -> false, yes -> {
        }, scan);
    }

    private void openTitle() {
        scan = new SelfTestScan(false);
        title = recap();
        CompatScreen first = title.opening();
        out.check(first == title, "recap opens straight to the title when the scan offers no prompt");
        open(title, "recap with the fake scan");
        mark = scan.calls("status");
        markAvailable = scan.calls("available");
    }

    private void titleButton() throws ReflectiveOperationException {
        out.check(Compat.screen(client) == title, "recap with the fake scan stayed open");
        Optional<Card> card = controller(title).card();
        out.check(card.isPresent() && card.get() instanceof Card.Title, "title card is showing");
        int draws = scan.calls("status") - mark;
        out.check(draws >= 3, "title drew at least 3 frames with the fake scan (" + draws + ")");
        int asked = scan.calls("available") - markAvailable;
        out.check(asked >= 3, "Settings button is drawn on every title frame (available() asked " + asked + " times)");
        int widgets = SelfTestInput.widgets(title).size();
        out.check(widgets == 0, "recap has 0 vanilla widgets, its buttons are drawn (" + widgets + ")");
        out.capture("title-with-settings-button");
        scan.showStatus(SelfTestScan.STATUS);
        mark = scan.calls("status");
    }

    private void titleStatus() {
        int draws = scan.calls("status") - mark;
        out.check(draws >= 3, "title with status line drew at least 3 frames (" + draws + ")");
        out.capture("title-with-status-line");
        scan.showStatus(null);
    }

    private void openSettings() throws ReflectiveOperationException {
        Rect r = StageLayout.settings(title.width, title.height);
        int before = scan.mutations();
        SelfTestInput.click(title, r.x() + r.w() / 2.0, r.y() + r.h() / 2.0);
        Screen now = Compat.screen(client);
        out.check(now instanceof SettingsScreen, "clicking Settings on the title opens the settings screen");
        out.check(scan.mutations() == before, "opening Settings changes nothing in the scan");
        if (now instanceof SettingsScreen s) {
            settings = s;
        } else {
            settings = new SettingsScreen(title, scan, gameDir);
            open(settings, "settings screen");
        }
        mark = scan.calls("failures");
    }

    private void settingsTop() throws ReflectiveOperationException {
        out.check(Compat.screen(client) == settings, "settings screen stayed open");
        int draws = scan.calls("failures") - mark;
        out.check(draws >= 3, "settings screen drew at least 3 frames (" + draws + ")");
        int widgets = SelfTestInput.widgets(settings).size();
        out.check(widgets == 0, "settings screen has 0 vanilla widgets, its controls are drawn (" + widgets + ")");
        List<SettingsList.Line> lines = lines(settings);
        out.check(lines.size() == 19, "settings list has 14 rows under 5 launcher headers (" + lines.size() + " lines)");
        int visible = visible(settings);
        out.check(visible < lines.size(), "settings list must scroll (" + visible + " of " + lines.size() + " visible)");
        out.check(scroll(settings) == 0, "settings list starts at the top");
        out.check(lines.stream().anyMatch(l -> l.header() && l.text().endsWith(SettingsList.BEST_EFFORT)),
                "a best-effort launcher header is listed");
        out.capture("settings-top");
    }

    private void rowClicks() throws ReflectiveOperationException {
        int normal = index(settings, l -> !l.header() && l.row().state() == ScanView.State.NORMAL);
        ScanView.Row before = lines(settings).get(normal).row();
        int calls = scan.calls("setSource");
        int m = scan.mutations();
        clickLine(settings, normal);
        out.check(scan.calls("setSource") == calls + 1 && scan.mutations() == m + 1,
                "clicking a NORMAL row calls setSource exactly once and nothing else");
        boolean flipped = scan.rows().stream()
                .anyMatch(r -> r.key().equals(before.key()) && r.on() == !before.on());
        out.check(flipped, "the clicked NORMAL row flipped its box");
        for (ScanView.State locked : List.of(ScanView.State.IN_TOTAL, ScanView.State.THIS_INSTANCE)) {
            int i = index(settings, l -> !l.header() && l.row().state() == locked);
            m = scan.mutations();
            clickLine(settings, i);
            out.check(scan.mutations() == m, "clicking an " + locked + " row calls nothing");
        }
        int target = index(settings, l -> !l.header() && l.row().label().equals(SelfTestScan.LONG_LABEL));
        showLine(settings, target);
        mouse = point(settings, target);
    }

    private void settingsHover() throws ReflectiveOperationException {
        Object l = layout(settings);
        Method info = SettingsScreen.class.getDeclaredMethod("info", l.getClass(), int.class, int.class);
        info.setAccessible(true);
        Object shown = info.invoke(settings, l, (int) mouse[0], (int) mouse[1]);
        out.check(Optional.of(SelfTestScan.LONG_PATH).equals(shown),
                "hovering the long row puts its path on the info line");
        out.capture("settings-hover");
    }

    private void forgetClick() throws ReflectiveOperationException {
        mouse = PARK;
        Rect r = (Rect) part(layout(settings), "forget");
        int forgets = scan.calls("forget");
        SelfTestInput.click(settings, r.x() + r.w() / 2.0, r.y() + r.h() / 2.0);
        Field confirm = SettingsScreen.class.getDeclaredField("confirmForget");
        confirm.setAccessible(true);
        out.check(confirm.getBoolean(settings) && scan.calls("forget") == forgets,
                "one click on Forget asks to click again and forgets nothing");
    }

    private void scrollToBottom() throws ReflectiveOperationException {
        Rect list = (Rect) part(layout(settings), "list");
        double x = list.x() + list.w() / 2.0;
        double y = list.y() + list.h() / 2.0;
        for (int i = 0; i < SCROLL_LIMIT; i++) {
            settings.onScroll(x, y, -1.0);
        }
        int max = SettingsList.maxScroll(lines(settings).size(), visible(settings));
        int at = scroll(settings);
        out.check(max > 0 && at == max, "scrolling through onScroll reaches the bottom (" + at + " of " + max + ")");
    }

    private void settingsScrolled() {
        out.capture("settings-scrolled");
        if (!Compat.canPickFolder()) {
            out.capture("settings-paste");
            out.note("settings-paste captured: this build cannot pick a folder, button reads "
                    + SettingsList.PASTE_FOLDER);
        } else {
            out.note("settings-paste skipped: this build can pick a folder");
        }
    }

    private void relayout(Screen screen, String what) throws ReflectiveOperationException {
        SelfTestInput.relayout(client, screen, NARROW_W, NARROW_H);
        out.check(Compat.screen(client) == screen && screen.width == NARROW_W,
                what + " laid out again at " + NARROW_W + "x" + NARROW_H + " without throwing");
    }

    private void done(SettingsScreen screen, SelfTestScan fake, String what) throws ReflectiveOperationException {
        Rect r = (Rect) part(layout(screen), "done");
        int m = fake.mutations();
        SelfTestInput.click(screen, r.x() + r.w() / 2.0, r.y() + r.h() / 2.0);
        out.check(Compat.screen(client) == title, "clicking Done on the " + what + " returns to the parent screen");
        out.check(fake.mutations() == m, "clicking Done on the " + what + " changes nothing in the scan");
    }

    private void openSandbox() {
        sandboxScan = new SelfTestScan(true);
        settings = new SettingsScreen(title, sandboxScan, gameDir);
        open(settings, "sandboxed settings screen");
        mark = sandboxScan.calls("failures");
    }

    private void settingsSandbox() {
        out.check(Compat.screen(client) == settings, "sandboxed settings screen stayed open");
        int draws = sandboxScan.calls("failures") - mark;
        out.check(draws >= 3, "sandboxed settings screen drew at least 3 frames (" + draws + ")");
        out.capture("settings-sandbox");
    }

    private void openPrompt(ScanUi.Prompt offered, String name) {
        scan.offer(offered);
        promptParent = recap();
        CompatScreen first = promptParent.opening();
        out.check(first instanceof ScanPrompt, "recap opens on the scan prompt when prompt() offers one (" + name + ")");
        if (first instanceof ScanPrompt p) {
            prompt = p;
        } else {
            prompt = new ScanPrompt(promptParent, offered, scan::answer, scan::dismiss);
        }
        open(prompt, name);
        markAnswers = scan.answers().size();
        markDismiss = scan.calls("dismiss");
        markMutations = scan.mutations();
        List<String> body = ScanPrompt.lines(offered);
        if (offered.launchers().size() > ScanPrompt.MAX_NAMES) {
            String tail = " and " + (offered.launchers().size() - ScanPrompt.MAX_NAMES) + " more";
            out.check(body.get(0).endsWith(tail), name + " caps the launcher names with \"" + tail.trim() + "\"");
        }
        out.check(body.contains(ScanPrompt.MAC) == offered.mac(), name + " shows the macOS line only on macOS");
    }

    private void capturePrompt(String name, List<String> expected) throws ReflectiveOperationException {
        out.check(Compat.screen(client) == prompt, name + " stayed open");
        int fps = SelfTestInput.fps();
        out.check(fps >= 3, name + " drew at least 3 frames (game fps " + fps + " while it was open)");
        List<String> labels = SelfTestInput.widgets(prompt).stream().map(SelfTestInput.Widget::label).toList();
        out.check(labels.equals(expected), name + " has buttons " + expected + " (found " + labels + ")");
        out.check(scan.mutations() == markMutations, name + " called nothing on the scan while open");
        out.capture(name);
    }

    private void choose(String label, ScanUi.Answer expected) throws ReflectiveOperationException {
        Optional<SelfTestInput.Widget> button = SelfTestInput.widgets(prompt).stream()
                .filter(w -> w.label().equals(label)).findFirst();
        out.check(button.isPresent(), "button " + label + " is on the prompt");
        if (button.isEmpty()) {
            return;
        }
        SelfTestInput.click(prompt, button.get().centerX(), button.get().centerY());
        List<ScanUi.Answer> answers = scan.answers();
        List<ScanUi.Answer> fresh = answers.subList(markAnswers, answers.size());
        out.check(fresh.equals(List.of(expected)),
                "clicking " + label + " calls answer(" + expected + ") exactly once (got " + fresh + ")");
        out.check(scan.calls("dismiss") == markDismiss, "clicking " + label + " does not call dismiss()");
        out.check(Compat.screen(client) == promptParent, "clicking " + label + " returns to the recap");
    }

    private void escape() throws ReflectiveOperationException {
        SelfTestInput.key(prompt, SelfTestInput.escapeKey());
        out.check(scan.calls("dismiss") == markDismiss + 1, "Escape on the prompt calls dismiss() once");
        out.check(scan.answers().size() == markAnswers, "Escape on the prompt calls no answer");
        out.check(Compat.screen(client) == promptParent, "Escape on the prompt returns to the recap");
    }

    private static StageController controller(WrappedScreen screen) throws ReflectiveOperationException {
        Field f = WrappedScreen.class.getDeclaredField("controller");
        f.setAccessible(true);
        return (StageController) f.get(screen);
    }

    private static Object layout(SettingsScreen screen) throws ReflectiveOperationException {
        Method m = SettingsScreen.class.getDeclaredMethod("layout");
        m.setAccessible(true);
        return m.invoke(screen);
    }

    private static Object part(Object layout, String name) throws ReflectiveOperationException {
        Method m = layout.getClass().getDeclaredMethod(name);
        m.setAccessible(true);
        return m.invoke(layout);
    }

    private static int visible(SettingsScreen screen) throws ReflectiveOperationException {
        return (Integer) part(layout(screen), "visible");
    }

    @SuppressWarnings("unchecked")
    private static List<SettingsList.Line> lines(SettingsScreen screen) throws ReflectiveOperationException {
        Method m = SettingsScreen.class.getDeclaredMethod("lines");
        m.setAccessible(true);
        return (List<SettingsList.Line>) m.invoke(screen);
    }

    private static int scroll(SettingsScreen screen) throws ReflectiveOperationException {
        Field f = SettingsScreen.class.getDeclaredField("scroll");
        f.setAccessible(true);
        return f.getInt(screen);
    }

    private static int index(SettingsScreen screen, Predicate<SettingsList.Line> match)
            throws ReflectiveOperationException {
        List<SettingsList.Line> lines = lines(screen);
        for (int i = 0; i < lines.size(); i++) {
            if (match.test(lines.get(i))) {
                return i;
            }
        }
        throw new IllegalStateException("no matching settings line");
    }

    private static void showLine(SettingsScreen screen, int index) throws ReflectiveOperationException {
        Rect list = (Rect) part(layout(screen), "list");
        double x = list.x() + list.w() / 2.0;
        double y = list.y() + list.h() / 2.0;
        for (int i = 0; i < SCROLL_LIMIT && index < scroll(screen); i++) {
            screen.onScroll(x, y, 1.0);
        }
        for (int i = 0; i < SCROLL_LIMIT && index >= scroll(screen) + visible(screen); i++) {
            screen.onScroll(x, y, -1.0);
        }
    }

    private static double[] point(SettingsScreen screen, int index) throws ReflectiveOperationException {
        Rect list = (Rect) part(layout(screen), "list");
        int visible = Math.max(1, visible(screen));
        double lineH = (double) list.h() / visible;
        double y = list.y() + (index - scroll(screen)) * lineH + lineH / 2;
        return new double[] {list.x() + list.w() / 2.0, y};
    }

    private static void clickLine(SettingsScreen screen, int index) throws ReflectiveOperationException {
        showLine(screen, index);
        double[] p = point(screen, index);
        SelfTestInput.click(screen, p[0], p[1]);
    }

    private static String stack(Throwable t) {
        StringWriter w = new StringWriter();
        t.printStackTrace(new PrintWriter(w));
        return w.toString();
    }
}
