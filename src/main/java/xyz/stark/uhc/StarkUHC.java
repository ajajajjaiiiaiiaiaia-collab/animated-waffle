package xyz.stark.uhc;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;
import java.util.logging.Level;

public final class StarkUHC extends JavaPlugin {
    private Database database;
    private Settings settings;
    private Snapshots snapshots;
    private Stats stats;
    private Webhook webhook;
    private WorldManager worlds;
    private Game game;
    private Hud hud;
    private Menus menus;

    NamespacedKey goldenHeadKey;

    @Override
    public void onEnable() {
        goldenHeadKey = new NamespacedKey(this, "golden_head");
        try {
            database = new Database(getDataFolder());
            Migration.run(this, database);
            settings = new Settings(this, database);
            snapshots = new Snapshots(this, database);
        } catch (Exception e) {
            // without storage players' items could not be protected, so do not run at all
            getLogger().log(Level.SEVERE, "Could not open the data of StarkUHC; the plugin is disabled", e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        stats = new Stats(this, database);
        webhook = new Webhook(this);
        worlds = new WorldManager(this, database);
        worlds.cleanupLeftovers();
        game = new Game(this);
        hud = new Hud(this);
        menus = new Menus(this);

        registerGoldenHead();
        getServer().getPluginManager().registerEvents(new GameListener(this), this);
        getServer().getPluginManager().registerEvents(new ScenarioListener(this), this);
        getServer().getPluginManager().registerEvents(menus, this);

        Commands commands = new Commands(this);
        for (String name : List.of("uhc", "team", "tc", "sc", "bp")) {
            PluginCommand command = getCommand(name);
            if (command != null) {
                command.setExecutor(commands);
                command.setTabCompleter(commands);
            }
        }

        Bukkit.getScheduler().runTaskTimer(this, () -> {
            game.tick();
            hud.tick();
        }, 20L, 20L);
        Bukkit.getScheduler().runTaskTimer(this, hud::animate, 20L, 3L);
        getLogger().info("StarkUHC ready. Use /uhc");
    }

    @Override
    public void onDisable() {
        if (game != null) {
            game.shutdown();
        }
        if (goldenHeadKey != null) {
            Bukkit.removeRecipe(goldenHeadKey);
        }
        if (database != null) {
            database.close();
        }
    }

    ItemStack goldenHead() {
        ItemStack head = new ItemStack(Material.GOLDEN_APPLE);
        ItemMeta meta = head.getItemMeta();
        Text.decorate(meta, "<gradient:#ffd452:#ff7a18><bold>Golden Head",
                Text.t("تجدد أقوى وأطول من التفاحة الذهبية", "Stronger than a golden apple"));
        meta.setEnchantmentGlintOverride(true);
        meta.getPersistentDataContainer().set(goldenHeadKey, PersistentDataType.BYTE, (byte) 1);
        head.setItemMeta(meta);
        return head;
    }

    private void registerGoldenHead() {
        ShapedRecipe recipe = new ShapedRecipe(goldenHeadKey, goldenHead());
        recipe.shape("GGG", "GHG", "GGG");
        recipe.setIngredient('G', Material.GOLD_INGOT);
        recipe.setIngredient('H', Material.PLAYER_HEAD);
        Bukkit.removeRecipe(goldenHeadKey);
        Bukkit.addRecipe(recipe);
    }

    void reloadAll() {
        settings.load();
    }

    static boolean isHost(Player p) {
        return p.hasPermission("starkuhc.host");
    }

    Settings settings() {
        return settings;
    }

    Snapshots snapshots() {
        return snapshots;
    }

    Stats stats() {
        return stats;
    }

    Webhook webhook() {
        return webhook;
    }

    WorldManager worlds() {
        return worlds;
    }

    Game game() {
        return game;
    }

    Hud hud() {
        return hud;
    }

    Menus menus() {
        return menus;
    }
}
