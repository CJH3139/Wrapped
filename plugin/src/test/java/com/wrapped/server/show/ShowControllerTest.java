package com.wrapped.server.show;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wrapped.server.deck.Card;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ShowControllerTest {
    private final List<String> events = new ArrayList<>();
    private final ShowController.Listener listener = new ShowController.Listener() {
        public void cardChanged(int index) {
            events.add("card" + index);
        }

        public void viewerLeft(UUID who) {
            events.add("left");
        }

        public void finished() {
            events.add("finished");
        }
    };
    private final UUID host = UUID.randomUUID();
    private final UUID other = UUID.randomUUID();
    private final List<Card> cards = List.of(new Card.Title("S", 2026, false), new Card.When(3, java.time.DayOfWeek.MONDAY),
            new Card.Summary(List.of()));

    private ShowController party(ShowController.Mode mode) {
        return new ShowController(cards, host, Set.of(host, other), mode, Duration.ofSeconds(8), listener);
    }

    @Test
    void soloAdvanceByViewer() {
        ShowController c = new ShowController(cards, host, Set.of(host), ShowController.Mode.SOLO, Duration.ofSeconds(8),
                listener);
        c.advance(host);
        assertEquals(1, c.index());
        assertEquals(List.of("card1"), events);
    }

    @Test
    void partyHostOnlyHostAdvances() {
        ShowController c = party(ShowController.Mode.PARTY_HOST);
        c.advance(other);
        assertEquals(0, c.index());
        c.advance(host);
        assertEquals(1, c.index());
    }

    @Test
    void partyTimerAdvancesOnTick() {
        ShowController c = party(ShowController.Mode.PARTY_TIMER);
        c.tick(Duration.ofSeconds(7));
        assertEquals(0, c.index());
        c.tick(Duration.ofSeconds(1));
        assertEquals(1, c.index());
    }

    @Test
    void soloTimerIgnored() {
        ShowController c = new ShowController(cards, host, Set.of(host), ShowController.Mode.SOLO, Duration.ofSeconds(8),
                listener);
        c.tick(Duration.ofMinutes(5));
        assertEquals(0, c.index());
        assertTrue(events.isEmpty());
    }

    @Test
    void advancePastLastFinishes() {
        ShowController c = party(ShowController.Mode.PARTY_HOST);
        c.advance(host);
        c.advance(host);
        c.advance(host);
        assertTrue(c.finished());
        assertEquals(List.of("card1", "card2", "finished"), events);
        c.advance(host);
        c.tick(Duration.ofHours(1));
        c.leave(other);
        assertEquals(3, events.size());
    }

    @Test
    void leaveRemovesViewerAndHostLeavingPromotesTimer() {
        ShowController c = party(ShowController.Mode.PARTY_HOST);
        c.leave(host);
        assertEquals(Set.of(other), c.viewers());
        assertEquals(List.of("left"), events);
        c.tick(Duration.ofSeconds(8));
        assertEquals(1, c.index());
        assertFalse(c.finished());
    }

    @Test
    void lastViewerLeavingFinishes() {
        ShowController c = party(ShowController.Mode.PARTY_HOST);
        c.leave(other);
        c.leave(host);
        assertTrue(c.finished());
        assertEquals(List.of("left", "left", "finished"), events);
    }

    @Test
    void leaveOfNonViewerIgnored() {
        ShowController c = party(ShowController.Mode.PARTY_HOST);
        c.leave(UUID.randomUUID());
        assertTrue(events.isEmpty());
    }

    @Test
    void inCardResetsOnChange() {
        ShowController c = party(ShowController.Mode.PARTY_HOST);
        c.tick(Duration.ofSeconds(3));
        assertEquals(Duration.ofSeconds(3), c.inCard());
        c.advance(host);
        assertEquals(Duration.ZERO, c.inCard());
    }
}
