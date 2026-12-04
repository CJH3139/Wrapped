package com.wrapped.server.bukkit;

import com.wrapped.server.show.ViewerState;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

final class StateRestore {
    static final float DEFAULT_WALK = 0.2f;
    static final float DEFAULT_FLY = 0.1f;
    static final int SLOW_FALL_TICKS = 1200;

    private StateRestore() {
    }

    static ViewerState capture(Player p) {
        Location l = p.getLocation();
        return new ViewerState(p.getUniqueId(), l.getWorld().getName(), l.getX(), l.getY(), l.getZ(), l.getYaw(),
                l.getPitch(), p.getGameMode().name(), p.getAllowFlight(), p.isFlying(), p.getWalkSpeed(),
                p.getFlySpeed());
    }

    static boolean apply(Player p, ViewerState s, Logger log) {
        attempt(log, "fall", () -> {
            p.setFallDistance(0f);
            p.setVelocity(new Vector());
        });
        boolean teleported = !p.isDead() && teleport(p, s, log);
        GameMode mode = gameMode(s.gameMode());
        attempt(log, "game mode", () -> p.setGameMode(mode));
        attempt(log, "flight", () -> {
            p.setAllowFlight(s.allowFlight() || mode == GameMode.SPECTATOR);
            if (p.getAllowFlight()) {
                p.setFlying(s.flying() || mode == GameMode.SPECTATOR);
            }
        });
        attempt(log, "walk speed", () -> p.setWalkSpeed(speed(s.walkSpeed(), DEFAULT_WALK)));
        attempt(log, "fly speed", () -> p.setFlySpeed(speed(s.flySpeed(), DEFAULT_FLY)));
        attempt(log, "fall", () -> p.setFallDistance(0f));
        return finish(p, teleported, log);
    }

    static boolean applyPending(Player p, ViewerState s, Logger log) {
        if (!p.isDead() && belowMax(p)) {
            log.info("Clearing the saved show state for " + p.getName() + "; they are no longer at show height");
            attempt(log, "tag", () -> p.removeScoreboardTag(Camera.VIEWER_TAG));
            return true;
        }
        return apply(p, s, log);
    }

    static boolean restored(boolean dead, boolean teleported, double y, int maxHeight) {
        return dead || teleported || y < maxHeight;
    }

    static boolean rescueOrphan(Player p, Logger log) {
        if (p.isDead() || !p.getScoreboardTags().contains(Camera.VIEWER_TAG)) {
            return false;
        }
        if (belowMax(p)) {
            attempt(log, "tag", () -> p.removeScoreboardTag(Camera.VIEWER_TAG));
            attempt(log, "walk speed", () -> p.setWalkSpeed(speed(p.getWalkSpeed(), DEFAULT_WALK)));
            attempt(log, "fly speed", () -> p.setFlySpeed(speed(p.getFlySpeed(), DEFAULT_FLY)));
            return true;
        }
        log.warning("Restoring " + p.getName() + " after a show with no saved state");
        boolean teleported = moveTo(p, fallbackSpawn(p.getWorld()), log);
        attempt(log, "game mode", () -> p.setGameMode(Bukkit.getDefaultGameMode()));
        attempt(log, "walk speed", () -> p.setWalkSpeed(speed(p.getWalkSpeed(), DEFAULT_WALK)));
        attempt(log, "fly speed", () -> p.setFlySpeed(speed(p.getFlySpeed(), DEFAULT_FLY)));
        attempt(log, "fall", () -> p.setFallDistance(0f));
        return finish(p, teleported, log);
    }

    private static boolean belowMax(Player p) {
        return p.getLocation().getY() < p.getWorld().getMaxHeight();
    }

    private static boolean finish(Player p, boolean teleported, Logger log) {
        boolean ok;
        try {
            ok = restored(p.isDead(), teleported, p.getLocation().getY(), p.getWorld().getMaxHeight());
        } catch (RuntimeException | LinkageError e) {
            ok = teleported;
        }
        if (ok) {
            attempt(log, "tag", () -> p.removeScoreboardTag(Camera.VIEWER_TAG));
            return true;
        }
        attempt(log, "slow falling", () -> p.addPotionEffect(
                new PotionEffect(PotionEffectType.SLOW_FALLING, SLOW_FALL_TICKS, 0)));
        log.warning("Could not move " + p.getName() + " down from show height; gave them slow falling for 60 s,"
                + " their saved state is kept for next join");
        return false;
    }

    private static boolean teleport(Player p, ViewerState s, Logger log) {
        World world;
        Location target;
        try {
            world = Bukkit.getWorld(s.world());
            target = world == null ? fallbackSpawn(null)
                    : new Location(world, s.x(), s.y(), s.z(), s.yaw(), s.pitch());
        } catch (RuntimeException | LinkageError e) {
            log.log(Level.WARNING, "Could not resolve the saved location", e);
            return false;
        }
        if (moveTo(p, target, log)) {
            return true;
        }
        if (moveTo(p, fallbackSpawn(world), log)) {
            return true;
        }
        return false;
    }

    private static boolean moveTo(Player p, Location to, Logger log) {
        try {
            return PluginTeleport.teleport(p, to);
        } catch (RuntimeException | LinkageError e) {
            log.log(Level.WARNING, "Teleport failed", e);
            return false;
        }
    }

    private static Location fallbackSpawn(World preferred) {
        if (preferred != null) {
            return preferred.getSpawnLocation();
        }
        List<World> worlds = Bukkit.getWorlds();
        return worlds.get(0).getSpawnLocation();
    }

    static GameMode gameMode(String name) {
        try {
            return GameMode.valueOf(name);
        } catch (IllegalArgumentException | NullPointerException e) {
            return Bukkit.getDefaultGameMode();
        }
    }

    static float speed(float value, float fallback) {
        return Float.isNaN(value) || value <= 0f || value > 1f ? fallback : value;
    }

    private static void attempt(Logger log, String what, Runnable step) {
        try {
            step.run();
        } catch (RuntimeException | LinkageError e) {
            log.log(Level.WARNING, "Could not restore " + what + " after the show", e);
        }
    }
}
