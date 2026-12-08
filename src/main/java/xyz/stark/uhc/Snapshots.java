package xyz.stark.uhc;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Saves a player's survival state to disk before they enter the event and puts it
 * back afterwards, so an event never destroys anyone's items (even across crashes).
 */
final class Snapshots {
    private final StarkUHC plugin;
    private final File dir;
    /** Players currently being sent home, so the containment check lets them leave. */
    final java.util.Set<UUID> restoring = new java.util.HashSet<>();

    Snapshots(StarkUHC plugin) {
        this.plugin = plugin;
        this.dir = new File(plugin.getDataFolder(), "snapshots");
        if (!dir.isDirectory() && !dir.mkdirs()) {
            plugin.getLogger().severe("Cannot create snapshot folder " + dir);
        }
    }

    private File file(UUID id) {
        return new File(dir, id + ".yml");
    }

    boolean has(UUID id) {
        return file(id).isFile();
    }

    /** Returns false if the state could not be written; the caller must then leave the player alone. */
    boolean save(Player p) {
        if (has(p.getUniqueId())) {
            return true; // never overwrite the real survival state with event items
        }
        p.closeInventory();
        YamlConfiguration y = new YamlConfiguration();
        Location l = p.getLocation();
        y.set("world", l.getWorld().getName());
        y.set("x", l.getX());
        y.set("y", l.getY());
        y.set("z", l.getZ());
        y.set("yaw", l.getYaw());
        y.set("pitch", l.getPitch());
        y.set("gamemode", p.getGameMode().name());
        y.set("inventory", java.util.Arrays.asList(p.getInventory().getContents()));
        y.set("ender", java.util.Arrays.asList(p.getEnderChest().getContents()));
        y.set("level", p.getLevel());
        y.set("exp", p.getExp());
        y.set("health", p.getHealth());
        y.set("food", p.getFoodLevel());
        y.set("saturation", p.getSaturation());
        y.set("effects", List.copyOf(p.getActivePotionEffects()));
        try {
            y.save(file(p.getUniqueId()));
            return true;
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not save snapshot of " + p.getName(), e);
            return false;
        }
    }

    /** Wipes a player to a fresh UHC start. */
    static void reset(Player p) {
        p.closeInventory();
        p.getInventory().clear();
        p.getEnderChest().clear();
        p.setItemOnCursor(null);
        clearEffects(p);
        p.setLevel(0);
        p.setExp(0);
        p.setHealth(maxHealth(p));
        p.setAbsorptionAmount(0);
        p.setFoodLevel(20);
        p.setSaturation(8f);
        p.setFireTicks(0);
        p.setFallDistance(0);
    }

    static double maxHealth(Player p) {
        AttributeInstance a = p.getAttribute(Attribute.MAX_HEALTH);
        return a == null ? 20 : a.getValue();
    }

    private static void clearEffects(Player p) {
        for (PotionEffect e : p.getActivePotionEffects()) {
            p.removePotionEffect(e.getType());
        }
    }

    void restore(Player p) {
        File f = file(p.getUniqueId());
        if (!f.isFile() || p.isDead()) {
            return; // dead players are restored after respawn
        }
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        reset(p);

        org.bukkit.World world = Bukkit.getWorld(y.getString("world", ""));
        Location spawn = plugin.settings().spawn();
        Location to = spawn != null ? spawn : world == null
                ? Bukkit.getWorlds().get(0).getSpawnLocation()
                : new Location(world, y.getDouble("x"), y.getDouble("y"), y.getDouble("z"),
                        (float) y.getDouble("yaw"), (float) y.getDouble("pitch"));
        restoring.add(p.getUniqueId());
        boolean moved;
        try {
            moved = p.teleport(to);
        } finally {
            restoring.remove(p.getUniqueId());
        }
        if (!moved) {
            plugin.getLogger().warning("Teleport blocked while restoring " + p.getName() + "; will retry on next join.");
            return;
        }
        p.setGameMode(GameMode.valueOf(y.getString("gamemode", "SURVIVAL")));
        p.getInventory().setContents(items(y.getList("inventory"), p.getInventory().getSize()));
        p.getEnderChest().setContents(items(y.getList("ender"), p.getEnderChest().getSize()));
        p.setLevel(y.getInt("level"));
        p.setExp((float) y.getDouble("exp"));
        p.setHealth(Math.max(1, Math.min(maxHealth(p), y.getDouble("health", 20))));
        p.setFoodLevel(y.getInt("food", 20));
        p.setSaturation((float) y.getDouble("saturation", 5));
        List<?> effects = y.getList("effects");
        if (effects != null) {
            for (Object o : effects) {
                if (o instanceof PotionEffect e) {
                    p.addPotionEffect(e);
                }
            }
        }
        if (!f.delete()) {
            plugin.getLogger().severe("Could not delete " + f + " (delete it by hand to avoid a repeat restore)");
        }
    }

    private static ItemStack[] items(List<?> list, int size) {
        ItemStack[] out = new ItemStack[size];
        if (list != null) {
            for (int i = 0; i < Math.min(size, list.size()); i++) {
                if (list.get(i) instanceof ItemStack s) {
                    out[i] = s;
                }
            }
        }
        return out;
    }
}
