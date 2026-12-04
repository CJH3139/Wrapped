package com.wrapped.server.bukkit;

import com.wrapped.server.data.LiveSessions;
import com.wrapped.server.data.Session;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

public final class RecordListener implements Listener {
    public interface Sink {
        void session(Session s);

        void chat(UUID id, String name, LocalDate day);
    }

    private final Sink sink;
    private final LiveSessions live = new LiveSessions();

    public RecordListener(Sink sink) {
        this.sink = sink;
    }

    public void openOnline(Iterable<? extends Player> players) {
        LocalDateTime now = LocalDateTime.now();
        for (Player p : players) {
            live.open(p.getUniqueId(), p.getName(), now);
        }
    }

    public List<Session> closeAll() {
        return live.closeAll(LocalDateTime.now());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        live.open(e.getPlayer().getUniqueId(), e.getPlayer().getName(), LocalDateTime.now());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        live.close(e.getPlayer().getUniqueId(), LocalDateTime.now()).ifPresent(sink::session);
    }

    @SuppressWarnings("deprecation")
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChat(AsyncPlayerChatEvent e) {
        Player p = e.getPlayer();
        sink.chat(p.getUniqueId(), p.getName(), LocalDate.now());
    }
}
