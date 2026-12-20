package com.wrapped.compat;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public abstract class CompatScreen extends Screen {
    protected CompatScreen(String title) {
        super(Component.literal(title));
    }

    protected abstract void draw(Gfx g, int mouseX, int mouseY, float delta);

    protected boolean onClick(double x, double y, int button) {
        return false;
    }

    protected boolean onKey(int key) {
        return false;
    }

    protected boolean onScroll(double x, double y, double amount) {
        return false;
    }

    protected final void addButton(String label, int x, int y, int w, int h, Runnable onPress) {
        addRenderableWidget(Button.builder(Component.literal(label), b -> onPress.run()).bounds(x, y, w, h).build());
    }

    private boolean widgetsOnly;

    protected void drawBackground(Gfx g, int mouseX, int mouseY, float delta) {
        super.renderBackground(g.raw(), mouseX, mouseY, delta);
    }

    protected final void drawWidgets(Gfx g, int mouseX, int mouseY, float delta) {
        widgetsOnly = true;
        try {
            super.render(g.raw(), mouseX, mouseY, delta);
        } finally {
            widgetsOnly = false;
        }
    }

    @Override
    public final void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        Gfx gfx = new Gfx(g);
        drawBackground(gfx, mouseX, mouseY, delta);
        draw(gfx, mouseX, mouseY, delta);
    }

    @Override
    public final void renderBackground(GuiGraphics g, int mouseX, int mouseY, float delta) {
        if (!widgetsOnly) {
            drawBackground(new Gfx(g), mouseX, mouseY, delta);
        }
    }

    @Override
    public final boolean mouseClicked(double x, double y, int button) {
        return super.mouseClicked(x, y, button) || onClick(x, y, button);
    }

    @Override
    public final boolean keyPressed(int key, int scanCode, int modifiers) {
        return onKey(key) || super.keyPressed(key, scanCode, modifiers);
    }

    @Override
    public final boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        return onScroll(x, y, scrollY) || super.mouseScrolled(x, y, scrollX, scrollY);
    }
}
