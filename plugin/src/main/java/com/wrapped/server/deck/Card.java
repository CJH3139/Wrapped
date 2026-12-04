package com.wrapped.server.deck;

import com.wrapped.server.data.ServerYear.Ranked;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;

public sealed interface Card {
    record Title(String server, int year, boolean hasIcon) implements Card {
    }

    record TotalHours(long minutes, String comparison, LocalDate since) implements Card {
    }

    record Crowd(long unique, long fresh, LocalDate peakDay, int peakOnline) implements Card {
    }

    record When(int hour, DayOfWeek day) implements Card {
    }

    record PodiumCard(Podium podium) implements Card {
    }

    record Totals(long diamonds, long deaths, String killer, boolean allTime) implements Card {
    }

    record Loyal(Ranked top) implements Card {
    }

    record Summary(List<Podium> winners) implements Card {
    }
}
