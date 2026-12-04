package com.wrapped.server.bukkit;

import com.wrapped.server.config.PartyAdvance;
import com.wrapped.server.config.WrappedConfig;
import com.wrapped.server.data.ServerYear;
import com.wrapped.server.data.YearCache;
import com.wrapped.server.deck.Card;
import com.wrapped.server.deck.DeckBuilder;
import com.wrapped.server.render.PackStyle;
import com.wrapped.server.render.PlainStyle;
import com.wrapped.server.show.ShowController;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;

final class ShowStarter {
    private static final int STAGE_HEIGHT = 64;

    private final ShowManager manager;
    private final Supplier<WrappedConfig> config;
    private final YearCache years;
    private final PackDelivery packs;
    private final Camera camera;
    private final StateKeeper keeper;
    private final Logger log;
    private final Supplier<Set<Integer>> yearsWithData;
    private final Map<UUID, Long> lastStart = new HashMap<>();

    ShowStarter(ShowManager manager, Supplier<WrappedConfig> config, YearCache years, PackDelivery packs,
            Camera camera, StateKeeper keeper, Logger log, Supplier<Set<Integer>> yearsWithData) {
        this.yearsWithData = yearsWithData;
        this.manager = manager;
        this.config = config;
        this.years = years;
        this.packs = packs;
        this.camera = camera;
        this.keeper = keeper;
        this.log = log;
    }

    void request(Player host, int year, boolean party, boolean bare) {
        UUID id = host.getUniqueId();
        if (manager.session(id) != null) {
            host.sendMessage("You are already watching.");
            return;
        }
        if (host.getScoreboardTags().contains(Camera.VIEWER_TAG)) {
            host.sendMessage("Your last show is still being cleaned up. Try again in a moment.");
            return;
        }
        long now = System.currentTimeMillis();
        Long last = lastStart.get(id);
        long cooldown = config.get().cooldown().toMillis();
        if (last != null && now - last < cooldown) {
            long seconds = (cooldown - (now - last) + 999) / 1000;
            host.sendMessage("You can watch again in " + seconds + "s.");
            return;
        }
        lastStart.put(id, now);
        load(id, year, party, bare);
    }

    private void load(UUID id, int year, boolean party, boolean bare) {
        Player host = Bukkit.getPlayer(id);
        if (host == null) {
            return;
        }
        CompletableFuture<ServerYear> future = years.get(year);
        if (!future.isDone()) {
            host.sendMessage("Reading the server's history...");
        }
        future.whenComplete((y, err) -> manager.main(() -> {
            if (err != null) {
                log.log(Level.WARNING, "Could not build the year " + year, err);
                Player p = Bukkit.getPlayer(id);
                if (p != null) {
                    p.sendMessage("Could not read the server's history. Check the console.");
                }
                return;
            }
            begin(id, y, year, party, bare);
        }));
    }

    private void begin(UUID hostId, ServerYear y, int year, boolean party, boolean bare) {
        Player host = Bukkit.getPlayer(hostId);
        if (manager.stopped() || host == null || manager.session(hostId) != null) {
            return;
        }
        WrappedConfig cfg = config.get();
        List<Card> cards = DeckBuilder.build(y, cfg);
        if (DeckBuilder.isEmpty(cards)) {
            OptionalInt fallback = CommandArgs.fallbackYear(bare, year, LocalDate.now());
            if (fallback.isPresent()) {
                load(hostId, fallback.getAsInt(), party, false);
            } else {
                host.sendMessage(CommandArgs.noData(year, yearsWithData.get()));
            }
            return;
        }
        ShowController.Mode mode = !party ? ShowController.Mode.SOLO
                : cfg.partyAdvance() == PartyAdvance.TIMER ? ShowController.Mode.PARTY_TIMER
                : ShowController.Mode.PARTY_HOST;
        Show show = new Show(cards, hostId, mode, party ? cfg.partyCardSeconds() : Duration.ZERO);
        List<Player> audience = new ArrayList<>();
        if (party) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (manager.session(p.getUniqueId()) == null && !p.isDead()
                        && !p.getScoreboardTags().contains(Camera.VIEWER_TAG)) {
                    audience.add(p);
                }
            }
        } else if (!host.isDead()) {
            audience.add(host);
        }
        List<CompletableFuture<Void>> ready = new ArrayList<>();
        for (Player p : audience) {
            ready.add(prepare(show, p));
        }
        CompletableFuture.allOf(ready.toArray(CompletableFuture[]::new))
                .whenComplete((v, e) -> manager.main(() -> launch(show)));
    }

    static ShowController.Mode startMode(ShowController.Mode requested, UUID host, Set<UUID> watching) {
        if (requested == ShowController.Mode.PARTY_HOST && !watching.contains(host)) {
            return ShowController.Mode.PARTY_TIMER;
        }
        return requested;
    }

    private CompletableFuture<Void> prepare(Show show, Player p) {
        UUID id = p.getUniqueId();
        CompletableFuture<Void> done = new CompletableFuture<>();
        ViewerSession v;
        try {
            v = new ViewerSession(id, show, StateRestore.capture(p));
            manager.register(v);
        } catch (RuntimeException | LinkageError e) {
            log.log(Level.SEVERE, "Could not prepare " + p.getName() + " for the show", e);
            manager.abort(id, p);
            done.complete(null);
            return done;
        }
        keeper.save(List.of(v.state)).whenComplete((ok, err) -> manager.main(() -> {
            try {
                if (manager.session(id) != v) {
                    done.complete(null);
                    return;
                }
                Player now = Bukkit.getPlayer(id);
                if (err != null || now == null) {
                    if (err != null) {
                        log.log(Level.SEVERE, "Could not save viewer state; show not started", err);
                    }
                    manager.abort(id, now);
                    done.complete(null);
                    return;
                }
                packs.offer(now).whenComplete((loaded, e) -> manager.main(() -> {
                    if (manager.session(id) == v) {
                        v.style = Boolean.TRUE.equals(loaded) ? new PackStyle() : new PlainStyle();
                    }
                    done.complete(null);
                }));
            } catch (RuntimeException | LinkageError e) {
                log.log(Level.SEVERE, "Could not prepare a viewer for the show", e);
                manager.abort(id, Bukkit.getPlayer(id));
                done.complete(null);
            }
        }));
        return done;
    }

    private void launch(Show show) {
        List<ViewerSession> ready = new ArrayList<>();
        for (UUID id : new ArrayList<>(show.members)) {
            ViewerSession v = manager.session(id);
            if (v == null || v.show != show) {
                continue;
            }
            Player p = Bukkit.getPlayer(id);
            try {
                if (v.style == null || p == null || p.isDead()) {
                    manager.abort(id, p);
                    continue;
                }
                v.state = StateRestore.capture(p);
                ready.add(v);
            } catch (RuntimeException | LinkageError e) {
                log.log(Level.SEVERE, "Could not start the show for a viewer", e);
                manager.abort(id, p);
            }
        }
        if (ready.isEmpty()) {
            return;
        }
        keeper.save(ready.stream().map(v -> v.state).toList()).whenComplete((ok, err) -> manager.main(() -> {
            if (err == null) {
                try {
                    lockAll(show, ready);
                    return;
                } catch (RuntimeException | LinkageError e) {
                    log.log(Level.SEVERE, "Could not start the show", e);
                    for (ViewerSession v : ready) {
                        manager.end(v.id, Bukkit.getPlayer(v.id));
                    }
                    return;
                }
            }
            log.log(Level.SEVERE, "Could not save viewer state; show not started", err);
            for (ViewerSession v : ready) {
                manager.abort(v.id, Bukkit.getPlayer(v.id));
            }
        }));
    }

    private void lockAll(Show show, List<ViewerSession> ready) {
        long now = System.nanoTime();
        Set<UUID> watching = new LinkedHashSet<>();
        for (ViewerSession v : ready) {
            if (manager.session(v.id) != v) {
                continue;
            }
            Player p = Bukkit.getPlayer(v.id);
            if (p == null || p.isDead()) {
                manager.abort(v.id, p);
                continue;
            }
            v.phase = ViewerSession.Phase.WATCHING;
            v.cardStart = now;
            v.lastAdvance = now;
            boolean locked;
            try {
                Location at = p.getLocation();
                Location eye = new Location(at.getWorld(), at.getX(), at.getWorld().getMaxHeight() + STAGE_HEIGHT,
                        at.getZ(), 0f, 0f);
                locked = camera.lock(p, eye);
            } catch (RuntimeException | LinkageError e) {
                log.log(Level.SEVERE, "Could not lock the camera for " + p.getName(), e);
                locked = false;
            }
            if (!locked) {
                manager.end(v.id, p);
                p.sendMessage("The show could not start here.");
                continue;
            }
            watching.add(v.id);
            manager.hideAmongViewers(p);
        }
        if (watching.isEmpty()) {
            return;
        }
        ShowController.Mode mode = startMode(show.mode, show.host, watching);
        manager.run(show, new ShowController(show.cards, show.host, watching, mode, show.cardTime,
                manager.listener(show)));
    }
}
