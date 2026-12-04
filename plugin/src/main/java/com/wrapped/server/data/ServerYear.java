package com.wrapped.server.data;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record ServerYear(int year, Stat hours, Stat longestSession, Stat blocksMined, Stat mobKills, Stat distance,
        Stat chat, Stat deaths, Stat streak, long uniquePlayers, long newPlayers, LocalDate peakDay, int peakOnline,
        int busiestHour, DayOfWeek busiestDay, long diamondsMined, long totalDeaths, String topKillerMob,
        LocalDate coverageStart) {
    public enum Source { LOGS, LIVE, STATS_EXACT, STATS_ALL_TIME }

    public record Ranked(UUID uuid, String name, long value) {
    }

    public record Stat(List<Ranked> top, long total, Source source, LocalDate since) {
    }
}
