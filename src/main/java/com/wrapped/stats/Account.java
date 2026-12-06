package com.wrapped.stats;

import java.util.Collection;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

public record Account(String name, Set<String> names) {
    public Account {
        Set<String> all = new TreeSet<>();
        for (String n : names) {
            if (n != null && !n.isBlank()) {
                all.add(n.toLowerCase(Locale.ROOT));
            }
        }
        if (name != null && !name.isBlank()) {
            all.add(name.toLowerCase(Locale.ROOT));
        }
        names = Set.copyOf(all);
    }

    public static Account of(String name) {
        return new Account(name, Set.of());
    }

    public static Account of(String name, Collection<String> earlier) {
        return new Account(name, new HashSet<>(earlier));
    }

    public boolean matches(String account) {
        return account != null && !account.isEmpty() && names.contains(account.toLowerCase(Locale.ROOT));
    }
}
