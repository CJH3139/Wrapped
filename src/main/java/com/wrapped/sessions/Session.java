package com.wrapped.sessions;

import java.time.Duration;
import java.time.LocalDateTime;

public record Session(String account, Target target, LocalDateTime start, LocalDateTime end, boolean continued,
        int port) {
    public enum Kind {
        SERVER,
        WORLD
    }

    public record Target(Kind kind, String id) {
        public static final String SINGLEPLAYER = "singleplayer";

        public static Target server(String normalizedHost) {
            return new Target(Kind.SERVER, normalizedHost);
        }

        public static Target world() {
            return new Target(Kind.WORLD, SINGLEPLAYER);
        }
    }

    public Session(String account, Target target, LocalDateTime start, LocalDateTime end) {
        this(account, target, start, end, false);
    }

    public Session(String account, Target target, LocalDateTime start, LocalDateTime end, boolean continued) {
        this(account, target, start, end, continued, 0);
    }

    public Session withAccount(String newAccount) {
        return new Session(newAccount, target, start, end, continued, port);
    }

    public Session withTarget(Target newTarget) {
        return new Session(account, newTarget, start, end, continued, port);
    }

    public Session withStart(LocalDateTime newStart) {
        return new Session(account, target, newStart, end, continued, port);
    }

    public Duration duration() {
        return Duration.between(start, end);
    }
}
