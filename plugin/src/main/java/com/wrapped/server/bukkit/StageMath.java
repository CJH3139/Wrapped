package com.wrapped.server.bukkit;

final class StageMath {
    static final float UNIT = 0.45f;
    static final float DISTANCE = 3.0f;
    static final float LINE = 0.25f;
    static final float PIXEL = 0.025f;
    static final float BG_WIDTH = 26f;
    static final float BG_HEIGHT = 15f;
    static final float BG_BEHIND = 0.05f;
    static final float BG_TILE = 1.5f;
    static final int BG_GLYPH_PX = 16;
    static final int BG_ADVANCE_PX = 17;
    static final int LINE_PX = 9;
    static final int SPACE_PX = 4;
    static final float BLOCK_DEPTH = 0.2f;

    private StageMath() {
    }

    static float localX(float x) {
        return x * UNIT;
    }

    static float localY(float y) {
        return y * UNIT;
    }

    static double worldX(double eyeX, float x) {
        return eyeX - x * UNIT;
    }

    static double worldY(double eyeY, float y) {
        return eyeY + y * UNIT;
    }

    static double worldZ(double eyeZ) {
        return eyeZ + DISTANCE;
    }

    static int lines(String text) {
        int n = 1;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                n++;
            }
        }
        return n;
    }

    static float textHeight(String text, float scale) {
        return lines(text) * LINE * scale;
    }

    static float textLocalY(float y, String text, float scale) {
        return localY(y) - textHeight(text, scale) / 2f;
    }

    static float plainScaleX() {
        return BG_WIDTH / (SPACE_PX * PIXEL);
    }

    static float plainScaleY() {
        return BG_HEIGHT / (LINE_PX * PIXEL);
    }

    static float plainLocalY() {
        return -BG_HEIGHT / 2f;
    }

    static float packScale() {
        return BG_TILE / (BG_GLYPH_PX * PIXEL);
    }

    static int packColumns() {
        return (int) Math.ceil(BG_WIDTH / (BG_ADVANCE_PX * PIXEL * packScale()));
    }

    static int packRows() {
        return (int) Math.ceil(BG_HEIGHT / (LINE_PX * PIXEL * packScale()));
    }

    static float packLocalY() {
        return -(packRows() * LINE_PX * PIXEL * packScale()) / 2f;
    }

    static String packGrid(String glyph) {
        String row = glyph.repeat(packColumns());
        StringBuilder sb = new StringBuilder();
        for (int r = 0; r < packRows(); r++) {
            if (r > 0) {
                sb.append('\n');
            }
            sb.append(row);
        }
        return sb.toString();
    }
}
