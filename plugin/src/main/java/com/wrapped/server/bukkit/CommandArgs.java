package com.wrapped.server.bukkit;

import com.wrapped.server.config.Access;
import java.time.LocalDate;
import java.time.Month;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.OptionalInt;
import java.util.stream.Collectors;

public final class CommandArgs {
    public sealed interface Parsed {
    }

    public record Solo(OptionalInt year) implements Parsed {
    }

    public record Party(OptionalInt year) implements Parsed {
    }

    public record Reload() implements Parsed {
    }

    public record ExportPack() implements Parsed {
    }

    public record Invalid() implements Parsed {
    }

    public static final String USAGE = "Usage: /wrapped [year] | /wrapped party [year] | /wrapped reload | /wrapped exportpack";

    private CommandArgs() {
    }

    public static Parsed parse(String[] args) {
        if (args.length == 0) {
            return new Solo(OptionalInt.empty());
        }
        String first = args[0].toLowerCase(Locale.ROOT);
        if (first.equals("reload")) {
            return args.length == 1 ? new Reload() : new Invalid();
        }
        if (first.equals("exportpack")) {
            return args.length == 1 ? new ExportPack() : new Invalid();
        }
        if (first.equals("party")) {
            if (args.length == 1) {
                return new Party(OptionalInt.empty());
            }
            OptionalInt year = year(args[1]);
            return args.length == 2 && year.isPresent() ? new Party(year) : new Invalid();
        }
        OptionalInt year = year(args[0]);
        return args.length == 1 && year.isPresent() ? new Solo(year) : new Invalid();
    }

    static OptionalInt year(String raw) {
        if (raw.length() < 1 || raw.length() > 4 || !raw.chars().allMatch(c -> c >= '0' && c <= '9')) {
            return OptionalInt.empty();
        }
        int value = Integer.parseInt(raw);
        return value < 1 ? OptionalInt.empty() : OptionalInt.of(value);
    }

    public static boolean canView(Access access, boolean op, boolean viewPermission) {
        return switch (access) {
            case OP -> op || viewPermission;
            case PERMISSION -> viewPermission;
            case EVERYONE -> true;
        };
    }

    public static OptionalInt fallbackYear(boolean bare, int year, LocalDate today) {
        if (bare && today.getMonth() == Month.JANUARY && year == today.getYear()) {
            return OptionalInt.of(year - 1);
        }
        return OptionalInt.empty();
    }

    public static String noData(int year, Collection<Integer> years) {
        List<Integer> others = years.stream().filter(y -> y != year).toList();
        if (others.isEmpty()) {
            return "There is no Wrapped data for " + year + " yet.";
        }
        return "No Wrapped data for " + year + " yet. Available years: " + yearList(others) + ".";
    }

    public static String yearList(Collection<Integer> years) {
        return years.stream().sorted().map(String::valueOf).collect(Collectors.joining(", "));
    }

    public static List<String> complete(String[] args, Collection<Integer> years, boolean view, boolean party,
            boolean reload) {
        List<String> options = new ArrayList<>();
        if (args.length == 1) {
            if (view) {
                years.stream().sorted().map(String::valueOf).forEach(options::add);
            }
            if (party) {
                options.add("party");
            }
            if (reload) {
                options.add("reload");
                options.add("exportpack");
            }
        } else if (args.length == 2 && party && args[0].equalsIgnoreCase("party")) {
            years.stream().sorted().map(String::valueOf).forEach(options::add);
        } else {
            return List.of();
        }
        String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
        return options.stream().filter(o -> o.startsWith(prefix)).toList();
    }
}
