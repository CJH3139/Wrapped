package com.wrapped.server.deck;

import com.wrapped.server.config.PodiumStat;
import com.wrapped.server.data.ServerYear.Ranked;
import java.util.List;

public record Podium(PodiumStat stat, String title, List<Ranked> entries, String label) {
}
