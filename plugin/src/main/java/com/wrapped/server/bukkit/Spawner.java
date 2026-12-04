package com.wrapped.server.bukkit;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.function.Consumer;
import org.bukkit.Location;
import org.bukkit.RegionAccessor;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

final class Spawner {
    private static final Method FUNCTIONAL_SPAWN = find();

    private Spawner() {
    }

    private static Method find() {
        try {
            return RegionAccessor.class.getMethod("spawn", Location.class, Class.class, Consumer.class);
        } catch (NoSuchMethodException e) {
            return null;
        }
    }

    static <T extends Entity> T spawn(Plugin plugin, Player viewer, Location at, Class<T> type, Consumer<T> setup) {
        Consumer<T> full = e -> {
            e.setVisibleByDefault(false);
            e.setPersistent(false);
            e.addScoreboardTag(Stage.TAG);
            setup.accept(e);
        };
        T entity = FUNCTIONAL_SPAWN != null ? functional(at, type, full) : legacy(at, type, full);
        viewer.showEntity(plugin, entity);
        return entity;
    }

    private static <T extends Entity> T functional(Location at, Class<T> type, Consumer<T> full) {
        try {
            return type.cast(FUNCTIONAL_SPAWN.invoke(at.getWorld(), at, type, full));
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException r) {
                throw r;
            }
            throw new IllegalStateException(cause);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    @SuppressWarnings("deprecation")
    private static <T extends Entity> T legacy(Location at, Class<T> type, Consumer<T> full) {
        org.bukkit.util.Consumer<T> bukkit = full::accept;
        return at.getWorld().spawn(at, type, bukkit);
    }
}
