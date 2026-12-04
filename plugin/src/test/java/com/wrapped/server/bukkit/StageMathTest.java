package com.wrapped.server.bukkit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class StageMathTest {
    private static final double EPS = 1e-5;

    @Test
    void cardRightMapsToWorldMinusX() {
        assertEquals(100.0 - 0.45 * 2, StageMath.worldX(100.0, 2f), EPS);
        assertEquals(100.0 + 0.45 * 3, StageMath.worldX(100.0, -3f), EPS);
    }

    @Test
    void cardUpMapsToWorldPlusY() {
        assertEquals(64.0 + 0.45 * 4, StageMath.worldY(64.0, 4f), EPS);
    }

    @Test
    void cardPlaneIsThreeBlocksSouthOfEye() {
        assertEquals(13.0, StageMath.worldZ(10.0), EPS);
    }

    @Test
    void localTranslationMatchesWorldMappingAfterYaw180() {
        float x = 2.5f;
        double eyeX = 7.0;
        assertEquals(StageMath.worldX(eyeX, x), eyeX - StageMath.localX(x), EPS);
    }

    @Test
    void textIsCentredVertically() {
        assertEquals(1f * 0.45f - 0.25f * 2f / 2f, StageMath.textLocalY(1f, "Hi", 2f), EPS);
        assertEquals(-1.5f, StageMath.textLocalY(0f, "a\nb\nc", 4f), EPS);
    }

    @Test
    void countsLines() {
        assertEquals(1, StageMath.lines(""));
        assertEquals(2, StageMath.lines("12\ndiamonds"));
    }

    @Test
    void plainBackgroundCoversTwentySixByFifteen() {
        assertTrue(StageMath.plainScaleX() * StageMath.SPACE_PX * StageMath.PIXEL >= 26f - EPS);
        assertTrue(StageMath.plainScaleY() * StageMath.LINE_PX * StageMath.PIXEL >= 15f - EPS);
        assertEquals(-7.5f, StageMath.plainLocalY(), EPS);
    }

    @Test
    void packGridTilesAreAboutOneAndAHalfBlocks() {
        assertEquals(1.5f, StageMath.BG_GLYPH_PX * StageMath.PIXEL * StageMath.packScale(), EPS);
        float width = StageMath.packColumns() * StageMath.BG_ADVANCE_PX * StageMath.PIXEL * StageMath.packScale();
        float height = StageMath.packRows() * StageMath.LINE_PX * StageMath.PIXEL * StageMath.packScale();
        assertTrue(width >= 26f);
        assertTrue(height >= 15f);
        assertEquals(-height / 2f, StageMath.packLocalY(), EPS);
    }

    @Test
    void packGridRepeatsGlyphInRows() {
        String grid = StageMath.packGrid("#");
        String[] rows = grid.split("\n", -1);
        assertEquals(StageMath.packRows(), rows.length);
        for (String row : rows) {
            assertEquals("#".repeat(StageMath.packColumns()), row);
        }
    }

    @Test
    void speedsFallBackWhenUnusable() {
        assertEquals(0.2f, StateRestore.speed(0f, 0.2f), EPS);
        assertEquals(0.2f, StateRestore.speed(Float.NaN, 0.2f), EPS);
        assertEquals(0.1f, StateRestore.speed(2f, 0.1f), EPS);
        assertEquals(0.3f, StateRestore.speed(0.3f, 0.2f), EPS);
    }
}
