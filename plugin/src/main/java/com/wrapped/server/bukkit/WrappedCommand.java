package com.wrapped.server.bukkit;

import com.wrapped.server.config.WrappedConfig;
import java.time.LocalDate;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

public final class WrappedCommand implements TabExecutor {
    public static final String VIEW = "wrapped.view";
    public static final String PARTY = "wrapped.party";
    public static final String RELOAD = "wrapped.reload";

    public interface Host {
        WrappedConfig config();

        Set<Integer> yearsWithData();

        ShowManager shows();

        void reload(CommandSender sender);

        void exportPack(CommandSender sender);
    }

    private final Host host;

    public WrappedCommand(Host host) {
        this.host = host;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        CommandArgs.Parsed parsed = CommandArgs.parse(args);
        if (parsed instanceof CommandArgs.Invalid) {
            error(sender, CommandArgs.USAGE);
            return true;
        }
        if (parsed instanceof CommandArgs.ExportPack) {
            if (!sender.hasPermission(RELOAD)) {
                error(sender, "You don't have permission to export the Wrapped pack.");
                return true;
            }
            host.exportPack(sender);
            return true;
        }
        if (parsed instanceof CommandArgs.Reload) {
            if (!sender.hasPermission(RELOAD)) {
                error(sender, "You don't have permission to reload Wrapped.");
                return true;
            }
            host.reload(sender);
            return true;
        }
        if (!(sender instanceof Player player)) {
            error(sender, "Only players can watch Wrapped.");
            return true;
        }
        WrappedConfig cfg = host.config();
        boolean party = parsed instanceof CommandArgs.Party;
        OptionalInt requested = party ? ((CommandArgs.Party) parsed).year() : ((CommandArgs.Solo) parsed).year();
        if (party) {
            if (!cfg.partyEnabled()) {
                error(sender, "Watch parties are turned off on this server.");
                return true;
            }
            if (!player.hasPermission(PARTY)) {
                error(sender, "You don't have permission to start a watch party.");
                return true;
            }
        } else if (!CommandArgs.canView(cfg.access(), player.isOp(), player.hasPermission(VIEW))) {
            error(sender, "You don't have permission to watch Wrapped.");
            return true;
        }
        int year = LocalDate.now().getYear();
        if (requested.isPresent()) {
            Set<Integer> years = host.yearsWithData();
            if (!years.contains(requested.getAsInt())) {
                info(sender, CommandArgs.noData(requested.getAsInt(), years));
                return true;
            }
            year = requested.getAsInt();
        }
        boolean bare = requested.isEmpty();
        if (party) {
            host.shows().startParty(player, year, bare);
        } else {
            host.shows().startSolo(player, year, bare);
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        WrappedConfig cfg = host.config();
        boolean party = sender instanceof Player && cfg.partyEnabled() && sender.hasPermission(PARTY);
        boolean view = sender instanceof Player p && CommandArgs.canView(cfg.access(), p.isOp(), p.hasPermission(VIEW));
        return CommandArgs.complete(args, host.yearsWithData(), view, party, sender.hasPermission(RELOAD));
    }

    private static void info(CommandSender sender, String message) {
        sender.sendMessage(Component.text(message, NamedTextColor.YELLOW));
    }

    private static void error(CommandSender sender, String message) {
        sender.sendMessage(Component.text(message, NamedTextColor.RED));
    }
}
