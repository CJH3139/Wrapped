package com.wrapped.server.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

class ConfigLoaderTest {
    private static YamlConfiguration bundled() throws Exception {
        try (Reader reader = new InputStreamReader(ConfigLoaderTest.class.getResourceAsStream("/config.yml"),
                StandardCharsets.UTF_8)) {
            return YamlConfiguration.loadConfiguration(reader);
        }
    }

    @Test
    void defaultsFromBundledFile() throws Exception {
        ConfigLoader.Result result = ConfigLoader.load(bundled(), "Hello");
        WrappedConfig c = result.config();
        assertTrue(result.warnings().isEmpty());
        assertEquals(Access.OP, c.access());
        assertEquals(List.of(CardKind.values()), c.cards());
        assertEquals(List.of(PodiumStat.values()), c.podiums());
        assertTrue(c.excludedNames().isEmpty());
        assertTrue(c.excludedUuids().isEmpty());
        assertEquals("Hours played", c.statNames().get(PodiumStat.HOURS));
        assertEquals("Longest session", c.statNames().get(PodiumStat.LONGEST_SESSION));
        assertEquals("Blocks mined", c.statNames().get(PodiumStat.BLOCKS_MINED));
        assertEquals("Mob kills", c.statNames().get(PodiumStat.MOB_KILLS));
        assertEquals("Distance traveled", c.statNames().get(PodiumStat.DISTANCE));
        assertEquals("Chat messages", c.statNames().get(PodiumStat.CHAT));
        assertEquals("Most deaths", c.statNames().get(PodiumStat.DEATHS));
        assertEquals("Hello", c.serverName());
        assertEquals(PackMode.AUTO, c.packMode());
        assertEquals(8178, c.packPort());
        assertEquals("", c.packUrl());
        assertEquals(Duration.ofSeconds(30), c.cooldown());
        assertEquals(false, c.partyEnabled());
        assertEquals(PartyAdvance.HOST, c.partyAdvance());
        assertEquals(Duration.ofSeconds(8), c.partyCardSeconds());
    }

    @Test
    void badEnumFallsBackWithWarning() throws Exception {
        YamlConfiguration yaml = bundled();
        yaml.set("access", "friends");
        ConfigLoader.Result result = ConfigLoader.load(yaml, "x");
        assertEquals(Access.OP, result.config().access());
        assertEquals(1, result.warnings().size());
    }

    @Test
    void emptyServerNameUsesMotd() throws Exception {
        ConfigLoader.Result result = ConfigLoader.load(bundled(), "§aMy §lServer");
        assertEquals("My Server", result.config().serverName());
    }

    @Test
    void configuredServerNameWins() throws Exception {
        YamlConfiguration yaml = bundled();
        yaml.set("server-name", "Mine");
        assertEquals("Mine", ConfigLoader.load(yaml, "Other").config().serverName());
    }

    @Test
    void excludedSplitsUuidsAndLowercasedNames() throws Exception {
        UUID id = UUID.randomUUID();
        YamlConfiguration yaml = bundled();
        yaml.set("excluded", List.of(id.toString(), "BoB"));
        WrappedConfig c = ConfigLoader.load(yaml, "x").config();
        assertEquals(Set.of(id), c.excludedUuids());
        assertEquals(Set.of("bob"), c.excludedNames());
    }

    @Test
    void unknownCardIsIgnoredWithWarning() throws Exception {
        YamlConfiguration yaml = bundled();
        yaml.set("cards", List.of("title", "bogus", "summary"));
        ConfigLoader.Result result = ConfigLoader.load(yaml, "x");
        assertEquals(List.of(CardKind.TITLE, CardKind.SUMMARY), result.config().cards());
        assertEquals(1, result.warnings().size());
    }
}
