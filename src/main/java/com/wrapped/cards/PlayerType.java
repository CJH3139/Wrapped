package com.wrapped.cards;

import com.wrapped.stats.ServerStat;
import com.wrapped.stats.YearStats;
import com.wrapped.world.WorldStats;
import java.time.Duration;
import java.util.Optional;

public enum PlayerType {
    SERVER_HOPPER,
    LOYAL_REGULAR,
    NIGHT_OWL,
    CHATTERBOX,
    BUILDER,
    MINER,
    EXPLORER;

    static final int HOPPER_MIN_SERVERS = 10;
    static final Duration HOPPER_MIN_SERVER_TIME = Duration.ofHours(1);
    static final double HOPPER_MAX_TOP_SHARE = 0.5;
    static final double LOYAL_MIN_TOP_SHARE = 0.6;
    static final int CHATTERBOX_MIN_MESSAGES = 100;
    static final double CHATTERBOX_MIN_PER_HOUR = 6.0;
    static final long BLOCKS_MIN = 1000;
    static final double NIGHT_OWL_MIN_SHARE = 0.4;

    static double nightShare(long[] secondsByHour) {
        long total = 0;
        long night = 0;
        for (int h = 0; h < secondsByHour.length; h++) {
            total += secondsByHour[h];
            if (h >= 22 || h <= 3) {
                night += secondsByHour[h];
            }
        }
        return total <= 0 ? 0 : (double) night / total;
    }

    static boolean chatty(int messages, double seconds) {
        return messages >= CHATTERBOX_MIN_MESSAGES && seconds > 0
                && messages / (seconds / 3600.0) >= CHATTERBOX_MIN_PER_HOUR;
    }

    static long playedServers(YearStats stats) {
        return stats.serversByTime().stream()
                .filter(s -> s.time().compareTo(HOPPER_MIN_SERVER_TIME) >= 0)
                .count();
    }

    public static PlayerType classify(YearStats stats, Optional<WorldStats> world) {
        if (nightShare(stats.secondsByHour()) >= NIGHT_OWL_MIN_SHARE) {
            return NIGHT_OWL;
        }
        double total = stats.totalTime().toSeconds();
        if (chatty(stats.messagesSent(), total)) {
            return CHATTERBOX;
        }
        Optional<ServerStat> top = stats.serversByTime().stream().findFirst();
        double topShare = total <= 0 ? 0 : top.map(s -> s.time().toSeconds() / total).orElse(0.0);
        if (playedServers(stats) >= HOPPER_MIN_SERVERS && topShare < HOPPER_MAX_TOP_SHARE) {
            return SERVER_HOPPER;
        }
        if (top.isPresent() && topShare >= LOYAL_MIN_TOP_SHARE) {
            return LOYAL_REGULAR;
        }
        if (world.isPresent()) {
            WorldStats w = world.get();
            if (w.blocksPlaced() >= BLOCKS_MIN && w.blocksPlaced() > w.blocksMined()) {
                return BUILDER;
            }
            if (w.blocksMined() >= BLOCKS_MIN) {
                return MINER;
            }
        }
        return EXPLORER;
    }
}
