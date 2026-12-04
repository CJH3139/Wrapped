package com.wrapped.sessions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class HostAliasesTest {
    private static final LocalDateTime START = LocalDateTime.of(2026, 3, 1, 10, 0);

    private static ServerList.Entry entry(String host, int port) {
        return new ServerList.Entry(host, port);
    }

    private static HostAliases.Endpoint at(String host, int port) {
        return new HostAliases.Endpoint(host, port);
    }

    private static Session session(String host, int port) {
        return new Session("a", Session.Target.server(host), START, START.plusHours(1), false, port);
    }

    private static String host(HostAliases aliases, String host, int port) {
        return aliases.apply(session(host, port)).target().id();
    }

    @Test
    void srvTargetMapsBackToTheListedAddress() {
        HostAliases aliases = HostAliases.fromSrv(List.of(entry("semisurvivalcraft.com", 25565)),
                Map.of("semisurvivalcraft.com", Set.of(at("ny-relay.semisurvivalcraft.com", 25565))));
        assertEquals("semisurvivalcraft.com", host(aliases, "ny-relay.semisurvivalcraft.com", 25565));
        assertEquals("ny-relay.semisurvivalcraft.com", host(aliases, "ny-relay.semisurvivalcraft.com", 25566));
        assertEquals("other.net", host(aliases, "other.net", 25565));
    }

    @Test
    void sharedTargetIsLeftAlone() {
        HostAliases aliases = HostAliases.fromSrv(List.of(entry("a.net", 25565), entry("b.net", 25565)),
                Map.of("a.net", Set.of(at("node.host.com", 25565)), "b.net", Set.of(at("node.host.com", 25565))));
        assertTrue(aliases.isEmpty());
    }

    @Test
    void sharedNodeOnDifferentPortsStaysSeparate() {
        HostAliases aliases = HostAliases.fromSrv(List.of(entry("a.net", 25565), entry("b.net", 25565)),
                Map.of("a.net", Set.of(at("node.host.com", 25601)), "b.net", Set.of(at("node.host.com", 25602))));
        assertEquals("a.net", host(aliases, "node.host.com", 25601));
        assertEquals("b.net", host(aliases, "node.host.com", 25602));
        assertEquals("node.host.com", host(aliases, "node.host.com", 25565));
    }

    @Test
    void listedTargetsAndSelfTargetsAreNotAliased() {
        HostAliases aliases = HostAliases.fromSrv(List.of(entry("a.net", 25565), entry("node.a.net", 25565)),
                Map.of("a.net", Set.of(at("node.a.net", 25565), at("a.net", 25565), at("localhost", 25565))));
        assertTrue(aliases.isEmpty());
    }

    @Test
    void onlyDefaultPortEntriesUseSrv() {
        List<ServerList.Entry> entries = List.of(entry("a.net", 25570), entry("1.2.3.4", 25565));
        assertFalse(HostAliases.srvEligible("a.net", entries));
        assertFalse(HostAliases.srvEligible("1.2.3.4", entries));
        assertFalse(HostAliases.srvEligible("localhost", List.of(entry("localhost", 25565))));
        assertTrue(HostAliases.srvEligible("a.net", List.of(entry("a.net", 25570), entry("a.net", 25565))));
        HostAliases aliases = HostAliases.fromSrv(entries, Map.of("a.net", Set.of(at("relay.a.net", 25565))));
        assertTrue(aliases.isEmpty());
    }

    @Test
    void unknownPortAndWorldsAreUntouched() {
        HostAliases aliases = HostAliases.fromSrv(List.of(entry("a.net", 25565)),
                Map.of("a.net", Set.of(at("relay.a.net", 25565))));
        Session noPort = session("relay.a.net", 0);
        assertSame(noPort, aliases.apply(noPort));
        Session world = new Session("a", Session.Target.world(), START, START.plusHours(1));
        assertSame(world, aliases.apply(world));
    }

    @Test
    void srvRecordsParse() {
        assertEquals(Optional.of(at("java.semisurvivalcraft.com", 25565)),
                SrvLookup.parse("0 5 25565 java.semisurvivalcraft.com."));
        assertEquals(Optional.empty(), SrvLookup.parse("0 5 java.semisurvivalcraft.com."));
        assertEquals(Optional.empty(), SrvLookup.parse("0 5 99999 a.net."));
        assertEquals(Optional.empty(), SrvLookup.parse("0 5 x a.net."));
    }
}
