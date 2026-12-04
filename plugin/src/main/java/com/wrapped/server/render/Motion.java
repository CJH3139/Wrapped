package com.wrapped.server.render;

final class Motion {
    private Motion() {
    }

    static float progress(long elapsedMs, long startMs, long durationMs) {
        float t = (elapsedMs - startMs) / (float) durationMs;
        return Math.max(0f, Math.min(1f, t));
    }

    static float easeOut(float t) {
        float inv = 1f - t;
        return 1f - inv * inv * inv;
    }

    static float lerp(float from, float to, float t) {
        return from + (to - from) * t;
    }

    static long countUp(long target, long elapsedMs, long durationMs) {
        return Math.round(target * (double) easeOut(progress(elapsedMs, 0, durationMs)));
    }
}
