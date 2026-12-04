package com.wrapped.server.bukkit;

import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;

final class PluginTeleport {
    private static boolean active;

    private PluginTeleport() {
    }

    static boolean teleport(Player p, Location to) {
        boolean was = active;
        active = true;
        try {
            return p.teleport(to, TeleportCause.PLUGIN);
        } finally {
            active = was;
        }
    }

    static boolean active() {
        return active;
    }
}
