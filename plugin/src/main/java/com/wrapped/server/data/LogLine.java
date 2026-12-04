package com.wrapped.server.data;

import java.time.LocalDateTime;
import java.util.UUID;

public record LogLine(LocalDateTime time, Kind kind, String name, UUID uuid, String text) {
    public enum Kind { UUID, LOGIN, LOGOUT, JOIN, LEAVE, CHAT, START, STOP }
}
