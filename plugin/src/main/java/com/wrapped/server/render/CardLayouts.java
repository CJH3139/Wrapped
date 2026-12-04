package com.wrapped.server.render;

import com.wrapped.server.config.CardKind;
import com.wrapped.server.config.PodiumStat;
import com.wrapped.server.data.ServerYear.Ranked;
import com.wrapped.server.deck.Card;
import com.wrapped.server.deck.DeckBuilder;
import com.wrapped.server.deck.Podium;
import com.wrapped.server.pack.PackBuilder;
import com.wrapped.server.render.Element.BlockEl;
import com.wrapped.server.render.Element.HeadEl;
import com.wrapped.server.render.Element.ItemEl;
import com.wrapped.server.render.Element.TextEl;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class CardLayouts {
    public static final int WHITE = 0xFFFFFFFF;
    public static final int DIM = 0x4DFFFFFF;
    public static final int ACCENT = 0xFFFFD84A;
    public static final int PANEL = 0xFF8B8B8B;
    public static final String HINT = "Click to continue  |  Sneak to exit";
    public static final long COUNT_UP_MS = 1500;
    public static final long[] PODIUM_START_MS = {1200, 600, 0};
    public static final long RISE_MS = 400;

    private static final float CHAR_UNITS = 6f * (0.25f / 8f) / 0.45f;
    private static final float LEFT = -8f;
    private static final float WIDTH = 16f;
    private static final float BAR_Y = 4.15f;
    private static final float HINT_Y = -4.1f;
    private static final float[] PODIUM_X = {0f, -4.2f, 4.2f};
    private static final float[] PODIUM_H = {2.6f, 1.9f, 1.3f};
    private static final String[] PODIUM_BLOCK = {"minecraft:gold_block", "minecraft:iron_block",
            "minecraft:copper_block"};
    private static final float PODIUM_W = 3.4f;
    private static final float PODIUM_BASE = -3.4f;
    private static final float ICON_Y = 2.6f;
    private static final float ICON_SCALE = 3f;

    private CardLayouts() {
    }

    public static float textWidth(String text, float scale) {
        return text.length() * CHAR_UNITS * scale;
    }

    public static List<Element> layout(Card card, int index, int count, Style style, Duration inCard) {
        long ms = inCard.toMillis();
        List<Element> out = new ArrayList<>();
        out.add(style.background(kind(card)));
        bar(out, index, count);
        if (card instanceof Card.Title c) {
            title(out, c, style);
        } else if (card instanceof Card.TotalHours c) {
            totalHours(out, c, style, ms);
        } else if (card instanceof Card.Crowd c) {
            crowd(out, c, style);
        } else if (card instanceof Card.When c) {
            when(out, c, style);
        } else if (card instanceof Card.PodiumCard c) {
            podium(out, c.podium(), style, ms);
        } else if (card instanceof Card.Totals c) {
            totals(out, c);
        } else if (card instanceof Card.Loyal c) {
            loyal(out, c, style);
        } else if (card instanceof Card.Summary c) {
            summary(out, c, style);
        }
        out.add(text("hint", HINT, 0, HINT_Y, 0.8f, DIM, Style.DEFAULT_FONT));
        return out;
    }

    private static CardKind kind(Card card) {
        if (card instanceof Card.Title) {
            return CardKind.TITLE;
        } else if (card instanceof Card.TotalHours) {
            return CardKind.TOTAL_HOURS;
        } else if (card instanceof Card.Crowd) {
            return CardKind.CROWD;
        } else if (card instanceof Card.When) {
            return CardKind.WHEN;
        } else if (card instanceof Card.PodiumCard) {
            return CardKind.PODIUMS;
        } else if (card instanceof Card.Totals) {
            return CardKind.TOTALS;
        } else if (card instanceof Card.Loyal) {
            return CardKind.LOYAL;
        }
        return CardKind.SUMMARY;
    }

    private static TextEl text(String key, String text, float x, float y, float scale, int color, String font) {
        return new TextEl(key, text, x, y, scale, color, true, font, 0);
    }

    private static String number(long value) {
        return String.format(Locale.ROOT, "%,d", value);
    }

    static String formatValue(PodiumStat stat, long value) {
        return switch (stat) {
            case HOURS -> Math.round(value / 60.0) + "h";
            case LONGEST_SESSION -> value < 60 ? value + "m" : value / 60 + "h " + value % 60 + "m";
            case DISTANCE -> {
                double km = value / 100000.0;
                yield km < 100 && Math.round(km * 10) < 1000 ? String.format(Locale.ROOT, "%.1f km", km)
                        : number(Math.round(km)) + " km";
            }
            case BLOCKS_MINED, MOB_KILLS, CHAT, DEATHS -> number(value);
        };
    }

    private static void bar(List<Element> out, int index, int count) {
        float gap = 0.15f;
        float margin = 0.6f;
        float segment = (WIDTH - 2 * margin - gap * (count - 1)) / count;
        int spaces = Math.max(1, Math.round(segment / textWidth(" ", 1f)));
        String fill = " ".repeat(spaces);
        for (int i = 0; i < count; i++) {
            int color = i <= index ? WHITE : DIM;
            float x = LEFT + margin + segment / 2 + i * (segment + gap);
            out.add(new TextEl("bar." + i, fill, x, BAR_Y, 1f, color, false, Style.DEFAULT_FONT, color));
        }
    }

    private static void title(List<Element> out, Card.Title c, Style style) {
        if (c.hasIcon()) {
            out.add(new TextEl("icon", String.valueOf(PackBuilder.SERVER_ICON), 0, ICON_Y, ICON_SCALE, WHITE, false,
                    PackStyle.BG_FONT, 0));
        } else {
            out.add(new TextEl("icon", "", 0, ICON_Y, 0f, WHITE, false, Style.DEFAULT_FONT, 0));
        }
        out.add(text("title", c.server() + " Wrapped " + c.year(), 0, 0.4f, 3f, ACCENT, style.bigFont()));
    }

    private static void totalHours(List<Element> out, Card.TotalHours c, Style style, long ms) {
        long hours = Math.round(c.minutes() / 60.0);
        out.add(text("lead", "Together you played", 0, 2.4f, 1.6f, WHITE, Style.DEFAULT_FONT));
        out.add(text("number", number(Motion.countUp(hours, ms, COUNT_UP_MS)), 0, 0.6f, 5f, WHITE, style.bigFont()));
        out.add(text("unit", hours == 1 ? "hour" : "hours", 0, -1.2f, 2f, ACCENT, Style.DEFAULT_FONT));
        out.add(text("comparison", c.comparison(), 0, -2.3f, 1.2f, WHITE, Style.DEFAULT_FONT));
        if (c.since() != null) {
            out.add(text("label", DeckBuilder.sinceLabel(c.since()), 0, -3f, 1.1f, WHITE, Style.DEFAULT_FONT));
        }
    }

    private static void crowd(List<Element> out, Card.Crowd c, Style style) {
        out.add(text("number", number(c.unique()) + " players", 0, 1.6f, 3.4f, WHITE, style.bigFont()));
        out.add(text("fresh", number(c.fresh()) + " new this year", 0, 0f, 1.8f, ACCENT, Style.DEFAULT_FONT));
        if (c.peakDay() != null) {
            out.add(text("peak", "Busiest day: " + day(c.peakDay()) + " with " + number(c.peakOnline()) + " online",
                    0, -1.6f, 1.3f, WHITE, Style.DEFAULT_FONT));
        }
    }

    private static String day(LocalDate date) {
        return date.getMonth().getDisplayName(TextStyle.SHORT, Locale.ENGLISH) + " " + date.getDayOfMonth();
    }

    private static void when(List<Element> out, Card.When c, Style style) {
        out.add(text("lead", "Prime time", 0, 2.2f, 1.8f, WHITE, Style.DEFAULT_FONT));
        out.add(text("number", String.format(Locale.ROOT, "%02d:00", c.hour()), 0, 0.4f, 5f, WHITE, style.bigFont()));
        if (c.day() != null) {
            out.add(text("day", c.day().getDisplayName(TextStyle.FULL, Locale.ENGLISH) + "s", 0, -1.6f, 2f, ACCENT,
                    Style.DEFAULT_FONT));
        }
    }

    private static void podium(List<Element> out, Podium p, Style style, long ms) {
        out.add(text("title", p.title(), 0, 3.3f, 2.2f, ACCENT, style.bigFont()));
        if (!p.label().isEmpty()) {
            out.add(text("label", p.label(), 0, 2.6f, 1.1f, WHITE, Style.DEFAULT_FONT));
        }
        for (int i = 0; i < 3 && i < p.entries().size(); i++) {
            podiumSlot(out, p.stat(), i, p.entries().get(i), ms);
        }
    }

    private static void podiumSlot(List<Element> out, PodiumStat stat, int i, Ranked r, long ms) {
        String key = "podium." + (i + 1);
        boolean visible = ms >= PODIUM_START_MS[i];
        float x = PODIUM_X[i];
        float h = PODIUM_H[i];
        if (i == 0) {
            h = Motion.lerp(PODIUM_H[1] + 0.1f, h, Motion.easeOut(Motion.progress(ms, PODIUM_START_MS[0], RISE_MS)));
        }
        if (!visible) {
            h = 0f;
        }
        float top = PODIUM_BASE + h;
        float nameScale = visible ? Math.min(1.4f, (PODIUM_W - 0.3f) / textWidth(r.name(), 1f)) : 0f;
        float valueScale = visible ? 1f : 0f;
        float headScale = visible ? 0.8f : 0f;
        int nameColor = i == 0 ? ACCENT : WHITE;
        out.add(new BlockEl(key + ".block", PODIUM_BLOCK[i], x, PODIUM_BASE + h / 2, visible ? PODIUM_W : 0f, h));
        out.add(new HeadEl(key + ".head", r.uuid(), r.name(), x, top + 0.95f, headScale));
        out.add(new TextEl(key + ".name", r.name(), x, top - 0.5f, nameScale, nameColor, true, Style.DEFAULT_FONT, 0));
        out.add(new TextEl(key + ".value", formatValue(stat, r.value()), x, top - 1.05f, valueScale, WHITE, true,
                Style.DEFAULT_FONT, 0));
    }

    private static void totals(List<Element> out, Card.Totals c) {
        String[] icons = {"minecraft:diamond", "minecraft:skeleton_skull", "minecraft:iron_sword"};
        String[] values = {number(c.diamonds()), number(c.deaths()), c.killer()};
        String[] labels = {"diamonds", "deaths", "top killer"};
        for (int i = 0; i < 3; i++) {
            float x = (i - 1) * 5.2f;
            out.add(new TextEl("panel." + i, values[i] + "\n" + labels[i], x, -0.2f, 1.8f, WHITE, true,
                    Style.DEFAULT_FONT, PANEL));
            out.add(new ItemEl("panel." + i + ".icon", icons[i], x, 1.9f, 0.9f));
        }
        if (c.allTime()) {
            out.add(text("label", "all time", 0, -2.6f, 1.1f, WHITE, Style.DEFAULT_FONT));
        }
    }

    private static void loyal(List<Element> out, Card.Loyal c, Style style) {
        Ranked top = c.top();
        out.add(text("lead", "Most loyal", 0, 3.2f, 1.8f, ACCENT, Style.DEFAULT_FONT));
        out.add(new HeadEl("head", top.uuid(), top.name(), 0, 1.4f, 1.0f));
        out.add(text("name", top.name(), 0, -0.6f, 2.6f, WHITE, style.bigFont()));
        out.add(text("days", number(top.value()) + " days in a row", 0, -1.8f, 1.5f, WHITE, Style.DEFAULT_FONT));
    }

    private static void summary(List<Element> out, Card.Summary c, Style style) {
        out.add(text("title", "The winners", 0, 3.1f, 2.2f, ACCENT, style.bigFont()));
        List<Podium> winners = c.winners();
        for (int i = 0; i < winners.size(); i++) {
            float x = (i % 2 == 0 ? -1 : 1) * 3.9f;
            float y = 1.8f - (i / 2) * 1.5f;
            Podium p = winners.get(i);
            String name = p.entries().isEmpty() ? "-" : p.entries().get(0).name();
            out.add(text("summary." + i + ".title", p.label().isEmpty() ? p.title() : p.title() + " (" + p.label() + ")", x, y, 1.1f, WHITE, Style.DEFAULT_FONT));
            out.add(text("summary." + i + ".name", name, x, y - 0.55f, 1.4f, ACCENT, Style.DEFAULT_FONT));
        }
    }
}
