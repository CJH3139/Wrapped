package com.wrapped.server.deck;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wrapped.server.config.Access;
import com.wrapped.server.config.CardKind;
import com.wrapped.server.config.PackMode;
import com.wrapped.server.config.PartyAdvance;
import com.wrapped.server.config.PodiumStat;
import com.wrapped.server.config.WrappedConfig;
import com.wrapped.server.data.ServerYear;
import com.wrapped.server.data.ServerYear.Ranked;
import com.wrapped.server.data.ServerYear.Source;
import com.wrapped.server.data.ServerYear.Stat;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class DeckBuilderTest {
    private static final Ranked ALICE = new Ranked(UUID.randomUUID(), "Alice", 10);

    private static Stat stat(Source source, LocalDate since, Ranked... top) {
        return new Stat(List.of(top), top.length == 0 ? 0 : 100, source, since);
    }

    private static Stat empty() {
        return stat(Source.LOGS, null);
    }

    private static ServerYear year(Stat hours, Stat blocks, long unique, int peak) {
        return new ServerYear(2026, hours, empty(), blocks, empty(), empty(), empty(), empty(), stat(Source.LOGS, null, ALICE),
                unique, 3, LocalDate.of(2026, 5, 1), peak, 20, DayOfWeek.SATURDAY, 5, 7, "zombie",
                LocalDate.of(2026, 1, 1));
    }

    private static ServerYear full() {
        return year(stat(Source.LOGS, null, ALICE), stat(Source.STATS_EXACT, null, ALICE), 12, 4);
    }

    private static WrappedConfig config(List<CardKind> cards, List<PodiumStat> podiums) {
        Map<PodiumStat, String> names = new EnumMap<>(PodiumStat.class);
        for (PodiumStat s : PodiumStat.values()) {
            names.put(s, s.name());
        }
        return new WrappedConfig(Access.OP, cards, podiums, Set.of(), Set.of(), names, "Srv", PackMode.AUTO, 8178, "",
                Duration.ofSeconds(30), false, PartyAdvance.HOST, Duration.ofSeconds(8));
    }

    private static WrappedConfig all() {
        return config(List.of(CardKind.values()), List.of(PodiumStat.HOURS, PodiumStat.BLOCKS_MINED));
    }

    @Test
    void orderFollowsConfig() {
        WrappedConfig c = config(List.of(CardKind.SUMMARY, CardKind.TITLE, CardKind.CROWD),
                List.of(PodiumStat.HOURS));
        List<Card> deck = DeckBuilder.build(full(), c);
        assertEquals(3, deck.size());
        assertTrue(deck.get(0) instanceof Card.Summary);
        assertTrue(deck.get(1) instanceof Card.Title);
        assertTrue(deck.get(2) instanceof Card.Crowd);
    }

    @Test
    void fullDeckHasExpectedShape() {
        List<Card> deck = DeckBuilder.build(full(), all());
        assertEquals(9, deck.size());
        assertEquals(new Card.Title("Srv", 2026, false), deck.get(0));
        assertEquals(new Card.Totals(5, 7, "zombie", false), deck.get(6));
        assertEquals(new Card.Loyal(ALICE), deck.get(7));
        assertEquals(2, ((Card.Summary) deck.get(8)).winners().size());
    }

    @Test
    void disabledCardsSkipped() {
        List<Card> deck = DeckBuilder.build(full(), config(List.of(CardKind.TITLE), List.of(PodiumStat.HOURS)));
        assertEquals(1, deck.size());
    }

    @Test
    void podiumWithNoEntriesSkipped() {
        WrappedConfig c = config(List.of(CardKind.PODIUMS), List.of(PodiumStat.HOURS, PodiumStat.CHAT));
        List<Card> deck = DeckBuilder.build(full(), c);
        assertEquals(1, deck.size());
        assertEquals(PodiumStat.HOURS, ((Card.PodiumCard) deck.get(0)).podium().stat());
    }

    @Test
    void summarySkippedWhenNoPodiums() {
        WrappedConfig c = config(List.of(CardKind.SUMMARY), List.of(PodiumStat.CHAT));
        assertTrue(DeckBuilder.build(full(), c).isEmpty());
    }

    @Test
    void labelAllTimeForStatsAllTime() {
        ServerYear y = year(empty(), stat(Source.STATS_ALL_TIME, null, ALICE), 12, 4);
        WrappedConfig c = config(List.of(CardKind.PODIUMS, CardKind.TOTALS), List.of(PodiumStat.BLOCKS_MINED));
        List<Card> deck = DeckBuilder.build(y, c);
        assertEquals("all time", ((Card.PodiumCard) deck.get(0)).podium().label());
        assertTrue(((Card.Totals) deck.get(1)).allTime());
    }

    @Test
    void labelSinceFormatsShortDate() {
        ServerYear y = year(stat(Source.LOGS, LocalDate.of(2026, 3, 4), ALICE), empty(), 12, 4);
        WrappedConfig c = config(List.of(CardKind.PODIUMS, CardKind.TOTAL_HOURS), List.of(PodiumStat.HOURS));
        List<Card> deck = DeckBuilder.build(y, c);
        assertEquals("since Mar 4", ((Card.PodiumCard) deck.get(0)).podium().label());
        assertEquals(LocalDate.of(2026, 3, 4), ((Card.TotalHours) deck.get(1)).since());
    }

    @Test
    void labelEmptyWhenFullYear() {
        List<Card> deck = DeckBuilder.build(full(), config(List.of(CardKind.PODIUMS), List.of(PodiumStat.HOURS)));
        assertEquals("", ((Card.PodiumCard) deck.get(0)).podium().label());
    }

    @Test
    void podiumTitleComesFromStatNames() {
        List<Card> deck = DeckBuilder.build(full(), config(List.of(CardKind.PODIUMS), List.of(PodiumStat.HOURS)));
        assertEquals("HOURS", ((Card.PodiumCard) deck.get(0)).podium().title());
    }

    @Test
    void titleUsesConfigName() {
        List<Card> deck = DeckBuilder.build(full(), config(List.of(CardKind.TITLE), List.of()));
        assertEquals("Srv", ((Card.Title) deck.get(0)).server());
        assertEquals(2026, ((Card.Title) deck.get(0)).year());
    }

    @Test
    void crowdSkippedWhenNoPlayers() {
        ServerYear y = year(empty(), empty(), 0, 0);
        assertTrue(DeckBuilder.build(y, config(List.of(CardKind.CROWD), List.of())).isEmpty());
    }

    @Test
    void whenSkippedWhenNobodyWasEverOnline() {
        ServerYear y = year(empty(), empty(), 0, 0);
        assertTrue(DeckBuilder.build(y, config(List.of(CardKind.WHEN), List.of())).isEmpty());
    }

    @Test
    void totalHoursAndTotalsAndLoyalSkippedWhenEmpty() {
        ServerYear y = new ServerYear(2026, empty(), empty(), empty(), empty(), empty(), empty(), empty(), empty(), 0, 0,
                null, 0, 0, null, 0, 0, null, null);
        WrappedConfig c = config(List.of(CardKind.TOTAL_HOURS, CardKind.TOTALS, CardKind.LOYAL), List.of());
        assertTrue(DeckBuilder.build(y, c).isEmpty());
    }

    @Test
    void crowdAndWhenSkippedWithoutPeakDay() {
        ServerYear y = new ServerYear(2026, empty(), empty(), empty(), empty(), empty(), empty(), empty(), empty(), 1, 1,
                null, 0, 0, null, 0, 0, "", null);
        assertTrue(DeckBuilder.build(y, config(List.of(CardKind.CROWD, CardKind.WHEN), List.of())).isEmpty());
        ServerYear odd = new ServerYear(2026, empty(), empty(), empty(), empty(), empty(), empty(), empty(), empty(), 1,
                1, null, 2, 5, DayOfWeek.MONDAY, 0, 0, "", null);
        assertTrue(DeckBuilder.build(odd, config(List.of(CardKind.CROWD, CardKind.WHEN), List.of())).isEmpty());
    }

    @Test
    void titleOnlyDeckCountsAsEmpty() {
        ServerYear y = new ServerYear(2026, empty(), empty(), empty(), empty(), empty(), empty(), empty(), empty(), 0, 0,
                null, 0, 0, null, 0, 0, "", null);
        List<Card> deck = DeckBuilder.build(y, all());
        assertEquals(1, deck.size());
        assertTrue(DeckBuilder.isEmpty(deck));
        assertTrue(DeckBuilder.isEmpty(List.of()));
        assertFalse(DeckBuilder.isEmpty(DeckBuilder.build(full(), all())));
    }
}
