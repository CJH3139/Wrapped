package com.wrapped.server.bukkit;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Vector;

public final class Camera {
    public static final String VIEWER_TAG = "wrapped_viewer";

    private final Plugin plugin;
    private final Map<UUID, ItemDisplay> vehicles = new HashMap<>();

    public Camera(Plugin plugin) {
        this.plugin = plugin;
    }

    public boolean lock(Player p, Location eye) {
        unlock(p);
        p.eject();
        if (p.isInsideVehicle()) {
            p.leaveVehicle();
        }
        Location stand = new Location(eye.getWorld(), eye.getX(), eye.getY() - p.getEyeHeight(), eye.getZ(), 0f, 0f);
        if (!PluginTeleport.teleport(p, stand)) {
            return false;
        }
        p.addScoreboardTag(VIEWER_TAG);
        p.setGameMode(GameMode.ADVENTURE);
        p.setFlying(false);
        p.setAllowFlight(false);
        p.setWalkSpeed(0f);
        p.setFlySpeed(0f);
        p.setFallDistance(0f);
        p.setVelocity(new Vector());
        ItemDisplay vehicle = Spawner.spawn(plugin, p, stand, ItemDisplay.class, d -> {
        });
        if (!vehicle.addPassenger(p)) {
            vehicle.remove();
            return false;
        }
        vehicles.put(p.getUniqueId(), vehicle);
        return true;
    }

    public boolean mounted(Player p) {
        ItemDisplay vehicle = vehicles.get(p.getUniqueId());
        return vehicle != null && vehicle.isValid() && vehicle.getPassengers().contains(p);
    }

    public void unlock(Player p) {
        ItemDisplay vehicle = vehicles.remove(p.getUniqueId());
        if (vehicle != null) {
            vehicle.eject();
            vehicle.remove();
        }
        Entity riding = p.getVehicle();
        if (riding != null && riding.getScoreboardTags().contains(Stage.TAG)) {
            p.leaveVehicle();
        }
    }

    public void release(UUID id) {
        ItemDisplay vehicle = vehicles.remove(id);
        if (vehicle != null) {
            vehicle.eject();
            vehicle.remove();
        }
    }
}
