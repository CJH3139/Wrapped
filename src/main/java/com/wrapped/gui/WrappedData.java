package com.wrapped.gui;

import com.wrapped.cards.Card;
import java.util.List;
import java.util.SortedSet;
import java.util.function.IntFunction;

public record WrappedData(SortedSet<Integer> years, SortedSet<Integer> instanceYears,
        IntFunction<List<Card>> instanceDeck, IntFunction<List<Card>> totalDeck) {
    public SortedSet<Integer> years(boolean total) {
        return total ? years : instanceYears;
    }
}
