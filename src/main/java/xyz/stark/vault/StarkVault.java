package xyz.stark.vault;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

public final class StarkVault extends JavaPlugin implements Listener {

    private static final String PERMISSION = "starkvault.use";
    private static final String ADMIN_PERMISSION = "starkvault.admin";

    /** The only copy of every loaded vault. Touched on the main thread only. */
    private final Map<UUID, VaultHolder> vaults = new HashMap<>();
    private VaultStorage storage;
    private Component title;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        title = MiniMessage.miniMessage().deserialize(getConfig().getString("title",
                "<gradient:#ff4f9a:#8a5cff><bold>✦ Personal Vault ✦</bold></gradient>"));
        try {
            storage = new VaultStorage(getDataFolder().toPath().resolve("vaults"));
        } catch (IOException e) {
            getLogger().log(Level.SEVERE, "Cannot create the vaults folder", e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        getServer().getPluginManager().registerEvents(this, this);
        // Retries any vault whose last save failed (full disk, permissions...).
        getServer().getScheduler().runTaskTimer(this, () -> vaults.values().forEach(holder -> {
            if (holder.dirty) {
                flush(holder);
            }
        }), 600L, 600L);
    }

    @Override
    public void onDisable() {
        if (storage == null) {
            return;
        }
        // Close first, so nobody keeps a live window after a reload or shutdown.
        for (Player player : getServer().getOnlinePlayers()) {
            if (isVault(player.getOpenInventory().getTopInventory().getHolder(false))) {
                player.closeInventory();
            }
        }
        vaults.values().forEach(this::flush);
        vaults.clear();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equalsIgnoreCase("pvwipe")) {
            return wipeCommand(sender, args);
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Only players can use this command.", NamedTextColor.RED));
            return true;
        }
        if (!player.hasPermission(PERMISSION)) {
            player.sendMessage(Component.text("You don't have permission to use your vault.", NamedTextColor.RED));
            return true;
        }
        open(player);
        return true;
    }

    /** /pvwipe <player>: empties the vault, also for a player who is offline. */
    private boolean wipeCommand(CommandSender sender, String[] args) {
        if (!sender.hasPermission(ADMIN_PERMISSION)) {
            sender.sendMessage(Component.text("You don't have permission.", NamedTextColor.RED));
            return true;
        }
        if (args.length < 1) {
            sender.sendMessage(Component.text("Usage: /pvwipe <player>", NamedTextColor.RED));
            return true;
        }
        Player online = getServer().getPlayerExact(args[0]);
        UUID owner;
        String name;
        if (online != null) {
            owner = online.getUniqueId();
            name = online.getName();
        } else {
            OfflinePlayer offline = getServer().getOfflinePlayer(args[0]);
            if (!offline.hasPlayedBefore()) {
                sender.sendMessage(Component.text("That player has never joined this server.", NamedTextColor.RED));
                return true;
            }
            owner = offline.getUniqueId();
            name = offline.getName() == null ? args[0] : offline.getName();
        }
        if (wipe(owner)) {
            getLogger().info(sender.getName() + " wiped the vault of " + name);
            sender.sendMessage(Component.text("Vault of " + name + " was emptied.", NamedTextColor.GREEN));
        } else {
            sender.sendMessage(Component.text("Could not delete the vault file of " + name + ". See the console.",
                    NamedTextColor.RED));
        }
        return true;
    }

    /** Empties the live vault (if loaded), closes it for everyone looking at it and deletes the file. */
    private boolean wipe(UUID owner) {
        VaultHolder holder = vaults.remove(owner);
        if (holder != null) {
            holder.getInventory().clear();
            holder.dirty = false;
            for (HumanEntity viewer : new ArrayList<>(holder.getInventory().getViewers())) {
                viewer.closeInventory();
            }
        }
        try {
            storage.delete(owner);
            return true;
        } catch (IOException e) {
            getLogger().log(Level.SEVERE, "Could not delete the vault of " + owner, e);
            return false;
        }
    }

    private void open(Player player) {
        if (player.isDead()) {
            return;
        }
        VaultHolder holder = vaults.get(player.getUniqueId());
        if (holder == null) {
            holder = load(player.getUniqueId());
            if (holder == null) {
                player.sendMessage(Component.text("Your vault could not be loaded. Please contact staff.",
                        NamedTextColor.RED));
                return;
            }
            vaults.put(player.getUniqueId(), holder);
        } else if (holder.dirty && !save(holder)) {
            player.sendMessage(Component.text("Your vault is temporarily unavailable. Please contact staff.",
                    NamedTextColor.RED));
            return;
        }
        player.openInventory(holder.getInventory());
        player.playSound(player.getLocation(), Sound.BLOCK_ENDER_CHEST_OPEN, 0.7f, 1.2f);
    }

    /** Returns null if the file is damaged. The file is then left untouched. */
    private VaultHolder load(UUID owner) {
        try {
            ItemStack[] items = storage.load(owner);
            VaultHolder holder = new VaultHolder(owner, title);
            if (items != null) {
                holder.getInventory().setContents(items);
            }
            return holder;
        } catch (IOException | RuntimeException e) {
            getLogger().log(Level.SEVERE, "Could not load the vault of " + owner, e);
            return null;
        }
    }

    private boolean save(VaultHolder holder) {
        try {
            storage.save(holder.owner, holder.getInventory().getContents());
            holder.dirty = false;
            return true;
        } catch (IOException | RuntimeException e) {
            holder.dirty = true;
            getLogger().log(Level.SEVERE, "Could not save the vault of " + holder.owner, e);
            return false;
        }
    }

    /**
     * Saves the vault and the player's inventory together. Saving only one of them
     * is what lets a crash bring an item back in both places.
     */
    private void flush(VaultHolder holder) {
        if (!save(holder)) {
            return;
        }
        Player player = getServer().getPlayer(holder.owner);
        if (player != null) {
            player.saveData();
        }
    }

    private void queueFlush(VaultHolder holder) {
        holder.dirty = true;
        if (holder.flushQueued || !isEnabled()) {
            return;
        }
        holder.flushQueued = true;
        getServer().getScheduler().runTask(this, () -> {
            holder.flushQueued = false;
            // Skip if the player already left and the vault was saved on quit.
            if (vaults.get(holder.owner) == holder) {
                flush(holder);
            }
        });
    }

    private static boolean isVault(Object holder) {
        return holder instanceof VaultHolder;
    }

    // ---- events ----

    @EventHandler(priority = EventPriority.LOWEST)
    public void blockDeadClick(InventoryClickEvent event) {
        if (isVault(event.getView().getTopInventory().getHolder(false)) && event.getWhoClicked().isDead()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void blockDeadDrag(InventoryDragEvent event) {
        if (isVault(event.getView().getTopInventory().getHolder(false)) && event.getWhoClicked().isDead()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        if (event.getView().getTopInventory().getHolder(false) instanceof VaultHolder holder) {
            queueFlush(holder);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder(false) instanceof VaultHolder holder) {
            queueFlush(holder);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onClose(InventoryCloseEvent event) {
        if (event.getInventory().getHolder(false) instanceof VaultHolder holder) {
            queueFlush(holder);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        VaultHolder holder = vaults.get(player.getUniqueId());
        if (holder == null) {
            return;
        }
        if (isVault(player.getOpenInventory().getTopInventory().getHolder(false))) {
            player.closeInventory();
        }
        // The server writes the player data itself right after this event.
        // If the save fails, the vault stays in memory and is retried.
        if (save(holder)) {
            vaults.remove(player.getUniqueId());
        }
    }
}
