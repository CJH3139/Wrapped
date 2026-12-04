package com.wrapped.server.bukkit;

import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;

final class ShowEffects {
    private static final String PAGE_TURN = "minecraft:item.book.page_turn";
    private static final String LEVEL_UP = "minecraft:entity.player.levelup";

    private static boolean disabled;
    private static boolean resolved;
    private static Particle totem;

    private ShowEffects() {
    }

    static Particle particle(String... names) {
        for (String name : names) {
            try {
                return Particle.valueOf(name);
            } catch (IllegalArgumentException e) {
                continue;
            }
        }
        return null;
    }

    static void page(Player viewer, Logger log) {
        run(log, () -> viewer.playSound(viewer.getLocation(), PAGE_TURN, 1f, 1f));
    }

    static void podium(Player viewer, Location cardCentre, Logger log) {
        run(log, () -> {
            viewer.playSound(viewer.getLocation(), LEVEL_UP, 1f, 1f);
            if (!resolved) {
                resolved = true;
                totem = particle("TOTEM_OF_UNDYING", "TOTEM");
            }
            if (totem != null) {
                viewer.spawnParticle(totem, cardCentre, 40, 1.5, 1, 0.1, 0.2);
            }
        });
    }

    private static void run(Logger log, Runnable effect) {
        if (disabled) {
            return;
        }
        try {
            effect.run();
        } catch (RuntimeException | LinkageError e) {
            disabled = true;
            log.log(Level.WARNING, "Show sounds and particles are not supported on this server; turning them off", e);
        }
    }
}
