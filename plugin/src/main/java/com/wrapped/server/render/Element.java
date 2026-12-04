package com.wrapped.server.render;

import java.util.UUID;

public sealed interface Element {
    String key();

    record TextEl(String key, String text, float x, float y, float scale, int argbColor, boolean shadow, String font,
            int argbBackground) implements Element {
    }

    record ItemEl(String key, String material, float x, float y, float scale) implements Element {
    }

    record HeadEl(String key, UUID owner, String name, float x, float y, float scale) implements Element {
    }

    record BlockEl(String key, String blockData, float x, float y, float w, float h) implements Element {
    }

    record BackgroundEl(String key, String glyph, int argbFallback) implements Element {
    }
}
