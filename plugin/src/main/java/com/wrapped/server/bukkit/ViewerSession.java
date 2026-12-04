package com.wrapped.server.bukkit;

import com.wrapped.server.render.Style;
import com.wrapped.server.show.ViewerState;
import java.util.UUID;

final class ViewerSession {
    enum Phase { STARTING, WATCHING }

    final UUID id;
    final Show show;
    Phase phase = Phase.STARTING;
    ViewerState state;
    Style style;
    Stage stage;
    long cardStart;
    long lastAdvance;
    int lockedTicks;
    boolean podiumFired;

    ViewerSession(UUID id, Show show, ViewerState state) {
        this.id = id;
        this.show = show;
        this.state = state;
    }
}
