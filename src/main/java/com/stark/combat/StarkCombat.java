package com.stark.combat;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

public final class StarkCombat extends JavaPlugin {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();

    private CombatManager manager;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        manager = new CombatManager(this);
        getServer().getPluginManager().registerEvents(new CombatListener(this, manager), this);

        PluginCommand cmd = getCommand("combat");
        if (cmd != null) {
            CombatCommand handler = new CombatCommand(this);
            cmd.setExecutor(handler);
            cmd.setTabCompleter(handler);
        }
        manager.start();
        getLogger().info("StarkCombat enabled.");
    }

    @Override
    public void onDisable() {
        if (manager != null) manager.stop();
    }

    public CombatManager manager() {
        return manager;
    }

    /** Translates &-colored text from a config message key, replacing the given placeholder pairs. */
    public Component msg(String key, String... replacements) {
        return color(raw(key, replacements));
    }

    public String raw(String key, String... replacements) {
        String s = getConfig().getString("messages." + key, "");
        for (int i = 0; i + 1 < replacements.length; i += 2) {
            s = s.replace(replacements[i], replacements[i + 1]);
        }
        return s;
    }

    public static Component color(String s) {
        return LEGACY.deserialize(s);
    }
}
