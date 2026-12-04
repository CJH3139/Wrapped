package com.wrapped.server.render;

import com.wrapped.server.config.CardKind;
import com.wrapped.server.render.Element.BackgroundEl;

public final class PackStyle implements Style {
    public static final String BIG_FONT = "wrapped:big";
    public static final String BG_FONT = "wrapped:bg";
    public static final char TITLE = '';
    public static final char TOTAL_HOURS = '';
    public static final char CROWD = '';
    public static final char WHEN = '';
    public static final char PODIUMS = '';
    public static final char TOTALS = '';
    public static final char LOYAL = '';
    public static final char SUMMARY = '';

    public static char glyph(CardKind kind) {
        return switch (kind) {
            case TITLE -> TITLE;
            case TOTAL_HOURS -> TOTAL_HOURS;
            case CROWD -> CROWD;
            case WHEN -> WHEN;
            case PODIUMS -> PODIUMS;
            case TOTALS -> TOTALS;
            case LOYAL -> LOYAL;
            case SUMMARY -> SUMMARY;
        };
    }

    @Override
    public boolean pack() {
        return true;
    }

    @Override
    public String bigFont() {
        return BIG_FONT;
    }

    @Override
    public BackgroundEl background(CardKind kind) {
        return new BackgroundEl("bg", String.valueOf(glyph(kind)), Style.fallback(kind));
    }
}
