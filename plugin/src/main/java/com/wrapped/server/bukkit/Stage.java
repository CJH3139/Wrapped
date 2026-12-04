package com.wrapped.server.bukkit;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.wrapped.server.render.Element;
import com.wrapped.server.render.Element.BackgroundEl;
import com.wrapped.server.render.Element.BlockEl;
import com.wrapped.server.render.Element.HeadEl;
import com.wrapped.server.render.Element.ItemEl;
import com.wrapped.server.render.Element.TextEl;
import com.wrapped.server.render.PackStyle;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class Stage {
    public static final String TAG = "wrapped_show";

    private static final Map<UUID, PlayerProfile> PROFILES = new ConcurrentHashMap<>();
    private static final int WIDE_LINE = 4096;

    private final Plugin plugin;
    private final Player viewer;
    private final Location base;
    private final Map<String, Display> entities = new HashMap<>();
    private final Map<String, Element> last = new HashMap<>();
    private final Set<String> failed = new HashSet<>();

    public Stage(Plugin plugin, Player viewer, Location origin) {
        this.plugin = plugin;
        this.viewer = viewer;
        this.base = new Location(origin.getWorld(), origin.getX(), origin.getY(), StageMath.worldZ(origin.getZ()),
                180f, 0f);
    }

    public Location cardCentre() {
        return base.clone();
    }

    public void apply(List<Element> els) {
        Set<String> seen = new HashSet<>();
        for (Element el : els) {
            String key = el.key();
            seen.add(key);
            if (failed.contains(key)) {
                continue;
            }
            try {
                place(el);
            } catch (RuntimeException | LinkageError e) {
                failed.add(key);
                plugin.getLogger().log(Level.WARNING, "Could not show card element " + key, e);
            }
        }
        Iterator<Map.Entry<String, Display>> it = entities.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, Display> entry = it.next();
            if (!seen.contains(entry.getKey())) {
                entry.getValue().remove();
                last.remove(entry.getKey());
                it.remove();
            }
        }
    }

    public void clear() {
        for (Display d : entities.values()) {
            d.remove();
        }
        entities.clear();
        last.clear();
        failed.clear();
    }

    public static int removeLeftovers(Server server) {
        int removed = 0;
        for (World world : server.getWorlds()) {
            for (Entity e : world.getEntities()) {
                if (e.getScoreboardTags().contains(TAG)) {
                    e.remove();
                    removed++;
                }
            }
        }
        return removed;
    }

    private void place(Element el) {
        String key = el.key();
        Display current = entities.get(key);
        Element prev = last.get(key);
        if (current == null || !current.isValid() || prev == null || prev.getClass() != el.getClass()) {
            if (current != null) {
                current.remove();
            }
            entities.put(key, spawn(el));
            last.put(key, el);
        } else if (!prev.equals(el)) {
            update(current, prev, el);
            last.put(key, el);
        }
    }

    private Display spawn(Element el) {
        if (el instanceof TextEl t) {
            return Spawner.spawn(plugin, viewer, base, TextDisplay.class, d -> {
                common(d);
                text(d, t);
                d.setTransformation(textTransform(t));
            });
        } else if (el instanceof BackgroundEl b) {
            return Spawner.spawn(plugin, viewer, base, TextDisplay.class, d -> {
                common(d);
                background(d, b);
            });
        } else if (el instanceof ItemEl i) {
            return Spawner.spawn(plugin, viewer, base, ItemDisplay.class, d -> {
                common(d);
                d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.GUI);
                d.setItemStack(item(i.material()));
                d.setTransformation(itemTransform(i.x(), i.y(), i.scale()));
            });
        } else if (el instanceof HeadEl h) {
            ItemDisplay head = Spawner.spawn(plugin, viewer, base, ItemDisplay.class, d -> {
                common(d);
                d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.GUI);
                d.setItemStack(new ItemStack(Material.PLAYER_HEAD));
                d.setTransformation(itemTransform(h.x(), h.y(), h.scale()));
            });
            skin(head, h);
            return head;
        }
        BlockEl b = (BlockEl) el;
        return Spawner.spawn(plugin, viewer, base, BlockDisplay.class, d -> {
            common(d);
            d.setBlock(Bukkit.createBlockData(b.blockData()));
            d.setTransformation(blockTransform(b));
        });
    }

    private void update(Display d, Element prev, Element el) {
        d.setInterpolationDelay(0);
        d.setInterpolationDuration(2);
        if (el instanceof TextEl t) {
            text((TextDisplay) d, t);
            d.setTransformation(textTransform(t));
        } else if (el instanceof BackgroundEl b) {
            background((TextDisplay) d, b);
        } else if (el instanceof ItemEl i) {
            if (!((ItemEl) prev).material().equals(i.material())) {
                ((ItemDisplay) d).setItemStack(item(i.material()));
            }
            d.setTransformation(itemTransform(i.x(), i.y(), i.scale()));
        } else if (el instanceof HeadEl h) {
            HeadEl old = (HeadEl) prev;
            if (!Objects.equals(old.owner(), h.owner()) || !Objects.equals(old.name(), h.name())) {
                ((ItemDisplay) d).setItemStack(new ItemStack(Material.PLAYER_HEAD));
                skin((ItemDisplay) d, h);
            }
            d.setTransformation(itemTransform(h.x(), h.y(), h.scale()));
        } else if (el instanceof BlockEl b) {
            if (!((BlockEl) prev).blockData().equals(b.blockData())) {
                ((BlockDisplay) d).setBlock(Bukkit.createBlockData(b.blockData()));
            }
            d.setTransformation(blockTransform(b));
        }
    }

    private static void common(Display d) {
        d.setBillboard(Display.Billboard.FIXED);
        d.setBrightness(new Display.Brightness(15, 15));
        d.setShadowRadius(0f);
        d.setShadowStrength(0f);
    }

    private static void text(TextDisplay d, TextEl t) {
        d.text(Component.text(t.text()).font(Key.key(t.font())).color(TextColor.color(t.argbColor() & 0xFFFFFF)));
        d.setLineWidth(WIDE_LINE);
        d.setShadowed(t.shadow());
        d.setTextOpacity((byte) ((t.argbColor() >>> 24) & 0xFF));
        d.setBackgroundColor(Color.fromARGB(t.argbBackground()));
    }

    private static void background(TextDisplay d, BackgroundEl b) {
        d.setLineWidth(WIDE_LINE);
        d.setShadowed(false);
        if (b.glyph().isEmpty()) {
            d.text(Component.text(" "));
            d.setBackgroundColor(Color.fromARGB(b.argbFallback()));
            d.setTransformation(transform(0f, StageMath.plainLocalY(), -StageMath.BG_BEHIND,
                    new Vector3f(StageMath.plainScaleX(), StageMath.plainScaleY(), 1f)));
        } else {
            d.text(Component.text(StageMath.packGrid(b.glyph())).font(Key.key(PackStyle.BG_FONT))
                    .color(TextColor.color(0xFFFFFF)));
            d.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
            float s = StageMath.packScale();
            d.setTransformation(transform(0f, StageMath.packLocalY(), -StageMath.BG_BEHIND, new Vector3f(s, s, s)));
        }
    }

    private static ItemStack item(String material) {
        Material m = Material.matchMaterial(material);
        if (m == null || !m.isItem()) {
            throw new IllegalArgumentException("Unknown item " + material);
        }
        return new ItemStack(m);
    }

    private void skin(ItemDisplay d, HeadEl h) {
        if (h.owner() == null) {
            return;
        }
        PlayerProfile cached = PROFILES.get(h.owner());
        if (cached != null) {
            applySkin(d, cached);
            return;
        }
        PlayerProfile profile = Bukkit.createProfile(h.owner(), h.name());
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                profile.complete(true);
            } catch (RuntimeException | LinkageError e) {
                return;
            }
            PROFILES.put(h.owner(), profile);
            if (plugin.isEnabled()) {
                Bukkit.getScheduler().runTask(plugin, () -> {
                    Element now = last.get(h.key());
                    if (d.isValid() && now instanceof HeadEl head && Objects.equals(head.owner(), h.owner())) {
                        applySkin(d, profile);
                    }
                });
            }
        });
    }

    private static void applySkin(ItemDisplay d, PlayerProfile profile) {
        ItemStack stack = new ItemStack(Material.PLAYER_HEAD);
        if (stack.getItemMeta() instanceof SkullMeta meta) {
            meta.setPlayerProfile(profile);
            stack.setItemMeta(meta);
        }
        d.setItemStack(stack);
    }

    private static Transformation textTransform(TextEl t) {
        float s = t.scale();
        return transform(StageMath.localX(t.x()), StageMath.textLocalY(t.y(), t.text(), s), 0f,
                new Vector3f(s, s, s));
    }

    private static Transformation itemTransform(float x, float y, float scale) {
        return transform(StageMath.localX(x), StageMath.localY(y), 0f, new Vector3f(scale, scale, scale));
    }

    private static Transformation blockTransform(BlockEl b) {
        float w = b.w() * StageMath.UNIT;
        float h = b.h() * StageMath.UNIT;
        float depth = w == 0f || h == 0f ? 0f : StageMath.BLOCK_DEPTH;
        return transform(StageMath.localX(b.x()) - w / 2f, StageMath.localY(b.y()) - h / 2f, -depth / 2f,
                new Vector3f(w, h, depth));
    }

    private static Transformation transform(float x, float y, float z, Vector3f scale) {
        return new Transformation(new Vector3f(x, y, z), new Quaternionf(), scale, new Quaternionf());
    }
}
