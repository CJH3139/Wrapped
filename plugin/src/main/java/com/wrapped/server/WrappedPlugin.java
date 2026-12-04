package com.wrapped.server;

import com.wrapped.server.bukkit.PackDelivery;
import com.wrapped.server.bukkit.RecordListener;
import com.wrapped.server.bukkit.ShowListener;
import com.wrapped.server.bukkit.ShowManager;
import com.wrapped.server.bukkit.Stage;
import com.wrapped.server.bukkit.WrappedCommand;
import com.wrapped.server.config.ConfigLoader;
import com.wrapped.server.config.PackMode;
import com.wrapped.server.config.WrappedConfig;
import com.wrapped.server.data.Session;
import com.wrapped.server.pack.Pack;
import com.wrapped.server.pack.PackBuilder;
import com.wrapped.server.pack.PackServer;
import com.wrapped.server.show.ViewerStateStore;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

public final class WrappedPlugin extends JavaPlugin implements WrappedCommand.Host, RecordListener.Sink {
    private static final long FLUSH_TICKS = 1200L;
    private static final long REFRESH_TICKS = 36000L;
    private static final long SNAPSHOT_TICKS = 24000L;

    private volatile WrappedConfig config;
    private volatile PackServer packServer;
    private Pack pack;
    private boolean iconInPack;
    private WrappedData data;
    private ShowManager shows;
    private RecordListener records;

    @Override
    public void onEnable() {
        try {
            enable();
        } catch (RuntimeException | LinkageError e) {
            getLogger().log(Level.SEVERE, "Wrapped could not start and has been disabled", e);
            getServer().getPluginManager().disablePlugin(this);
        }
    }

    private void enable() {
        saveDefaultConfig();
        reloadConfig();
        ConfigLoader.Result loaded = ConfigLoader.load(getConfig(), getServer().getMotd());
        loaded.warnings().forEach(w -> getLogger().warning("config.yml: " + w));
        config = loaded.config();

        int leftovers = Stage.removeLeftovers(getServer());
        if (leftovers > 0) {
            getLogger().info("Removed " + leftovers + " leftover show entities");
        }

        Path root = getServer().getWorldContainer().toPath();
        Path folder = getDataFolder().toPath();
        data = new WrappedData(getLogger(), root, folder, statsDir(root), () -> config, this::onMain,
                Bukkit::savePlayers);

        Optional<byte[]> icon = data.serverIcon();
        pack = PackBuilder.build(icon);
        iconInPack = icon.isPresent();
        startPackServer();

        PackDelivery delivery = new PackDelivery(this, () -> config, pack, () -> packServer);
        shows = new ShowManager(this, () -> config, data.years(), new ViewerStateStore(folder.resolve("viewers")),
                delivery, () -> iconInPack && config.packMode() == PackMode.AUTO && packServer != null,
                this::yearsWithData);
        records = new RecordListener(this);

        getServer().getPluginManager().registerEvents(delivery, this);
        getServer().getPluginManager().registerEvents(new ShowListener(shows), this);
        getServer().getPluginManager().registerEvents(records, this);

        PluginCommand command = getCommand("wrapped");
        if (command == null) {
            throw new IllegalStateException("plugin.yml does not declare the wrapped command");
        }
        WrappedCommand executor = new WrappedCommand(this);
        command.setExecutor(executor);
        command.setTabCompleter(executor);

        data.start();
        records.openOnline(getServer().getOnlinePlayers());
        for (Player p : getServer().getOnlinePlayers()) {
            shows.restorePending(p);
        }

        getServer().getScheduler().runTaskTimerAsynchronously(this, data::flushAsync, FLUSH_TICKS, FLUSH_TICKS);
        getServer().getScheduler().runTaskTimer(this, data::refresh, REFRESH_TICKS, REFRESH_TICKS);
        getServer().getScheduler().runTaskTimer(this, data::checkSnapshot, SNAPSHOT_TICKS, SNAPSHOT_TICKS);
    }

    @Override
    public void onDisable() {
        if (shows != null) {
            try {
                shows.stopAll();
            } catch (RuntimeException | LinkageError e) {
                getLogger().log(Level.SEVERE, "Could not restore every viewer while disabling", e);
            }
        }
        getServer().getScheduler().cancelTasks(this);
        List<Session> open = List.of();
        if (records != null) {
            try {
                open = records.closeAll();
            } catch (RuntimeException | LinkageError e) {
                getLogger().log(Level.WARNING, "Could not close live sessions", e);
            }
        }
        if (data != null) {
            data.close(open);
        }
        stopPackServer();
        shows = null;
        records = null;
        data = null;
        pack = null;
    }

    @Override
    public WrappedConfig config() {
        return config;
    }

    @Override
    public Set<Integer> yearsWithData() {
        WrappedData d = data;
        return d == null ? Set.of() : d.knownYears();
    }

    @Override
    public ShowManager shows() {
        return shows;
    }

    @Override
    public void session(Session s) {
        WrappedData d = data;
        if (d != null) {
            d.recordSession(s);
        }
    }

    @Override
    public void chat(UUID id, String name, LocalDate day) {
        WrappedData d = data;
        if (d != null) {
            d.recordChat(id, name, day);
        }
    }

    @Override
    public void reload(CommandSender sender) {
        String motd = getServer().getMotd();
        File file = new File(getDataFolder(), "config.yml");
        info(sender, "Reloading Wrapped...");
        getServer().getScheduler().runTaskAsynchronously(this, () -> {
            YamlConfiguration yaml = new YamlConfiguration();
            String failure = null;
            try {
                if (file.isFile()) {
                    yaml.load(file);
                }
            } catch (IOException | InvalidConfigurationException e) {
                failure = e.getMessage();
            }
            ConfigLoader.Result result = failure == null ? ConfigLoader.load(yaml, motd) : null;
            String error = failure;
            onMain(() -> applyReload(sender, result, error));
        });
    }

    @Override
    public void exportPack(CommandSender sender) {
        WrappedData d = data;
        if (d == null) {
            return;
        }
        Path target = getDataFolder().toPath().resolve("wrapped-pack.zip");
        info(sender, "Building the Wrapped resource pack...");
        d.exportPack(target,
                sha1 -> onMain(() -> info(sender, "Wrote " + target.toAbsolutePath() + " (sha1 " + sha1 + ")")),
                failure -> onMain(() -> error(sender, "Could not export the pack: " + failure)));
    }

    private void applyReload(CommandSender sender, ConfigLoader.Result result, String failure) {
        if (data == null) {
            return;
        }
        if (result == null) {
            getLogger().warning("config.yml could not be read, keeping the old settings: " + failure);
            error(sender, "config.yml has an error, kept the old settings. See the console.");
            return;
        }
        WrappedConfig old = config;
        config = result.config();
        result.warnings().forEach(w -> getLogger().warning("config.yml: " + w));
        if (old.packMode() != config.packMode() || old.packPort() != config.packPort()
                || (config.packMode() == PackMode.AUTO && packServer == null)) {
            stopPackServer();
            startPackServer();
        }
        data.refresh();
        for (String w : result.warnings()) {
            error(sender, w);
        }
        info(sender, "Wrapped reloaded.");
    }

    private void startPackServer() {
        if (config.packMode() != PackMode.AUTO || pack == null) {
            return;
        }
        PackServer s = new PackServer(config.packPort(), pack);
        try {
            s.start();
            packServer = s;
            getLogger().info("Serving the Wrapped resource pack on port " + s.port());
        } catch (IOException | RuntimeException e) {
            s.stop();
            getLogger().warning("Could not open port " + config.packPort() + " for the Wrapped resource pack ("
                    + e.getMessage() + "). Shows will play without it. Free the port, change pack.port, or set"
                    + " pack.mode: external in config.yml.");
        }
    }

    private void stopPackServer() {
        PackServer s = packServer;
        packServer = null;
        if (s != null) {
            try {
                s.stop();
            } catch (RuntimeException e) {
                getLogger().log(Level.WARNING, "Could not stop the Wrapped pack server", e);
            }
        }
    }

    private Path statsDir(Path root) {
        List<World> worlds = getServer().getWorlds();
        Path world = worlds.isEmpty() ? root.resolve("world") : worlds.get(0).getWorldFolder().toPath();
        return world.resolve("stats");
    }

    private void onMain(Runnable task) {
        if (!isEnabled()) {
            return;
        }
        if (Bukkit.isPrimaryThread()) {
            task.run();
            return;
        }
        try {
            getServer().getScheduler().runTask(this, task);
        } catch (RuntimeException e) {
            getLogger().log(Level.FINE, "Skipped a main-thread task while disabling", e);
        }
    }

    private static void info(CommandSender sender, String message) {
        sender.sendMessage(Component.text(message, NamedTextColor.YELLOW));
    }

    private static void error(CommandSender sender, String message) {
        sender.sendMessage(Component.text(message, NamedTextColor.RED));
    }
}
