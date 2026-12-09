package xyz.stark.uhc;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.logging.Level;

/** One YAML file of the plugin folder, created from the jar when missing. */
final class ConfigFile {
    private final StarkUHC plugin;
    private final String path;
    private final File file;
    private YamlConfiguration yaml = new YamlConfiguration();
    private boolean broken;

    ConfigFile(StarkUHC plugin, String path) {
        this.plugin = plugin;
        this.path = path;
        this.file = new File(plugin.getDataFolder(), path);
        load();
    }

    void load() {
        if (!file.isFile()) {
            plugin.saveResource(path, false);
        }
        YamlConfiguration fresh = new YamlConfiguration();
        try {
            fresh.load(file);
            yaml = fresh;
            broken = false;
        } catch (IOException | InvalidConfigurationException e) {
            broken = true; // keep the last good values and never overwrite the host's file
            plugin.getLogger().log(Level.SEVERE, "Cannot read " + path + ", fix it then /uhc reload", e);
        }
    }

    YamlConfiguration get() {
        return yaml;
    }

    void set(String key, Object value) {
        yaml.set(key, value);
        if (broken) {
            return;
        }
        try {
            yaml.save(file);
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Cannot save " + path, e);
        }
    }
}
