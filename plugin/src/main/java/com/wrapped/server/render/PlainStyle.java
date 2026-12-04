package com.wrapped.server.render;

import com.wrapped.server.config.CardKind;
import com.wrapped.server.render.Element.BackgroundEl;

public final class PlainStyle implements Style {
    @Override
    public boolean pack() {
        return false;
    }

    @Override
    public String bigFont() {
        return DEFAULT_FONT;
    }

    @Override
    public BackgroundEl background(CardKind kind) {
        return new BackgroundEl("bg", "", Style.fallback(kind));
    }
}
