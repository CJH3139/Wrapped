package com.wrapped.cards;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wrapped.stats.ServerStat;
import com.wrapped.stats.YearStats;
import com.wrapped.world.WorldStats;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class PlayerTypeTest {
    private static YearStats stats(List<ServerStat> servers, long[] hours, int messages) {
        return Fixtures.with(Fixtures.base(Duration.ofHours(100), servers, hours), Duration.ofHours(100), messages, 0,
                0);
    }

    private static WorldStats world(long mined, long placed) {
        return new WorldStats(mined, placed, 0, 0, 0, 0, Optional.empty());
    }

    @Test
    void nightOwl() {
        YearStats y = stats(List.of(Fixtures.server("a", 100)), Fixtures.hourly(1, 1000), 0);
        assertEquals(PlayerType.NIGHT_OWL, PlayerType.classify(y, Optional.empty()));
    }

    @Test
    void chatterbox() {
        YearStats y = stats(List.of(Fixtures.server("a", 100)), Fixtures.evenly(), 600);
        assertEquals(PlayerType.CHATTERBOX, PlayerType.classify(y, Optional.empty()));
    }

    @Test
    void manyMessagesOverManyHoursIsNotChatty() {
        YearStats y = Fixtures.with(Fixtures.base(Duration.ofHours(1175), List.of(Fixtures.server("a", 1175)),
                Fixtures.evenly()), Duration.ofHours(1175), 1776, 0, 0);
        assertEquals(PlayerType.LOYAL_REGULAR, PlayerType.classify(y, Optional.empty()));
    }

    @Test
    void chatterboxIsARate() {
        assertTrue(PlayerType.chatty(600, Duration.ofHours(100).toSeconds()));
        assertFalse(PlayerType.chatty(599, Duration.ofHours(100).toSeconds()));
        assertFalse(PlayerType.chatty(PlayerType.CHATTERBOX_MIN_MESSAGES - 1, Duration.ofHours(1).toSeconds()));
        assertFalse(PlayerType.chatty(1000, 0));
    }

    private static ServerStat visit(String host, Duration time) {
        return new ServerStat(host, time, 1, 1, LocalDate.of(2026, 1, 1));
    }

    private static List<ServerStat> played(long... hours) {
        List<ServerStat> servers = new ArrayList<>();
        for (int i = 0; i < hours.length; i++) {
            servers.add(Fixtures.server("s" + i, hours[i]));
        }
        return servers;
    }

    @Test
    void serverHopper() {
        YearStats y = stats(played(30, 20, 10, 10, 8, 6, 5, 5, 3, 3), Fixtures.evenly(), 0);
        assertEquals(PlayerType.SERVER_HOPPER, PlayerType.classify(y, Optional.empty()));
    }

    @Test
    void nineServersIsNotAHopper() {
        YearStats y = stats(played(30, 20, 10, 10, 8, 6, 5, 5, 6), Fixtures.evenly(), 0);
        assertEquals(PlayerType.EXPLORER, PlayerType.classify(y, Optional.empty()));
    }

    @Test
    void shortVisitsDoNotCountTowardHopper() {
        List<ServerStat> servers = played(30, 20, 10, 10, 8, 6, 5, 5, 6);
        for (int i = 0; i < 40; i++) {
            servers.add(visit("lobby" + i, Duration.ofMinutes(59)));
        }
        YearStats y = stats(servers, Fixtures.evenly(), 0);
        assertEquals(49, y.uniqueServers());
        assertEquals(9, PlayerType.playedServers(y));
        assertEquals(PlayerType.EXPLORER, PlayerType.classify(y, Optional.empty()));
    }

    @Test
    void exactlyAnHourCounts() {
        List<ServerStat> servers = played(30, 20, 10, 10, 8, 6, 5, 5, 5);
        servers.add(visit("edge", Duration.ofHours(1)));
        YearStats y = stats(servers, Fixtures.evenly(), 0);
        assertEquals(10, PlayerType.playedServers(y));
        assertEquals(PlayerType.SERVER_HOPPER, PlayerType.classify(y, Optional.empty()));
    }

    @Test
    void tenServersWithOneHoldingHalfIsNotAHopper() {
        YearStats y = stats(played(50, 10, 8, 7, 6, 5, 5, 4, 3, 2), Fixtures.evenly(), 0);
        assertEquals(PlayerType.EXPLORER, PlayerType.classify(y, Optional.empty()));
    }

    @Test
    void loyalRegular() {
        YearStats y = stats(List.of(Fixtures.server("a", 80), Fixtures.server("b", 20)), Fixtures.evenly(), 0);
        assertEquals(PlayerType.LOYAL_REGULAR, PlayerType.classify(y, Optional.empty()));
    }

    @Test
    void builder() {
        YearStats y = stats(List.of(), Fixtures.evenly(), 0);
        assertEquals(PlayerType.BUILDER, PlayerType.classify(y, Optional.of(world(2000, 5000))));
    }

    @Test
    void miner() {
        YearStats y = stats(List.of(), Fixtures.evenly(), 0);
        assertEquals(PlayerType.MINER, PlayerType.classify(y, Optional.of(world(5000, 2000))));
    }

    @Test
    void explorerIsTheFallback() {
        YearStats y = stats(List.of(), Fixtures.evenly(), 0);
        assertEquals(PlayerType.EXPLORER, PlayerType.classify(y, Optional.empty()));
        assertEquals(PlayerType.EXPLORER, PlayerType.classify(y, Optional.of(world(10, 10))));
    }
}
