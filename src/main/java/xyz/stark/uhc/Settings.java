package xyz.stark.uhc;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Typed view of config.yml; numeric values are editable from the host panel. */
final class Settings {
    enum Num {
        MIN_PLAYERS("min-players", 2, 1, 100, 1, Material.PLAYER_HEAD, "أقل عدد لاعبين", "Minimum players"),
        TEAM_SIZE("team-size", 1, 1, 6, 1, Material.WHITE_BANNER, "حجم الفريق", "Team size"),
        BORDER_SIZE("border-size", 2000, 200, 10000, 100, Material.IRON_BARS, "قطر الحدود", "Border diameter"),
        BORDER_END("border-end-size", 100, 20, 1000, 10, Material.COBWEB, "قطر الحدود النهائي", "Final border diameter"),
        FINAL_HEAL("final-heal-minutes", 10, 0, 180, 1, Material.GOLDEN_APPLE, "دقيقة الشفاء الأخير", "Final heal minute"),
        PVP("pvp-minutes", 20, 0, 180, 1, Material.DIAMOND_SWORD, "دقيقة تفعيل القتال", "PvP minute"),
        BORDER_AT("border-minutes", 45, 1, 240, 1, Material.CLOCK, "دقيقة بدء التقلص", "Border shrink minute"),
        SHRINK("shrink-minutes", 15, 1, 120, 1, Material.HOPPER, "مدة التقلص بالدقائق", "Shrink duration (min)"),
        GLOW("glow-minutes", 5, 0, 60, 1, Material.GLOWSTONE_DUST, "التوهج بعد التقلص (دقائق)", "Glow after shrink (min)"),
        COUNTDOWN("countdown-seconds", 15, 3, 60, 1, Material.REPEATER, "العد التنازلي (ثوان)", "Countdown (seconds)"),
        REJOIN("rejoin-minutes", 5, 0, 30, 1, Material.ENDER_PEARL, "مهلة العودة (دقائق)", "Rejoin window (min)"),
        COMBAT_TAG("combat-tag-seconds", 20, 0, 60, 5, Material.IRON_AXE, "مدة وسم القتال (ثوان)", "Combat tag (seconds)"),
        STARTER_FOOD("starter-food", 8, 0, 64, 1, Material.COOKED_BEEF, "طعام البداية", "Starter food"),
        DIAMOND_LIMIT("diamond-limit", 16, 1, 128, 1, Material.DIAMOND, "حد الألماس", "Diamond limit");

        final String key;
        final int def;
        final int min;
        final int max;
        final int step;
        final Material icon;
        private final String ar;
        private final String en;

        Num(String key, int def, int min, int max, int step, Material icon, String ar, String en) {
            this.key = key;
            this.def = def;
            this.min = min;
            this.max = max;
            this.step = step;
            this.icon = icon;
            this.ar = ar;
            this.en = en;
        }

        String label() {
            return Text.t(ar, en);
        }
    }

    private final StarkUHC plugin;
    final Set<Scenario> scenarios = EnumSet.noneOf(Scenario.class);

    Settings(StarkUHC plugin) {
        this.plugin = plugin;
        load();
    }

    private FileConfiguration cfg() {
        return plugin.getConfig();
    }

    void load() {
        Text.arabic = !"en".equalsIgnoreCase(cfg().getString("language", "ar"));
        scenarios.clear();
        for (String name : cfg().getStringList("scenarios")) {
            try {
                scenarios.add(Scenario.valueOf(name.toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException e) {
                plugin.getLogger().warning("Unknown scenario in config: " + name);
            }
        }
    }

    int get(Num n) {
        return Math.max(n.min, Math.min(n.max, cfg().getInt("settings." + n.key, n.def)));
    }

    void set(Num n, int value) {
        cfg().set("settings." + n.key, Math.max(n.min, Math.min(n.max, value)));
        plugin.saveConfig();
    }

    boolean flag(String key) {
        return cfg().getBoolean("settings." + key, true);
    }

    void toggleFlag(String key) {
        cfg().set("settings." + key, !flag(key));
        plugin.saveConfig();
    }

    /** Off unless the host turns it on. */
    boolean spawnOnServerJoin() {
        return cfg().getBoolean("settings.spawn-on-server-join", false);
    }

    void toggleSpawnOnServerJoin() {
        cfg().set("settings.spawn-on-server-join", !spawnOnServerJoin());
        plugin.saveConfig();
    }

    /** The host's spawn, or null if unset or its world is not loaded. */
    Location spawn() {
        World world = Bukkit.getWorld(cfg().getString("spawn.world", ""));
        if (world == null) {
            return null;
        }
        return new Location(world, cfg().getDouble("spawn.x"), cfg().getDouble("spawn.y"), cfg().getDouble("spawn.z"),
                (float) cfg().getDouble("spawn.yaw"), (float) cfg().getDouble("spawn.pitch"));
    }

    void setSpawn(Location l) {
        if (l == null) {
            cfg().set("spawn", null);
        } else {
            cfg().set("spawn.world", l.getWorld().getName());
            cfg().set("spawn.x", l.getX());
            cfg().set("spawn.y", l.getY());
            cfg().set("spawn.z", l.getZ());
            cfg().set("spawn.yaw", l.getYaw());
            cfg().set("spawn.pitch", l.getPitch());
        }
        plugin.saveConfig();
    }

    boolean on(Scenario s) {
        return scenarios.contains(s);
    }

    void toggle(Scenario s) {
        if (!scenarios.remove(s)) {
            scenarios.add(s);
        }
        List<String> names = new ArrayList<>();
        scenarios.forEach(x -> names.add(x.name()));
        cfg().set("scenarios", names);
        plugin.saveConfig();
    }

    String serverName() {
        return Text.escape(cfg().getString("server-name", "STARK"));
    }

    String footer() {
        return Text.escape(cfg().getString("footer", "stark-mc.net"));
    }
}
