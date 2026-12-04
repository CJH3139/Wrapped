package com.wrapped.server.deck;

import com.wrapped.server.config.CardKind;
import com.wrapped.server.config.PodiumStat;
import com.wrapped.server.config.WrappedConfig;
import com.wrapped.server.data.ServerYear;
import com.wrapped.server.data.ServerYear.Source;
import com.wrapped.server.data.ServerYear.Stat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class DeckBuilder {
    private static final DateTimeFormatter SHORT_DATE = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH);

    private DeckBuilder() {
    }

    public static List<Card> build(ServerYear y, WrappedConfig c) {
        List<Card> deck = new ArrayList<>();
        for (CardKind kind : c.cards()) {
            switch (kind) {
                case TITLE -> deck.add(new Card.Title(c.serverName(), y.year(), false));
                case TOTAL_HOURS -> {
                    if (y.hours().total() > 0) {
                        deck.add(new Card.TotalHours(y.hours().total(), Comparisons.hours(y.hours().total()),
                                y.hours().since()));
                    }
                }
                case CROWD -> {
                    if (y.uniquePlayers() > 0 && y.peakDay() != null) {
                        deck.add(new Card.Crowd(y.uniquePlayers(), y.newPlayers(), y.peakDay(), y.peakOnline()));
                    }
                }
                case WHEN -> {
                    if (y.peakOnline() > 0 && y.peakDay() != null && y.busiestDay() != null) {
                        deck.add(new Card.When(y.busiestHour(), y.busiestDay()));
                    }
                }
                case PODIUMS -> {
                    for (Podium podium : podiums(y, c)) {
                        deck.add(new Card.PodiumCard(podium));
                    }
                }
                case TOTALS -> {
                    boolean noKiller = y.topKillerMob() == null || y.topKillerMob().isEmpty();
                    if (y.diamondsMined() != 0 || y.totalDeaths() != 0 || !noKiller) {
                        deck.add(new Card.Totals(y.diamondsMined(), y.totalDeaths(), y.topKillerMob(),
                                y.blocksMined().source() == Source.STATS_ALL_TIME));
                    }
                }
                case LOYAL -> {
                    if (!y.streak().top().isEmpty()) {
                        deck.add(new Card.Loyal(y.streak().top().get(0)));
                    }
                }
                case SUMMARY -> {
                    List<Podium> shown = podiums(y, c);
                    if (!shown.isEmpty()) {
                        deck.add(new Card.Summary(shown));
                    }
                }
            }
        }
        return deck;
    }

    public static boolean isEmpty(List<Card> deck) {
        return deck.stream().allMatch(card -> card instanceof Card.Title);
    }

    private static List<Podium> podiums(ServerYear y, WrappedConfig c) {
        List<Podium> result = new ArrayList<>();
        for (PodiumStat stat : c.podiums()) {
            Stat s = statOf(y, stat);
            if (!s.top().isEmpty()) {
                result.add(new Podium(stat, c.statNames().get(stat), s.top(), label(s)));
            }
        }
        return result;
    }

    private static Stat statOf(ServerYear y, PodiumStat stat) {
        return switch (stat) {
            case HOURS -> y.hours();
            case LONGEST_SESSION -> y.longestSession();
            case BLOCKS_MINED -> y.blocksMined();
            case MOB_KILLS -> y.mobKills();
            case DISTANCE -> y.distance();
            case CHAT -> y.chat();
            case DEATHS -> y.deaths();
        };
    }

    private static String label(Stat s) {
        if (s.source() == Source.STATS_ALL_TIME) {
            return "all time";
        }
        return sinceLabel(s.since());
    }

    public static String sinceLabel(LocalDate since) {
        return since == null ? "" : "since " + SHORT_DATE.format(since);
    }
}
