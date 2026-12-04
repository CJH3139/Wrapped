package com.wrapped.server.data;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public final class LiveSessions {
    private record Open(String name, LocalDateTime start) {
    }

    private final Map<UUID, Open> open = new HashMap<>();

    public void open(UUID id, String name, LocalDateTime at) {
        open.putIfAbsent(id, new Open(name, at));
    }

    public Optional<Session> close(UUID id, LocalDateTime at) {
        Open o = open.remove(id);
        if (o == null || at.isBefore(o.start())) {
            return Optional.empty();
        }
        return Optional.of(new Session(id, o.name(), o.start(), at));
    }

    public List<Session> closeAll(LocalDateTime at) {
        List<Session> out = new ArrayList<>();
        for (UUID id : new ArrayList<>(open.keySet())) {
            close(id, at).ifPresent(out::add);
        }
        return out;
    }

    public int size() {
        return open.size();
    }
}
