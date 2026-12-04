package com.wrapped.server.config;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public record WrappedConfig(Access access, List<CardKind> cards, List<PodiumStat> podiums, Set<String> excludedNames,
        Set<UUID> excludedUuids, Map<PodiumStat, String> statNames, String serverName, PackMode packMode, int packPort,
        String packUrl, Duration cooldown, boolean partyEnabled, PartyAdvance partyAdvance,
        Duration partyCardSeconds) {
}
