package com.wrapped.server.show;

import java.util.UUID;

public record ViewerState(UUID uuid, String world, double x, double y, double z, float yaw, float pitch,
        String gameMode, boolean allowFlight, boolean flying, float walkSpeed, float flySpeed) {
}
