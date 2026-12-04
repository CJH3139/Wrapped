package com.wrapped.server.bukkit;

import com.wrapped.server.deck.Card;
import com.wrapped.server.show.ShowController;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

final class Show {
    final List<Card> cards;
    final UUID host;
    final ShowController.Mode mode;
    final Duration cardTime;
    final Set<UUID> members = new LinkedHashSet<>();
    ShowController controller;

    Show(List<Card> cards, UUID host, ShowController.Mode mode, Duration cardTime) {
        this.cards = List.copyOf(cards);
        this.host = host;
        this.mode = mode;
        this.cardTime = cardTime;
    }
}
