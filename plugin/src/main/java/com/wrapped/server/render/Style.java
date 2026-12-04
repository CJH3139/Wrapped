package com.wrapped.server.render;

import com.wrapped.server.config.CardKind;
import com.wrapped.server.render.Element.BackgroundEl;

public interface Style {
    String DEFAULT_FONT = "minecraft:default";

    boolean pack();

    String bigFont();

    BackgroundEl background(CardKind kind);

    static int fallback(CardKind kind) {
        return switch (kind) {
            case TITLE, SUMMARY -> 0xFF0B1030;
            case TOTAL_HOURS -> 0xFF5D9B3A;
            case CROWD -> 0xFFB8945F;
            case WHEN -> 0xFF3A3A40;
            case PODIUMS -> 0xFFD4A62A;
            case TOTALS -> 0xFF4A6E75;
            case LOYAL -> 0xFF2E8B57;
        };
    }
}
