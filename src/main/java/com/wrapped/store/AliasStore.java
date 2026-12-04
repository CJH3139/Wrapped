package com.wrapped.store;

import com.wrapped.sessions.HostAliases;
import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

public final class AliasStore {
    static final int VERSION = 1;
    static final int RECHECK_DAYS = 7;

    record Lookup(LocalDate checked, List<HostAliases.Endpoint> targets) {
    }

    static final class Data {
        int version = VERSION;
        Map<String, Lookup> srv = new TreeMap<>();
    }

    private final Path file;
    private final Data data;

    private AliasStore(Path file, Data data) {
        this.file = file;
        this.data = data;
    }

    public static AliasStore load(Path gameDir) {
        Path file = gameDir.resolve("wrapped").resolve("aliases.json");
        Data data = Json.read(file, Data.class)
                .filter(d -> d.version == VERSION && d.srv != null)
                .orElseGet(Data::new);
        data.srv = new TreeMap<>(data.srv);
        data.srv.values().removeIf(l -> l == null || l.checked() == null || l.targets() == null);
        return new AliasStore(file, data);
    }

    public synchronized Map<String, Set<HostAliases.Endpoint>> targets() {
        Map<String, Set<HostAliases.Endpoint>> out = new HashMap<>();
        data.srv.forEach((host, lookup) -> out.put(host, Set.copyOf(lookup.targets())));
        return out;
    }

    public synchronized List<String> due(Collection<String> hosts, LocalDate today) {
        List<String> out = new ArrayList<>();
        for (String host : hosts) {
            Lookup l = data.srv.get(host);
            if (l == null || l.checked().plusDays(RECHECK_DAYS).isBefore(today) || l.checked().isAfter(today)) {
                out.add(host);
            }
        }
        return out;
    }

    public synchronized void record(String host, Set<HostAliases.Endpoint> found, LocalDate today) {
        Lookup old = data.srv.get(host);
        Set<HostAliases.Endpoint> all = new LinkedHashSet<>(old == null ? List.of() : old.targets());
        all.addAll(found);
        data.srv.put(host, new Lookup(today, List.copyOf(all)));
    }

    public synchronized boolean save() {
        try {
            Json.write(file, data);
            return true;
        } catch (IOException | RuntimeException e) {
            System.getLogger("wrapped").log(System.Logger.Level.WARNING, "Could not save " + file, e);
            return false;
        }
    }
}
