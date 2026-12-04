package com.wrapped.world;

import java.util.HashMap;
import java.util.Map;

public record WorldTally(long mined, long placed, long dealt, long taken, long kills, long deaths,
        Map<String, Long> killedBy, long playTicks) {
    public static final WorldTally ZERO = new WorldTally(0, 0, 0, 0, 0, 0, Map.of(), 0);

    public WorldTally {
        killedBy = killedBy == null ? Map.of() : Map.copyOf(killedBy);
    }

    static WorldTally of(WorldStatsReader.Detailed d) {
        WorldStats s = d.stats();
        return new WorldTally(s.blocksMined(), s.blocksPlaced(), s.damageDealt(), s.damageTaken(), s.mobKills(),
                s.deaths(), d.killedBy(), d.playTicks());
    }

    public WorldTally plus(WorldTally o) {
        Map<String, Long> killers = new HashMap<>(killedBy);
        o.killedBy.forEach((k, v) -> killers.merge(k, v, Long::sum));
        return new WorldTally(mined + o.mined, placed + o.placed, dealt + o.dealt, taken + o.taken, kills + o.kills,
                deaths + o.deaths, killers, playTicks + o.playTicks);
    }

    public static WorldTally sum(Iterable<WorldTally> tallies) {
        WorldTally out = ZERO;
        for (WorldTally t : tallies) {
            out = out.plus(t);
        }
        return out;
    }

    public static Map<String, WorldTally> keepLargest(Iterable<Map<String, WorldTally>> sources) {
        Map<String, WorldTally> out = new HashMap<>();
        for (Map<String, WorldTally> source : sources) {
            source.forEach((world, t) -> out.merge(world, t, (a, b) -> b.moreThan(a) ? b : a));
        }
        return out;
    }

    boolean moreThan(WorldTally o) {
        if (playTicks != o.playTicks) {
            return playTicks > o.playTicks;
        }
        return mined + placed + kills + deaths > o.mined + o.placed + o.kills + o.deaths;
    }

    public WorldStats toStats() {
        return new WorldStats(mined, placed, dealt, taken, kills, deaths, WorldStatsReader.topKiller(killedBy));
    }
}
