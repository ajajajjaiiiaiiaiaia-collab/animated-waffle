package xyz.stark.uhc;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;

final class Stats {
    record Row(UUID id, String name, int wins, int kills, int deaths, int games) {
    }

    private final StarkUHC plugin;
    private final File file;
    private final YamlConfiguration yaml;

    Stats(StarkUHC plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "stats.yml");
        this.yaml = YamlConfiguration.loadConfiguration(file);
    }

    void add(Participant p, String key, int amount) {
        yaml.set(p.id + ".name", p.name);
        yaml.set(p.id + "." + key, yaml.getInt(p.id + "." + key) + amount);
    }

    Row row(UUID id, String fallbackName) {
        ConfigurationSection s = yaml.getConfigurationSection(id.toString());
        if (s == null) {
            return new Row(id, fallbackName, 0, 0, 0, 0);
        }
        return new Row(id, s.getString("name", fallbackName), s.getInt("wins"), s.getInt("kills"),
                s.getInt("deaths"), s.getInt("games"));
    }

    List<Row> top(int limit) {
        List<Row> rows = new ArrayList<>();
        for (String key : yaml.getKeys(false)) {
            rows.add(row(UUID.fromString(key), "?"));
        }
        rows.sort(Comparator.comparingInt(Row::wins).thenComparingInt(Row::kills).reversed());
        return rows.subList(0, Math.min(limit, rows.size()));
    }

    void save() {
        try {
            yaml.save(file);
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not save stats", e);
        }
    }
}
