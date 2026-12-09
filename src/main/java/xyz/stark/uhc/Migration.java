package xyz.stark.uhc;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Moves the old single-file layout (config.yml, stats.yml, snapshots/) into the new files and the database.
 * Throws on any problem so the plugin stops with the originals still in place.
 */
final class Migration {
    private Migration() {
    }

    static void run(StarkUHC plugin, Database db) throws IOException, SQLException, InvalidConfigurationException {
        config(plugin, db);
        stats(plugin, db);
        snapshots(plugin, db);
    }

    private static void config(StarkUHC plugin, Database db) throws IOException, InvalidConfigurationException {
        File file = new File(plugin.getDataFolder(), "config.yml");
        if (!file.isFile()) {
            return;
        }
        YamlConfiguration old = new YamlConfiguration();
        old.load(file);
        if (!old.isConfigurationSection("settings")) {
            return;
        }
        File backup = new File(plugin.getDataFolder(), "config.old.yml");
        if (!backup.exists()) {
            Files.copy(file.toPath(), backup.toPath());
        }

        for (Settings.Num n : Settings.Num.values()) {
            String from = "settings." + switch (n) {
                case BORDER_SIZE -> "border-size";
                case BORDER_END -> "border-end-size";
                case DIAMOND_LIMIT -> "diamond-limit";
                default -> n.key;
            };
            copy(plugin, old, from, n.file, n.key);
        }
        copy(plugin, old, "settings.fill-teams", Settings.TEAMS, "fill-teams");
        copy(plugin, old, "settings.eternal-day", Settings.WORLD, "eternal-day");
        copy(plugin, old, "settings.golden-heads", Settings.RULES, "golden-heads");
        copy(plugin, old, "settings.spawn-on-server-join", Settings.RULES, "spawn-on-server-join");
        copy(plugin, old, "allowed-commands", Settings.RULES, "allowed-commands");
        copy(plugin, old, "timer-position", Settings.TIMER, "position");
        copy(plugin, old, "discord-webhook", Settings.DISCORD, "webhook");

        if (old.isList("scenarios")) {
            List<String> enabled = old.getStringList("scenarios").stream().map(s -> s.toUpperCase(Locale.ROOT)).toList();
            ConfigFile scenarios = new ConfigFile(plugin, Settings.SCENARIOS);
            for (Scenario s : Scenario.values()) {
                scenarios.set(s.key() + ".enabled", enabled.contains(s.name()));
            }
        }
        if (old.isConfigurationSection("spawn")) {
            db.setValue("spawn", String.join(";", old.getString("spawn.world"),
                    String.valueOf(old.getDouble("spawn.x")), String.valueOf(old.getDouble("spawn.y")),
                    String.valueOf(old.getDouble("spawn.z")), String.valueOf(old.getDouble("spawn.yaw")),
                    String.valueOf(old.getDouble("spawn.pitch"))));
        }
        List<String> worlds = old.getStringList("internal.worlds");
        if (!worlds.isEmpty()) {
            db.setValue("worlds", String.join("\n", worlds));
        }

        // last step: replacing config.yml is what marks the move as done
        plugin.saveResource("config.yml", true);
        ConfigFile fresh = new ConfigFile(plugin, "config.yml");
        for (String key : List.of("language", "server-name", "footer")) {
            if (old.contains(key)) {
                fresh.set(key, old.get(key));
            }
        }
        plugin.getLogger().info("Settings moved to the new files (previous file kept as config.old.yml).");
    }

    private static void copy(StarkUHC plugin, YamlConfiguration old, String from, String toFile, String toKey) {
        if (old.contains(from)) {
            new ConfigFile(plugin, toFile).set(toKey, old.get(from));
        }
    }

    private static void stats(StarkUHC plugin, Database db) throws IOException, SQLException, InvalidConfigurationException {
        File file = new File(plugin.getDataFolder(), "stats.yml");
        if (!file.isFile()) {
            return;
        }
        YamlConfiguration old = new YamlConfiguration();
        old.load(file);
        for (String id : old.getKeys(false)) {
            db.update("INSERT OR IGNORE INTO stats (uuid, name, wins, kills, deaths, games) VALUES (?, ?, ?, ?, ?, ?)",
                    id, old.getString(id + ".name", "?"), old.getInt(id + ".wins"), old.getInt(id + ".kills"),
                    old.getInt(id + ".deaths"), old.getInt(id + ".games"));
        }
        Files.move(file.toPath(), file.toPath().resolveSibling("stats.yml.migrated"), StandardCopyOption.REPLACE_EXISTING);
        plugin.getLogger().info("Moved stats for " + old.getKeys(false).size() + " players into the database.");
    }

    /** These hold players' own items, so each file is deleted only after its row is written. */
    private static void snapshots(StarkUHC plugin, Database db) throws IOException, SQLException {
        File dir = new File(plugin.getDataFolder(), "snapshots");
        File[] files = dir.listFiles((d, name) -> name.endsWith(".yml"));
        if (files == null) {
            return;
        }
        for (File file : files) {
            String id = UUID.fromString(file.getName().substring(0, file.getName().length() - 4)).toString();
            db.update("INSERT OR IGNORE INTO snapshots (uuid, data) VALUES (?, ?)", id,
                    Files.readString(file.toPath(), StandardCharsets.UTF_8));
            Files.delete(file.toPath());
        }
        String[] left = dir.list();
        if (left != null && left.length == 0) {
            Files.delete(dir.toPath());
        }
    }
}
