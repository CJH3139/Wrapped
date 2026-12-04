package com.wrapped.server.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wrapped.server.config.CardKind;
import com.wrapped.server.config.PodiumStat;
import com.wrapped.server.data.ServerYear.Ranked;
import com.wrapped.server.deck.Card;
import com.wrapped.server.deck.Podium;
import com.wrapped.server.pack.PackBuilder;
import com.wrapped.server.render.Element.BackgroundEl;
import com.wrapped.server.render.Element.BlockEl;
import com.wrapped.server.render.Element.HeadEl;
import com.wrapped.server.render.Element.TextEl;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CardLayoutsTest {
    private static Ranked ranked(String name, long value) {
        return new Ranked(UUID.randomUUID(), name, value);
    }

    private static Podium podium(Ranked... entries) {
        return new Podium(PodiumStat.HOURS, "Most hours", List.of(entries), "all time");
    }

    private static List<Card> allCards() {
        Podium p = podium(ranked("Alice", 100), ranked("Bob", 50), ranked("Cy", 10));
        return List.of(new Card.Title("Srv", 2026, false), new Card.TotalHours(4388 * 60, "that's 182 days nonstop", null),
                new Card.Crowd(12, 4, LocalDate.of(2026, 5, 1), 7), new Card.When(21, DayOfWeek.SATURDAY),
                new Card.PodiumCard(p), new Card.Totals(1200, 33, "zombie", true), new Card.Loyal(ranked("Alice", 14)),
                new Card.Summary(List.of(p, podium())));
    }

    private static List<Element> layout(Card card, int index, int count, Style style, long ms) {
        return CardLayouts.layout(card, index, count, style, Duration.ofMillis(ms));
    }

    private static TextEl text(List<Element> els, String key) {
        return els.stream().filter(e -> e.key().equals(key)).map(e -> (TextEl) e).findFirst().orElseThrow();
    }

    private static BlockEl block(List<Element> els, String key) {
        return els.stream().filter(e -> e.key().equals(key)).map(e -> (BlockEl) e).findFirst().orElseThrow();
    }

    private static HeadEl head(List<Element> els, String key) {
        return els.stream().filter(e -> e.key().equals(key)).map(e -> (HeadEl) e).findFirst().orElseThrow();
    }

    private static Set<String> keys(List<Element> els) {
        Set<String> keys = new HashSet<>();
        for (Element e : els) {
            assertTrue(keys.add(e.key()), "duplicate key " + e.key());
        }
        return keys;
    }

    @Test
    void everyCardHasBackgroundAndProgressBar() {
        for (Style style : List.of(new PackStyle(), new PlainStyle())) {
            List<Card> cards = allCards();
            for (int i = 0; i < cards.size(); i++) {
                List<Element> els = layout(cards.get(i), i, cards.size(), style, 0);
                assertEquals(1, els.stream().filter(e -> e instanceof BackgroundEl).count());
                for (int b = 0; b < cards.size(); b++) {
                    TextEl seg = text(els, "bar." + b);
                    assertEquals(b <= i ? 0xFFFFFFFF : 0x4DFFFFFF, seg.argbColor());
                    assertEquals(seg.argbColor(), seg.argbBackground());
                }
                assertFalse(keys(els).contains("bar." + cards.size()));
            }
        }
    }

    @Test
    void keysStableAcrossTicks() {
        List<Card> cards = allCards();
        for (int i = 0; i < cards.size(); i++) {
            assertEquals(keys(layout(cards.get(i), i, cards.size(), new PackStyle(), 0)),
                    keys(layout(cards.get(i), i, cards.size(), new PackStyle(), 2000)));
        }
    }

    @Test
    void countUpReachesValue() {
        Card card = new Card.TotalHours(4388 * 60, "x", null);
        assertEquals("0", text(layout(card, 0, 1, new PackStyle(), 0), "number").text());
        assertEquals("4,388", text(layout(card, 0, 1, new PackStyle(), 1500), "number").text());
        assertEquals("4,388", text(layout(card, 0, 1, new PackStyle(), 5000), "number").text());
    }

    @Test
    void podiumRevealOrder() {
        Card card = new Card.PodiumCard(podium(ranked("Alice", 100), ranked("Bob", 50), ranked("Cy", 10)));
        List<Element> t0 = layout(card, 0, 1, new PackStyle(), 0);
        assertTrue(text(t0, "podium.3.name").scale() > 0);
        assertEquals(0f, text(t0, "podium.2.name").scale());
        assertEquals(0f, text(t0, "podium.1.name").scale());
        assertEquals(0f, head(t0, "podium.2.head").scale());
        assertEquals(0f, block(t0, "podium.1.block").h());

        List<Element> t1 = layout(card, 0, 1, new PackStyle(), 600);
        assertTrue(text(t1, "podium.2.name").scale() > 0);
        assertEquals(0f, text(t1, "podium.1.name").scale());

        List<Element> t2 = layout(card, 0, 1, new PackStyle(), 1200);
        for (int rank = 1; rank <= 3; rank++) {
            BlockEl b = block(t2, "podium." + rank + ".block");
            HeadEl h = head(t2, "podium." + rank + ".head");
            assertTrue(h.scale() > 0);
            assertTrue(h.y() > b.y() + b.h() / 2);
        }
        assertTrue(block(t2, "podium.1.block").h() > block(t2, "podium.2.block").h());
        assertTrue(block(t2, "podium.2.block").h() > block(t2, "podium.3.block").h());
        assertEquals(0xFFFFD84A, text(t2, "podium.1.name").argbColor());
        assertEquals(0xFFFFFFFF, text(t2, "podium.2.name").argbColor());
        assertEquals(0xFFFFFFFF, text(t2, "podium.3.name").argbColor());
        assertTrue(block(layout(card, 0, 1, new PackStyle(), 2000), "podium.1.block").h()
                > block(t2, "podium.1.block").h());
    }

    @Test
    void podiumWithTwoEntries() {
        Card card = new Card.PodiumCard(podium(ranked("Alice", 100), ranked("Bob", 50)));
        List<Element> els = layout(card, 0, 1, new PlainStyle(), 2000);
        assertTrue(keys(els).stream().noneMatch(k -> k.startsWith("podium.3")));
        assertTrue(keys(els).contains("podium.2.name"));
    }

    @Test
    void plainStyleHasNoCustomFont() {
        List<Card> cards = allCards();
        for (int i = 0; i < cards.size(); i++) {
            for (Element e : layout(cards.get(i), i, cards.size(), new PlainStyle(), 2000)) {
                if (e instanceof TextEl t) {
                    assertEquals("minecraft:default", t.font());
                }
                if (e instanceof BackgroundEl b) {
                    assertEquals("", b.glyph());
                }
            }
        }
    }

    @Test
    void packStyleUsesPrivateUseGlyphs() {
        Set<String> glyphs = new HashSet<>();
        for (CardKind kind : CardKind.values()) {
            String glyph = new PackStyle().background(kind).glyph();
            assertEquals(1, glyph.length());
            assertEquals(0xE000 + kind.ordinal(), glyph.charAt(0));
            glyphs.add(glyph);
        }
        assertEquals(CardKind.values().length, glyphs.size());
        assertEquals("wrapped:big", new PackStyle().bigFont());
        assertEquals("minecraft:default", new PlainStyle().bigFont());
    }

    @Test
    void longNamesFit() {
        Card card = new Card.PodiumCard(podium(ranked("ABCDEFGHIJKLMNOP", 100), ranked("Bob", 50)));
        List<Element> els = layout(card, 0, 1, new PlainStyle(), 2000);
        TextEl name = text(els, "podium.1.name");
        assertTrue(name.scale() < 1f);
        assertTrue(CardLayouts.textWidth(name.text(), name.scale()) <= block(els, "podium.1.block").w());
    }

    @Test
    void numbersUseThousandsSeparators() {
        List<Element> els = layout(new Card.Totals(1234567, 1000, "zombie", false), 0, 1, new PlainStyle(), 0);
        assertTrue(text(els, "panel.0").text().startsWith("1,234,567"));
        assertTrue(text(els, "panel.1").text().startsWith("1,000"));
        assertFalse(keys(els).contains("label"));
    }

    @Test
    void formatValueUsesUnits() {
        assertEquals("123h", CardLayouts.formatValue(PodiumStat.HOURS, 7380));
        assertEquals("2h", CardLayouts.formatValue(PodiumStat.HOURS, 90));
        assertEquals("1h", CardLayouts.formatValue(PodiumStat.HOURS, 89));
        assertEquals("59m", CardLayouts.formatValue(PodiumStat.LONGEST_SESSION, 59));
        assertEquals("1h 0m", CardLayouts.formatValue(PodiumStat.LONGEST_SESSION, 60));
        assertEquals("5h 12m", CardLayouts.formatValue(PodiumStat.LONGEST_SESSION, 312));
        assertEquals("12.4 km", CardLayouts.formatValue(PodiumStat.DISTANCE, 1_240_000));
        assertEquals("99.9 km", CardLayouts.formatValue(PodiumStat.DISTANCE, 9_994_999));
        assertEquals("100 km", CardLayouts.formatValue(PodiumStat.DISTANCE, 9_999_999));
        assertEquals("1,204 km", CardLayouts.formatValue(PodiumStat.DISTANCE, 120_400_000));
        assertEquals("4,388", CardLayouts.formatValue(PodiumStat.BLOCKS_MINED, 4388));
        assertEquals("1,000", CardLayouts.formatValue(PodiumStat.MOB_KILLS, 1000));
        assertEquals("12", CardLayouts.formatValue(PodiumStat.CHAT, 12));
        assertEquals("3", CardLayouts.formatValue(PodiumStat.DEATHS, 3));
    }

    @Test
    void podiumValuesUseStatFormat() {
        Podium p = new Podium(PodiumStat.HOURS, "Hours", List.of(ranked("Alice", 7380)), "");
        List<Element> els = layout(new Card.PodiumCard(p), 0, 1, new PlainStyle(), 2000);
        assertEquals("123h", text(els, "podium.1.value").text());
        assertFalse(keys(els).contains("label"));
    }

    @Test
    void totalHoursShowsSinceLabel() {
        Card card = new Card.TotalHours(600, "x", LocalDate.of(2026, 3, 4));
        assertEquals("since Mar 4", text(layout(card, 0, 1, new PlainStyle(), 0), "label").text());
        assertFalse(keys(layout(new Card.TotalHours(600, "x", null), 0, 1, new PlainStyle(), 0)).contains("label"));
    }

    @Test
    void totalHoursRoundsAndSingularizes() {
        List<Element> rounded = layout(new Card.TotalHours(119, "x", null), 0, 1, new PlainStyle(), 2000);
        assertEquals("2", text(rounded, "number").text());
        assertEquals("hours", text(rounded, "unit").text());
        List<Element> one = layout(new Card.TotalHours(60, "x", null), 0, 1, new PlainStyle(), 2000);
        assertEquals("1", text(one, "number").text());
        assertEquals("hour", text(one, "unit").text());
    }

    @Test
    void summaryAppendsLabel() {
        Podium p = new Podium(PodiumStat.HOURS, "Hours played", List.of(ranked("Alice", 1)), "since Mar 4");
        List<Element> els = layout(new Card.Summary(List.of(p, podium())), 0, 1, new PlainStyle(), 0);
        assertEquals("Hours played (since Mar 4)", text(els, "summary.0.title").text());
        assertEquals("Most hours (all time)", text(els, "summary.1.title").text());
    }

    @Test
    void titleShowsServerIconWhenInPack() {
        TextEl icon = text(layout(new Card.Title("Srv", 2026, true), 0, 1, new PackStyle(), 0), "icon");
        assertEquals(String.valueOf(PackBuilder.SERVER_ICON), icon.text());
        assertEquals(PackStyle.BG_FONT, icon.font());
        assertTrue(icon.scale() > 0f);
        assertTrue(icon.y() > text(layout(new Card.Title("Srv", 2026, true), 0, 1, new PackStyle(), 0), "title").y());
    }

    @Test
    void titleKeepsIconKeyAtScaleZeroWithoutIcon() {
        TextEl icon = text(layout(new Card.Title("Srv", 2026, false), 0, 1, new PlainStyle(), 0), "icon");
        assertEquals(0f, icon.scale());
        assertEquals(Style.DEFAULT_FONT, icon.font());
    }

    @Test
    void crowdAndWhenWithoutDatesDoNotFail() {
        List<Element> crowd = layout(new Card.Crowd(3, 1, null, 0), 0, 1, new PlainStyle(), 2000);
        assertFalse(keys(crowd).contains("peak"));
        List<Element> when = layout(new Card.When(20, null), 0, 1, new PlainStyle(), 2000);
        assertFalse(keys(when).contains("day"));
    }
}
