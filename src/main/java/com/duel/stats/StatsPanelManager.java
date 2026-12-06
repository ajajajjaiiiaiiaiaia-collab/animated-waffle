package com.duel.stats;

import com.duel.DuelPlugin;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerAnimationType;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** يدير لوحات /stats المفتوحة (لوحة لكل لاعب). */
public final class StatsPanelManager implements Listener {

    private final DuelPlugin plugin;
    private final Map<UUID, StatsPanel> panels = new HashMap<>();
    private final BukkitTask task;

    public StatsPanelManager(DuelPlugin plugin) {
        this.plugin = plugin;
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        this.task = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    public boolean isOpen(Player p) { return panels.containsKey(p.getUniqueId()); }

    /** يفتح اللوحة، أو يقفلها لو مفتوحة. targetName == null → إحصائياتك. */
    public void toggle(Player p, String targetName) {
        if (isOpen(p)) { close(p); return; }
        if (targetName == null || targetName.equalsIgnoreCase(p.getName())) { open(p, p); return; }

        OfflinePlayer target = Bukkit.getPlayerExact(targetName);
        if (target == null) {
            OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(targetName);
            if (cached != null && (cached.hasPlayedBefore() || cached.isOnline())) target = cached;
        }
        if (target == null) {
            p.sendMessage("§cPlayer §f" + targetName + " §cnot found.");
            return;
        }
        final OfflinePlayer t = target;
        var tm = plugin.getTierManager();
        if (!tm.isLoaded(t.getUniqueId())) {
            tm.preloadAsync(t.getUniqueId());
            waitForLoad(p, t, 0);
        } else {
            open(p, t);
        }
    }

    /** ينتظر تحميل بيانات لاعب أوفلاين (أقصى ثانيتين) ثم يفتح اللوحة. */
    private void waitForLoad(Player viewer, OfflinePlayer t, int waited) {
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (!viewer.isOnline() || isOpen(viewer)) return;
            if (plugin.getTierManager().isLoaded(t.getUniqueId()) || waited >= 40) open(viewer, t);
            else waitForLoad(viewer, t, waited + 4);
        }, 4L);
    }

    public void open(Player p, OfflinePlayer target) {
        if (!plugin.getConfig().getBoolean("stats-panel.enabled", true)) {
            p.sendMessage("§cThe menu is disabled.");
            return;
        }
        if (isOpen(p)) return;
        if (p.getGameMode() == GameMode.SPECTATOR || p.isInsideVehicle() || p.isDead()) {
            p.sendMessage("§cYou can't open the menu right now.");
            return;
        }
        if (plugin.getDuelManager().isInDuel(p) || plugin.getPartyDuelManager().isInPartyDuel(p)) {
            p.sendMessage("§cYou can't open the menu during a match.");
            return;
        }
        StatsPanel panel = new StatsPanel(plugin, p, target);
        panels.put(p.getUniqueId(), panel);
        if (!panel.start()) {
            panels.remove(p.getUniqueId());
            p.sendMessage("§cCouldn't open the menu.");
        }
    }

    public void close(Player p) {
        StatsPanel panel = panels.remove(p.getUniqueId());
        if (panel != null) panel.close(true);
    }

    private void closeQuiet(UUID id) {
        StatsPanel panel = panels.remove(id);
        if (panel != null) panel.close(false);
    }

    public void shutdown() {
        task.cancel();
        for (StatsPanel p : new ArrayList<>(panels.values())) p.close(true);
        panels.clear();
    }

    private void tick() {
        if (panels.isEmpty()) return;
        for (StatsPanel p : new ArrayList<>(panels.values())) {
            boolean ok;
            try { ok = p.tick(); }
            catch (Throwable t) {
                plugin.getLogger().warning("[StatsPanel] tick error: " + t);
                ok = false;
            }
            if (!ok) {
                panels.remove(p.getPlayer().getUniqueId());
                p.close(p.getPlayer().isOnline());
            }
        }
    }

    // ───────── Events ─────────

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent e) {
        StatsPanel panel = panels.get(e.getPlayer().getUniqueId());
        if (panel == null) return;
        e.setCancelled(true);
        Action a = e.getAction();
        if (a == Action.RIGHT_CLICK_AIR || a == Action.RIGHT_CLICK_BLOCK) panel.click();
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onSwing(PlayerAnimationEvent e) {
        if (e.getAnimationType() != PlayerAnimationType.ARM_SWING) return;
        StatsPanel panel = panels.get(e.getPlayer().getUniqueId());
        if (panel != null) panel.click();
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onScroll(PlayerItemHeldEvent e) {
        StatsPanel panel = panels.get(e.getPlayer().getUniqueId());
        if (panel == null) return;
        e.setCancelled(true);
        int diff = ((e.getNewSlot() - e.getPreviousSlot()) % 9 + 9) % 9;
        if (diff == 0) return;
        panel.scroll(diff <= 4 ? 1 : -1);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onSwap(PlayerSwapHandItemsEvent e) {
        if (isOpen(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrop(PlayerDropItemEvent e) {
        if (isOpen(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBreak(BlockBreakEvent e) {
        if (isOpen(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlace(BlockPlaceEvent e) {
        if (isOpen(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInvOpen(InventoryOpenEvent e) {
        if (e.getPlayer() instanceof Player p && isOpen(p)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDamage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p && isOpen(p)) e.setCancelled(true);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) { closeQuiet(e.getEntity().getUniqueId()); }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) { closeQuiet(e.getPlayer().getUniqueId()); }

    @EventHandler
    public void onWorld(PlayerChangedWorldEvent e) { closeQuiet(e.getPlayer().getUniqueId()); }
}
