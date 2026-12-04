package com.wrapped.server.config;

import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.configuration.ConfigurationSection;

public final class ConfigLoader {
    public record Result(WrappedConfig config, List<String> warnings) {
    }

    private static final Map<PodiumStat, String> DEFAULT_NAMES = new EnumMap<>(PodiumStat.class);

    static {
        DEFAULT_NAMES.put(PodiumStat.HOURS, "Hours played");
        DEFAULT_NAMES.put(PodiumStat.LONGEST_SESSION, "Longest session");
        DEFAULT_NAMES.put(PodiumStat.BLOCKS_MINED, "Blocks mined");
        DEFAULT_NAMES.put(PodiumStat.MOB_KILLS, "Mob kills");
        DEFAULT_NAMES.put(PodiumStat.DISTANCE, "Distance traveled");
        DEFAULT_NAMES.put(PodiumStat.CHAT, "Chat messages");
        DEFAULT_NAMES.put(PodiumStat.DEATHS, "Most deaths");
    }

    private ConfigLoader() {
    }

    public static Result load(ConfigurationSection root, String motd) {
        List<String> warnings = new ArrayList<>();
        Access access = parse(Access.class, root.getString("access"), Access.OP, "access", warnings);
        List<CardKind> cards = parseList(CardKind.class, root, "cards", List.of(CardKind.values()), warnings);
        List<PodiumStat> podiums = parseList(PodiumStat.class, root, "podiums", List.of(PodiumStat.values()), warnings);

        Set<String> names = new LinkedHashSet<>();
        Set<UUID> uuids = new LinkedHashSet<>();
        for (String entry : root.getStringList("excluded")) {
            String trimmed = entry.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            try {
                uuids.add(UUID.fromString(trimmed));
            } catch (IllegalArgumentException e) {
                names.add(trimmed.toLowerCase(Locale.ROOT));
            }
        }

        Map<PodiumStat, String> statNames = new EnumMap<>(PodiumStat.class);
        for (PodiumStat stat : PodiumStat.values()) {
            String custom = root.getString("stat-names." + stat.name().toLowerCase(Locale.ROOT));
            statNames.put(stat, custom == null || custom.isBlank() ? DEFAULT_NAMES.get(stat) : custom);
        }

        String serverName = root.getString("server-name", "");
        if (serverName.isBlank()) {
            serverName = stripMotd(motd);
        }

        PackMode packMode = parse(PackMode.class, root.getString("pack.mode"), PackMode.AUTO, "pack.mode", warnings);
        PartyAdvance advance = parse(PartyAdvance.class, root.getString("watch-party.advance"), PartyAdvance.HOST,
                "watch-party.advance", warnings);

        WrappedConfig config = new WrappedConfig(access, cards, podiums, names, uuids, statNames, serverName,
                packMode, root.getInt("pack.port", 8178), root.getString("pack.url", ""),
                Duration.ofSeconds(root.getInt("cooldown-seconds", 30)), root.getBoolean("watch-party.enabled", false),
                advance, Duration.ofSeconds(root.getInt("watch-party.card-seconds", 8)));
        return new Result(config, warnings);
    }

    private static String stripMotd(String motd) {
        if (motd == null) {
            return "";
        }
        return motd.replaceAll("§.", "").replaceAll("\\s+", " ").trim();
    }

    private static <E extends Enum<E>> E parse(Class<E> type, String raw, E fallback, String key,
            List<String> warnings) {
        if (raw == null) {
            return fallback;
        }
        try {
            return Enum.valueOf(type, raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            warnings.add("Unknown value '" + raw + "' for " + key + ", using "
                    + fallback.name().toLowerCase(Locale.ROOT));
            return fallback;
        }
    }

    private static <E extends Enum<E>> List<E> parseList(Class<E> type, ConfigurationSection root, String key,
            List<E> fallback, List<String> warnings) {
        if (!root.isList(key)) {
            return fallback;
        }
        List<E> result = new ArrayList<>();
        for (String raw : root.getStringList(key)) {
            try {
                E value = Enum.valueOf(type, raw.trim().toUpperCase(Locale.ROOT));
                if (!result.contains(value)) {
                    result.add(value);
                }
            } catch (IllegalArgumentException e) {
                warnings.add("Unknown value '" + raw + "' in " + key + ", ignored");
            }
        }
        return result;
    }
}
