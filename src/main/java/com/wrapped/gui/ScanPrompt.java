package com.wrapped.gui;

import com.wrapped.compat.Compat;
import com.wrapped.compat.CompatScreen;
import com.wrapped.compat.Gfx;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

public final class ScanPrompt extends CompatScreen {
    static final String QUESTION = "Include your other instances?";
    static final String FOUND = "Wrapped found Minecraft on this PC in:";
    static final String READS = "It reads their game logs to build your Total. Nothing leaves your PC. "
            + "You can change this in Settings.";
    static final String MAC = "macOS may ask for access to a folder.";
    static final int MAX_NAMES = 6;
    private static final int MAX_W = 260;
    private static final int PAD = 8;
    private static final int SPACING = 4;
    private static final int BUTTON_H = 20;

    private final CompatScreen parent;
    private final ScanUi.Prompt prompt;
    private final Consumer<ScanUi.Answer> answer;
    private final Runnable dismiss;
    private final List<String> body;

    public ScanPrompt(CompatScreen parent, ScanUi.Prompt prompt, Consumer<ScanUi.Answer> answer, Runnable dismiss) {
        super(QUESTION);
        this.parent = parent;
        this.prompt = prompt;
        this.answer = answer;
        this.dismiss = dismiss;
        this.body = lines(prompt);
    }

    static List<String> lines(ScanUi.Prompt prompt) {
        List<String> names = prompt.launchers();
        String shown = String.join(", ", names.subList(0, Math.min(MAX_NAMES, names.size())));
        if (names.size() > MAX_NAMES) {
            shown += " and " + (names.size() - MAX_NAMES) + " more";
        }
        List<String> out = new ArrayList<>();
        out.add(FOUND + " " + shown);
        out.add(READS);
        if (prompt.mac()) {
            out.add(MAC);
        }
        return out;
    }

    private int panelW() {
        return Math.max(1, Math.min(MAX_W, width - 2 * Panels.MARGIN));
    }

    private int textW() {
        return Math.max(1, panelW() - 2 * PAD);
    }

    private int lineCount(String text) {
        return TextFit.wrap(text, textW(), font::width).size();
    }

    private int buttonRows() {
        return prompt.offerOnlyThis() ? 2 : 1;
    }

    private int panelH() {
        int h = PAD + lineCount(QUESTION) * font.lineHeight + SPACING;
        for (String line : body) {
            h += lineCount(line) * font.lineHeight + SPACING;
        }
        return h + buttonRows() * BUTTON_H + (buttonRows() - 1) * CardDraw.GAP + PAD;
    }

    private int panelX() {
        return (width - panelW()) / 2;
    }

    private int panelY() {
        return Math.max(0, (height - panelH()) / 2);
    }

    @Override
    protected void init() {
        int w = panelW();
        int x = panelX();
        int half = (w - 2 * PAD - CardDraw.GAP) / 2;
        int bottom = panelY() + panelH() - PAD - BUTTON_H;
        if (prompt.offerOnlyThis()) {
            int top = bottom - BUTTON_H - CardDraw.GAP;
            addButton("Yes, include them", x + PAD, top, half, BUTTON_H, () -> choose(ScanUi.Answer.YES));
            addButton("Only this instance", x + w - PAD - half, top, half, BUTTON_H,
                    () -> choose(ScanUi.Answer.ONLY_THIS));
            addButton("Not now", x + (w - half) / 2, bottom, half, BUTTON_H, () -> choose(ScanUi.Answer.NOT_NOW));
        } else {
            addButton("Yes", x + PAD, bottom, half, BUTTON_H, () -> choose(ScanUi.Answer.YES));
            addButton("No", x + w - PAD - half, bottom, half, BUTTON_H, () -> choose(ScanUi.Answer.NOT_NOW));
        }
    }

    private void choose(ScanUi.Answer chosen) {
        answer.accept(chosen);
        Compat.setScreen(minecraft, parent);
    }

    @Override
    public void onClose() {
        dismiss.run();
        Compat.setScreen(minecraft, parent);
    }

    @Override
    protected void draw(Gfx g, int mouseX, int mouseY, float delta) {
        int w = panelW();
        int x = panelX();
        int y = panelY();
        Panels.panel(g, x, y, w, panelH());
        int cx = x + w / 2;
        int next = CardDraw.wrapped(g, font, QUESTION, cx, y + PAD, textW(), lineCount(QUESTION)) + SPACING;
        for (String line : body) {
            next = CardDraw.wrapped(g, font, line, cx, next, textW(), lineCount(line)) + SPACING;
        }
        drawWidgets(g, mouseX, mouseY, delta);
    }
}
