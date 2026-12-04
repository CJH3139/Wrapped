package com.wrapped.server.data;

import java.util.HashMap;
import java.util.Map;

public record StatValues(long blocksMined, long mobKills, long deaths, long distanceCm, long diamondsMined,
        Map<String, Long> killedBy) {
    public static final StatValues ZERO = new StatValues(0, 0, 0, 0, 0, Map.of());

    public StatValues {
        killedBy = Map.copyOf(killedBy);
    }

    public StatValues minus(StatValues o) {
        Map<String, Long> kb = new HashMap<>();
        killedBy.forEach((k, v) -> {
            long d = v - o.killedBy.getOrDefault(k, 0L);
            if (d > 0) {
                kb.put(k, d);
            }
        });
        return new StatValues(floor(blocksMined, o.blocksMined), floor(mobKills, o.mobKills),
                floor(deaths, o.deaths), floor(distanceCm, o.distanceCm), floor(diamondsMined, o.diamondsMined), kb);
    }

    public StatValues plus(StatValues o) {
        Map<String, Long> kb = new HashMap<>(killedBy);
        o.killedBy.forEach((k, v) -> kb.merge(k, v, Long::sum));
        return new StatValues(blocksMined + o.blocksMined, mobKills + o.mobKills, deaths + o.deaths,
                distanceCm + o.distanceCm, diamondsMined + o.diamondsMined, kb);
    }

    private static long floor(long a, long b) {
        return Math.max(0, a - b);
    }
}
