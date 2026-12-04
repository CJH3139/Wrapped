package com.wrapped.server.bukkit;

import com.wrapped.server.config.PackMode;
import com.wrapped.server.config.WrappedConfig;
import com.wrapped.server.pack.Pack;
import com.wrapped.server.pack.PackServer;
import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.plugin.Plugin;

public final class PackDelivery implements Listener {
    private static final long TIMEOUT_TICKS = 200L;
    private static final Set<String> LOADED = Set.of("SUCCESSFULLY_LOADED");
    private static final Set<String> REFUSED = Set.of("DECLINED", "FAILED_DOWNLOAD", "INVALID_URL", "FAILED_RELOAD",
            "DISCARDED");
    private static final Set<String> DOWNLOAD_FAILURES = Set.of("FAILED_DOWNLOAD", "INVALID_URL");
    private static final Method ADD_PACK = method("addResourcePack", UUID.class, String.class, byte[].class,
            String.class, boolean.class);
    private static final Method REMOVE_PACK = method("removeResourcePack", UUID.class);
    private static final Method EVENT_ID = eventId();

    private record Pending(CompletableFuture<Boolean> future, UUID packId, PackMode mode, String url) {
    }

    private record Sent(UUID packId, PackMode mode, String url) {
    }

    private final Plugin plugin;
    private final Supplier<WrappedConfig> config;
    private final Pack pack;
    private final Supplier<PackServer> server;
    private final Map<UUID, Pending> pending = new HashMap<>();
    private final Map<UUID, UUID> added = new HashMap<>();
    private final Map<UUID, Sent> sent = new HashMap<>();
    private final Set<UUID> foreignPack = new HashSet<>();
    private boolean warned;

    public PackDelivery(Plugin plugin, Supplier<WrappedConfig> config, Pack pack, Supplier<PackServer> server) {
        this.plugin = plugin;
        this.config = config;
        this.pack = pack;
        this.server = server;
    }

    private static Method method(String name, Class<?>... args) {
        try {
            return Player.class.getMethod(name, args);
        } catch (NoSuchMethodException e) {
            return null;
        }
    }

    private static Method eventId() {
        try {
            return PlayerResourcePackStatusEvent.class.getMethod("getID");
        } catch (NoSuchMethodException e) {
            return null;
        }
    }

    public boolean multiPack() {
        return ADD_PACK != null && REMOVE_PACK != null;
    }

    public CompletableFuture<Boolean> offer(Player p) {
        WrappedConfig cfg = config.get();
        if (cfg.packMode() == PackMode.OFF) {
            return CompletableFuture.completedFuture(false);
        }
        String url;
        byte[] hash;
        UUID id;
        if (cfg.packMode() == PackMode.EXTERNAL) {
            url = cfg.packUrl() == null ? "" : cfg.packUrl().trim();
            hash = null;
            id = UUID.nameUUIDFromBytes(url.getBytes(StandardCharsets.UTF_8));
        } else {
            url = autoUrl(p);
            hash = pack == null ? null : HexFormat.of().parseHex(pack.sha1Hex());
            id = pack == null ? null : pack.id();
        }
        if (url == null || url.isEmpty() || id == null) {
            return CompletableFuture.completedFuture(false);
        }
        if (!multiPack()) {
            String serverPack = Bukkit.getResourcePack();
            if (serverPack != null && !serverPack.isEmpty() || foreignPack.contains(p.getUniqueId())) {
                return CompletableFuture.completedFuture(false);
            }
        }
        cancel(p.getUniqueId());
        CompletableFuture<Boolean> future = new CompletableFuture<>();
        pending.put(p.getUniqueId(), new Pending(future, id, cfg.packMode(), url));
        sent.put(p.getUniqueId(), new Sent(id, cfg.packMode(), url));
        try {
            send(p, id, url, hash);
        } catch (RuntimeException | LinkageError e) {
            plugin.getLogger().log(Level.WARNING, "Could not send the show's resource pack", e);
            resolve(p.getUniqueId(), false);
            return future;
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Pending current = pending.get(p.getUniqueId());
            if (current != null && current.future() == future) {
                if (current.mode() == PackMode.AUTO) {
                    warnOnce(current.url(), "did not finish downloading the Wrapped resource pack within "
                            + TIMEOUT_TICKS / 20 + " s from ");
                }
                resolve(p.getUniqueId(), false);
            }
        }, TIMEOUT_TICKS);
        return future;
    }

    public void release(Player p) {
        UUID id = added.remove(p.getUniqueId());
        if (id == null || REMOVE_PACK == null) {
            return;
        }
        try {
            REMOVE_PACK.invoke(p, id);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            plugin.getLogger().log(Level.FINE, "Could not remove the show's resource pack", e);
        }
    }

    public void cancel(UUID player) {
        resolve(player, false);
    }

    private void send(Player p, UUID id, String url, byte[] hash) {
        if (ADD_PACK != null) {
            try {
                ADD_PACK.invoke(p, id, url, hash, null, false);
                added.put(p.getUniqueId(), id);
                return;
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        }
        p.setResourcePack(url, hash);
    }

    private String autoUrl(Player p) {
        PackServer s = server.get();
        if (s == null) {
            return null;
        }
        String host = Bukkit.getIp();
        if (host == null || host.isBlank() || host.equals("0.0.0.0")) {
            InetSocketAddress virtual = p.getVirtualHost();
            host = virtual == null ? null : virtual.getHostString();
        }
        if (host == null || host.isBlank()) {
            return null;
        }
        if (host.contains(":") && !host.startsWith("[")) {
            host = "[" + host + "]";
        }
        try {
            return s.url(host);
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    private void resolve(UUID player, boolean loaded) {
        Pending p = pending.remove(player);
        if (p != null) {
            p.future().complete(loaded);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onStatus(PlayerResourcePackStatusEvent e) {
        UUID player = e.getPlayer().getUniqueId();
        Sent ours = sent.get(player);
        if (ours == null) {
            foreignPack.add(player);
            return;
        }
        if (!matches(e, ours.packId())) {
            return;
        }
        String status = e.getStatus().name();
        if (DOWNLOAD_FAILURES.contains(status) && ours.mode() == PackMode.AUTO) {
            warnOnce(ours.url(), "could not download the Wrapped resource pack from ");
        }
        Pending p = pending.get(player);
        if (p == null || !p.packId().equals(ours.packId())) {
            return;
        }
        if (LOADED.contains(status)) {
            resolve(player, true);
        } else if (REFUSED.contains(status)) {
            added.remove(player);
            resolve(player, false);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        added.remove(e.getPlayer().getUniqueId());
        sent.remove(e.getPlayer().getUniqueId());
        foreignPack.remove(e.getPlayer().getUniqueId());
        resolve(e.getPlayer().getUniqueId(), false);
    }

    private static boolean matches(PlayerResourcePackStatusEvent e, UUID packId) {
        if (EVENT_ID == null) {
            return true;
        }
        try {
            Object id = EVENT_ID.invoke(e);
            return id == null || id.equals(packId);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            return true;
        }
    }

    private void warnOnce(String url, String problem) {
        if (warned) {
            return;
        }
        warned = true;
        int port = config.get().packPort();
        String fix = "Open TCP port " + port + " on this server, or set pack.mode: external in plugins/"
                + plugin.getName() + "/config.yml and host the pack yourself.";
        plugin.getLogger().warning("A player " + problem + url + ". " + fix);
        for (Player op : Bukkit.getOnlinePlayers()) {
            if (op.isOp()) {
                op.sendMessage("[Wrapped] A player could not download the show's resource pack, so it played without"
                        + " it. " + fix);
            }
        }
    }
}
