package com.wrapped.server.bukkit;

import com.wrapped.server.config.WrappedConfig;
import com.wrapped.server.data.YearCache;
import com.wrapped.server.deck.Card;
import com.wrapped.server.render.CardLayouts;
import com.wrapped.server.render.PackStyle;
import com.wrapped.server.show.ShowController;
import com.wrapped.server.show.ViewerStateStore;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

public final class ShowManager {
    private static final long ADVANCE_DEBOUNCE_NANOS = 250_000_000L;
    private static final int SETTLE_TICKS = 2;

    private final Plugin plugin;
    private final PackDelivery packs;
    private final Camera camera;
    private final StateKeeper keeper;
    private final ShowStarter starter;
    private final BooleanSupplier packIcon;
    private final Map<UUID, ViewerSession> sessions = new HashMap<>();
    private final List<Show> shows = new ArrayList<>();
    private final Map<UUID, Player> hidden = new LinkedHashMap<>();
    private long lastTick = System.nanoTime();
    private boolean stopped;

    public ShowManager(Plugin plugin, Supplier<WrappedConfig> config, YearCache years, ViewerStateStore store,
            PackDelivery packs, BooleanSupplier packIcon, Supplier<Set<Integer>> yearsWithData) {
        this.plugin = plugin;
        this.packs = packs;
        this.packIcon = packIcon;
        this.camera = new Camera(plugin);
        this.keeper = new StateKeeper(store, plugin.getLogger());
        this.starter = new ShowStarter(this, config, years, packs, camera, keeper, plugin.getLogger(),
                yearsWithData);
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    public void startSolo(Player p, int year, boolean bare) {
        if (!stopped) {
            starter.request(p, year, false, bare);
        }
    }

    public void startParty(Player host, int year, boolean bare) {
        if (!stopped) {
            starter.request(host, year, true, bare);
        }
    }

    public boolean isWatching(Player p) {
        ViewerSession v = sessions.get(p.getUniqueId());
        return v != null && v.phase == ViewerSession.Phase.WATCHING;
    }

    public void advance(Player p) {
        ViewerSession v = sessions.get(p.getUniqueId());
        if (v == null || v.phase != ViewerSession.Phase.WATCHING || v.show.controller == null) {
            return;
        }
        long now = System.nanoTime();
        if (now - v.lastAdvance < ADVANCE_DEBOUNCE_NANOS) {
            return;
        }
        v.lastAdvance = now;
        try {
            v.show.controller.advance(p.getUniqueId());
        } catch (RuntimeException | LinkageError e) {
            plugin.getLogger().log(Level.SEVERE, "Show failed while advancing", e);
            endShow(v.show);
        }
    }

    public void exit(Player p) {
        end(p.getUniqueId(), p);
    }

    public void stopAll() {
        stopped = true;
        for (UUID id : new ArrayList<>(sessions.keySet())) {
            end(id, Bukkit.getPlayer(id));
        }
        shows.clear();
        keeper.shutdown();
    }

    public void restorePending(Player p) {
        UUID id = p.getUniqueId();
        if (stopped || sessions.containsKey(id)) {
            return;
        }
        keeper.load(id).whenComplete((state, err) -> main(() -> {
            Player now = Bukkit.getPlayer(id);
            if (now == null || sessions.containsKey(id)) {
                return;
            }
            if (err != null) {
                plugin.getLogger().log(Level.WARNING, "Could not read saved state for " + now.getName(), err);
                StateRestore.rescueOrphan(now, plugin.getLogger());
            } else if (state.isPresent()) {
                if (StateRestore.applyPending(now, state.get(), plugin.getLogger())) {
                    keeper.delete(id);
                }
            } else {
                StateRestore.rescueOrphan(now, plugin.getLogger());
            }
        }));
    }

    ViewerSession session(UUID id) {
        return sessions.get(id);
    }

    boolean stopped() {
        return stopped;
    }

    void register(ViewerSession v) {
        sessions.put(v.id, v);
        v.show.members.add(v.id);
    }

    void hideAmongViewers(Player p) {
        for (Player other : new ArrayList<>(hidden.values())) {
            if (other.getUniqueId().equals(p.getUniqueId())) {
                continue;
            }
            safely("visibility", () -> p.hidePlayer(plugin, other));
            safely("visibility", () -> other.hidePlayer(plugin, p));
        }
        hidden.put(p.getUniqueId(), p);
    }

    private void showAmongViewers(UUID id, Player p) {
        Player self = hidden.remove(id);
        Player viewer = p != null ? p : self;
        if (viewer == null) {
            return;
        }
        for (Player other : new ArrayList<>(hidden.values())) {
            safely("visibility", () -> viewer.showPlayer(plugin, other));
            safely("visibility", () -> other.showPlayer(plugin, viewer));
        }
    }

    void run(Show show, ShowController controller) {
        show.controller = controller;
        shows.add(show);
    }

    ShowController.Listener listener(Show show) {
        return new ShowController.Listener() {
            @Override
            public void cardChanged(int index) {
                onCardChanged(show);
            }

            @Override
            public void viewerLeft(UUID who) {
                end(who, Bukkit.getPlayer(who));
            }

            @Override
            public void finished() {
                endShow(show);
            }
        };
    }

    private void onCardChanged(Show show) {
        long now = System.nanoTime();
        for (UUID id : show.members) {
            ViewerSession v = sessions.get(id);
            Player p = Bukkit.getPlayer(id);
            if (v == null || v.phase != ViewerSession.Phase.WATCHING || p == null) {
                continue;
            }
            v.cardStart = now;
            v.podiumFired = false;
            ShowEffects.page(p, plugin.getLogger());
        }
    }

    private void tick() {
        long now = System.nanoTime();
        Duration elapsed = Duration.ofNanos(Math.max(0L, now - lastTick));
        lastTick = now;
        for (Show show : new ArrayList<>(shows)) {
            try {
                show.controller.tick(elapsed);
            } catch (RuntimeException | LinkageError e) {
                plugin.getLogger().log(Level.SEVERE, "Show failed while ticking", e);
                endShow(show);
                continue;
            }
            if (show.controller.finished() || show.members.isEmpty()) {
                endShow(show);
                continue;
            }
            for (UUID id : new ArrayList<>(show.members)) {
                ViewerSession v = sessions.get(id);
                if (v == null || v.phase != ViewerSession.Phase.WATCHING) {
                    continue;
                }
                Player p = Bukkit.getPlayer(id);
                try {
                    render(show, v, p, now);
                } catch (RuntimeException | LinkageError e) {
                    plugin.getLogger().log(Level.SEVERE, "Show failed for a viewer; restoring them", e);
                    end(id, p);
                }
            }
        }
    }

    private void render(Show show, ViewerSession v, Player p, long now) {
        if (p == null || !p.isOnline()) {
            end(v.id, null);
            return;
        }
        if (!camera.mounted(p)) {
            end(v.id, p);
            return;
        }
        v.lockedTicks++;
        if (v.stage == null) {
            if (v.lockedTicks < SETTLE_TICKS) {
                return;
            }
            Location eye = p.getEyeLocation();
            v.stage = new Stage(plugin, p, new Location(eye.getWorld(), eye.getX(), eye.getY(), eye.getZ(), 0f, 0f));
        }
        int index = show.controller.index();
        Card card = show.cards.get(index);
        if (card instanceof Card.Title t && v.style instanceof PackStyle && packIcon.getAsBoolean()) {
            card = new Card.Title(t.server(), t.year(), true);
        }
        Duration inCard = Duration.ofNanos(now - v.cardStart);
        v.stage.apply(CardLayouts.layout(card, index, show.cards.size(), v.style, inCard));
        if (card instanceof Card.PodiumCard podium && !v.podiumFired && !podium.podium().entries().isEmpty()
                && inCard.toMillis() >= CardLayouts.PODIUM_START_MS[0]) {
            v.podiumFired = true;
            ShowEffects.podium(p, v.stage.cardCentre(), plugin.getLogger());
        }
    }

    private void endShow(Show show) {
        shows.remove(show);
        for (UUID id : new ArrayList<>(show.members)) {
            end(id, Bukkit.getPlayer(id));
        }
    }

    void abort(UUID id, Player p) {
        ViewerSession v = sessions.get(id);
        if (v != null && v.phase == ViewerSession.Phase.STARTING) {
            end(id, p);
        }
    }

    void end(UUID id, Player p) {
        ViewerSession v = sessions.remove(id);
        if (v == null) {
            return;
        }
        Show show = v.show;
        show.members.remove(id);
        showAmongViewers(id, p);
        if (v.phase == ViewerSession.Phase.STARTING) {
            packs.cancel(id);
            if (p != null) {
                safely("pack", () -> packs.release(p));
            }
            keeper.delete(id);
            return;
        }
        if (v.stage != null) {
            safely("stage", v.stage::clear);
        }
        if (p != null) {
            safely("camera", () -> camera.unlock(p));
            boolean restored = restore(p, v);
            safely("pack", () -> packs.release(p));
            if (restored) {
                keeper.delete(id);
            }
        } else {
            safely("camera", () -> camera.release(id));
        }
        if (show.controller != null) {
            safely("show", () -> show.controller.leave(id));
        }
        if (show.members.isEmpty()) {
            shows.remove(show);
        }
    }

    private boolean restore(Player p, ViewerSession v) {
        try {
            return StateRestore.apply(p, v.state, plugin.getLogger());
        } catch (RuntimeException | LinkageError e) {
            plugin.getLogger().log(Level.SEVERE, "Could not restore " + p.getName() + "; retrying on next join", e);
            return false;
        }
    }

    private void safely(String what, Runnable step) {
        try {
            step.run();
        } catch (RuntimeException | LinkageError e) {
            plugin.getLogger().log(Level.WARNING, "Could not clean up " + what + " after the show", e);
        }
    }

    void main(Runnable task) {
        if (!plugin.isEnabled()) {
            return;
        }
        if (Bukkit.isPrimaryThread()) {
            task.run();
        } else {
            Bukkit.getScheduler().runTask(plugin, task);
        }
    }
}
