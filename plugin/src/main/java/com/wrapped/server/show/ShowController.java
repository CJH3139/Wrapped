package com.wrapped.server.show;

import com.wrapped.server.deck.Card;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public final class ShowController {
    public enum Mode { SOLO, PARTY_HOST, PARTY_TIMER }

    public interface Listener {
        void cardChanged(int index);

        void viewerLeft(UUID who);

        void finished();
    }

    private final List<Card> cards;
    private final UUID host;
    private final Set<UUID> viewers;
    private final Duration cardTime;
    private final Listener listener;
    private Mode mode;
    private int index;
    private Duration inCard = Duration.ZERO;
    private boolean finished;

    public ShowController(List<Card> cards, UUID host, Set<UUID> viewers, Mode mode, Duration cardTime,
            Listener listener) {
        this.cards = List.copyOf(cards);
        this.host = host;
        this.viewers = new LinkedHashSet<>(viewers);
        this.mode = mode;
        this.cardTime = cardTime;
        this.listener = listener;
    }

    public void advance(UUID by) {
        if (finished || !allowed(by)) {
            return;
        }
        next();
    }

    public void tick(Duration elapsed) {
        if (finished) {
            return;
        }
        inCard = inCard.plus(elapsed);
        if (mode == Mode.PARTY_TIMER && inCard.compareTo(cardTime) >= 0) {
            next();
        }
    }

    public void leave(UUID who) {
        if (finished || !viewers.remove(who)) {
            return;
        }
        if (mode == Mode.PARTY_HOST && who.equals(host)) {
            mode = Mode.PARTY_TIMER;
        }
        listener.viewerLeft(who);
        if (viewers.isEmpty()) {
            finish();
        }
    }

    public int index() {
        return index;
    }

    public Duration inCard() {
        return inCard;
    }

    public Set<UUID> viewers() {
        return Set.copyOf(viewers);
    }

    public boolean finished() {
        return finished;
    }

    private boolean allowed(UUID by) {
        return switch (mode) {
            case SOLO -> viewers.contains(by);
            case PARTY_HOST -> by.equals(host);
            case PARTY_TIMER -> false;
        };
    }

    private void next() {
        if (index + 1 >= cards.size()) {
            finish();
            return;
        }
        index++;
        inCard = Duration.ZERO;
        listener.cardChanged(index);
    }

    private void finish() {
        finished = true;
        listener.finished();
    }
}
