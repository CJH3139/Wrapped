package com.wrapped.sessions;

import java.util.HashSet;
import java.util.Hashtable;
import java.util.Optional;
import java.util.Set;
import javax.naming.NameNotFoundException;
import javax.naming.NamingEnumeration;
import javax.naming.NamingException;
import javax.naming.directory.Attribute;
import javax.naming.directory.DirContext;
import javax.naming.directory.InitialDirContext;

public final class SrvLookup {
    private static final String TIMEOUT_MS = "2000";

    private SrvLookup() {
    }

    public static Optional<Set<HostAliases.Endpoint>> lookup(String host) {
        Hashtable<String, String> env = new Hashtable<>();
        env.put("java.naming.factory.initial", "com.sun.jndi.dns.DnsContextFactory");
        env.put("java.naming.provider.url", "dns:");
        env.put("com.sun.jndi.dns.timeout.initial", TIMEOUT_MS);
        env.put("com.sun.jndi.dns.timeout.retries", "1");
        DirContext ctx = null;
        try {
            ctx = new InitialDirContext(env);
            Attribute srv = ctx.getAttributes("_minecraft._tcp." + host, new String[] {"SRV"}).get("srv");
            Set<HostAliases.Endpoint> out = new HashSet<>();
            if (srv != null) {
                NamingEnumeration<?> values = srv.getAll();
                while (values.hasMore()) {
                    parse(String.valueOf(values.next())).ifPresent(out::add);
                }
            }
            return Optional.of(Set.copyOf(out));
        } catch (NameNotFoundException e) {
            return Optional.of(Set.of());
        } catch (NamingException | RuntimeException e) {
            return Optional.empty();
        } finally {
            if (ctx != null) {
                try {
                    ctx.close();
                } catch (NamingException ignored) {
                }
            }
        }
    }

    static Optional<HostAliases.Endpoint> parse(String record) {
        String[] parts = record.trim().split("\\s+");
        if (parts.length != 4) {
            return Optional.empty();
        }
        try {
            int port = Integer.parseInt(parts[2]);
            String host = HostNormalizer.normalize(parts[3]);
            return port > 0 && port <= 65535 && !host.isEmpty()
                    ? Optional.of(new HostAliases.Endpoint(host, port)) : Optional.empty();
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }
}
