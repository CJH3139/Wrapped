package com.wrapped.sessions;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

// Before 1.17 the client logged the SRV target it connected to instead of the address the player typed. An SRV target
// maps back to a server list address only when exactly one address points at that host and port.
public final class HostAliases {
    public static final HostAliases NONE = new HostAliases(Map.of());

    public record Endpoint(String host, int port) {
    }

    private final Map<Endpoint, String> byEndpoint;

    private HostAliases(Map<Endpoint, String> byEndpoint) {
        this.byEndpoint = Map.copyOf(byEndpoint);
    }

    public static HostAliases fromSrv(Collection<ServerList.Entry> entries, Map<String, Set<Endpoint>> srvTargets) {
        Set<String> listed = new HashSet<>();
        for (ServerList.Entry e : entries) {
            listed.add(e.host());
        }
        Map<Endpoint, Set<String>> owners = new HashMap<>();
        for (String host : listed) {
            if (!srvEligible(host, entries)) {
                continue;
            }
            for (Endpoint target : srvTargets.getOrDefault(host, Set.of())) {
                if (!target.host().equals(host) && !listed.contains(target.host()) && !HostNormalizer.isLocal(target.host())) {
                    owners.computeIfAbsent(target, k -> new HashSet<>()).add(host);
                }
            }
        }
        Map<Endpoint, String> out = new HashMap<>();
        owners.forEach((target, hosts) -> {
            if (hosts.size() == 1) {
                out.put(target, hosts.iterator().next());
            }
        });
        return out.isEmpty() ? NONE : new HostAliases(out);
    }

    public static boolean srvEligible(String host, Collection<ServerList.Entry> entries) {
        if (HostNormalizer.isLocal(host) || isIpLiteral(host)) {
            return false;
        }
        for (ServerList.Entry e : entries) {
            if (e.host().equals(host) && e.port() == ServerList.DEFAULT_PORT) {
                return true;
            }
        }
        return false;
    }

    static boolean isIpLiteral(String host) {
        if (host.indexOf(':') >= 0) {
            return true;
        }
        for (int i = 0; i < host.length(); i++) {
            char c = host.charAt(i);
            if (c != '.' && (c < '0' || c > '9')) {
                return false;
            }
        }
        return !host.isEmpty();
    }

    public Session apply(Session s) {
        if (byEndpoint.isEmpty() || s.target().kind() != Session.Kind.SERVER || s.port() <= 0) {
            return s;
        }
        String alias = byEndpoint.get(new Endpoint(s.target().id(), s.port()));
        return alias == null ? s : s.withTarget(Session.Target.server(alias));
    }

    public boolean isEmpty() {
        return byEndpoint.isEmpty();
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof HostAliases other && byEndpoint.equals(other.byEndpoint);
    }

    @Override
    public int hashCode() {
        return byEndpoint.hashCode();
    }
}
