package xyz.stark.uhc;

import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Typed view of all settings files; most values are also editable from the host panel. */
final class Settings {
    static final String TIMELINE = "game/timeline.yml";
    static final String BORDER = "game/border.yml";
    static final String TEAMS = "game/teams.yml";
    static final String WORLD = "game/world.yml";
    static final String RULES = "game/rules.yml";
    static final String SCENARIOS = "scenarios.yml";
    static final String TIMER = "display/timer.yml";
    static final String DISCORD = "discord.yml";

    enum Num {
        MIN_PLAYERS(RULES, "min-players", 2, 1, 100, 1, Material.PLAYER_HEAD, "أقل عدد لاعبين", "Minimum players"),
        TEAM_SIZE(TEAMS, "team-size", 1, 1, 6, 1, Material.WHITE_BANNER, "حجم الفريق", "Team size"),
        BORDER_SIZE(BORDER, "size", 2000, 200, 10000, 100, Material.IRON_BARS, "قطر الحدود", "Border diameter"),
        BORDER_END(BORDER, "end-size", 100, 20, 1000, 10, Material.COBWEB, "قطر الحدود النهائي", "Final border diameter"),
        FINAL_HEAL(TIMELINE, "final-heal-minutes", 10, 0, 180, 1, Material.GOLDEN_APPLE, "دقيقة الشفاء الأخير", "Final heal minute"),
        PVP(TIMELINE, "pvp-minutes", 20, 0, 180, 1, Material.DIAMOND_SWORD, "دقيقة تفعيل القتال", "PvP minute"),
        BORDER_AT(TIMELINE, "border-minutes", 45, 1, 240, 1, Material.CLOCK, "دقيقة بدء التقلص", "Border shrink minute"),
        SHRINK(TIMELINE, "shrink-minutes", 15, 1, 120, 1, Material.HOPPER, "مدة التقلص بالدقائق", "Shrink duration (min)"),
        GLOW(TIMELINE, "glow-minutes", 5, 0, 60, 1, Material.GLOWSTONE_DUST, "التوهج بعد التقلص (دقائق)", "Glow after shrink (min)"),
        COUNTDOWN(TIMELINE, "countdown-seconds", 15, 3, 60, 1, Material.REPEATER, "العد التنازلي (ثوان)", "Countdown (seconds)"),
        REJOIN(RULES, "rejoin-minutes", 5, 0, 30, 1, Material.ENDER_PEARL, "مهلة العودة (دقائق)", "Rejoin window (min)"),
        COMBAT_TAG(RULES, "combat-tag-seconds", 20, 0, 60, 5, Material.IRON_AXE, "مدة وسم القتال (ثوان)", "Combat tag (seconds)"),
        STARTER_FOOD(RULES, "starter-food", 8, 0, 64, 1, Material.COOKED_BEEF, "طعام البداية", "Starter food"),
        DIAMOND_LIMIT(SCENARIOS, "diamond-limit.limit", 16, 1, 128, 1, Material.DIAMOND, "حد الألماس", "Diamond limit");

        final String file;
        final String key;
        final int def;
        final int min;
        final int max;
        final int step;
        final Material icon;
        private final String ar;
        private final String en;

        Num(String file, String key, int def, int min, int max, int step, Material icon, String ar, String en) {
            this.file = file;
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
    private final Database db;
    private final Map<String, ConfigFile> files = new LinkedHashMap<>();
    final Set<Scenario> scenarios = EnumSet.noneOf(Scenario.class);

    Settings(StarkUHC plugin, Database db) {
        this.plugin = plugin;
        this.db = db;
        for (String path : List.of("config.yml", TIMELINE, BORDER, TEAMS, WORLD, RULES, SCENARIOS, TIMER, DISCORD)) {
            files.put(path, new ConfigFile(plugin, path));
        }
        apply();
    }

    private YamlConfiguration file(String path) {
        return files.get(path).get();
    }

    void load() {
        files.values().forEach(ConfigFile::load);
        apply();
    }

    private void apply() {
        Text.arabic = !"en".equalsIgnoreCase(file("config.yml").getString("language", "ar"));
        scenarios.clear();
        for (Scenario s : Scenario.values()) {
            if (file(SCENARIOS).getBoolean(s.key() + ".enabled")) {
                scenarios.add(s);
            }
        }
    }

    int get(Num n) {
        return Math.max(n.min, Math.min(n.max, file(n.file).getInt(n.key, n.def)));
    }

    void set(Num n, int value) {
        files.get(n.file).set(n.key, Math.max(n.min, Math.min(n.max, value)));
    }

    private static String fileOfFlag(String key) {
        return switch (key) {
            case "fill-teams", "friendly-fire" -> TEAMS;
            case "eternal-day" -> WORLD;
            default -> RULES;
        };
    }

    private boolean flag(String key, boolean def) {
        return file(fileOfFlag(key)).getBoolean(key, def);
    }

    boolean flag(String key) {
        return flag(key, true);
    }

    void toggleFlag(String key) {
        files.get(fileOfFlag(key)).set(key, !flag(key));
    }

    boolean friendlyFire() {
        return flag("friendly-fire", false);
    }

    /** Off unless the host turns it on. */
    boolean spawnOnServerJoin() {
        return flag("spawn-on-server-join", false);
    }

    void toggleSpawnOnServerJoin() {
        files.get(RULES).set("spawn-on-server-join", !spawnOnServerJoin());
    }

    List<String> allowedCommands() {
        return file(RULES).getStringList("allowed-commands");
    }

    int timebombSeconds() {
        return Math.max(5, Math.min(600, file(SCENARIOS).getInt("timebomb.seconds", 30)));
    }

    Difficulty difficulty() {
        try {
            return Difficulty.valueOf(file(WORLD).getString("difficulty", "HARD").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            plugin.getLogger().warning("Unknown difficulty in " + WORLD + ", using HARD");
            return Difficulty.HARD;
        }
    }

    double borderDamageBuffer() {
        return Math.max(0, file(BORDER).getDouble("damage-buffer", 2));
    }

    double borderDamagePerBlock() {
        return Math.max(0, file(BORDER).getDouble("damage-per-block", 0.5));
    }

    String timerPosition() {
        return file(TIMER).getString("position", "actionbar").toLowerCase(Locale.ROOT);
    }

    String webhookUrl() {
        return file(DISCORD).getString("webhook", "");
    }

    /** The host's own announcement text, or the built-in one when left empty. */
    String discordText(String key, String fallback) {
        String custom = file(DISCORD).getString(key, "");
        return custom.isBlank() ? fallback : custom;
    }

    /** The host's spawn, or null if unset or its world is not loaded. */
    Location spawn() {
        String saved = db.value("spawn");
        if (saved == null) {
            return null;
        }
        String[] p = saved.split(";");
        World world = Bukkit.getWorld(p[0]);
        if (world == null) {
            return null;
        }
        return new Location(world, Double.parseDouble(p[1]), Double.parseDouble(p[2]), Double.parseDouble(p[3]),
                (float) Double.parseDouble(p[4]), (float) Double.parseDouble(p[5]));
    }

    void setSpawn(Location l) {
        db.setValue("spawn", l == null ? null : l.getWorld().getName() + ";" + l.getX() + ";" + l.getY() + ";" + l.getZ()
                + ";" + l.getYaw() + ";" + l.getPitch());
    }

    boolean on(Scenario s) {
        return scenarios.contains(s);
    }

    void toggle(Scenario s) {
        if (!scenarios.remove(s)) {
            scenarios.add(s);
        }
        files.get(SCENARIOS).set(s.key() + ".enabled", scenarios.contains(s));
    }

    String serverName() {
        return Text.escape(file("config.yml").getString("server-name", "STARK"));
    }

    String footer() {
        return Text.escape(file("config.yml").getString("footer", "stark-mc.net"));
    }
}
