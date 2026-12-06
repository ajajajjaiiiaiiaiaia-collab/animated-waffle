package com.duel.listeners;

import com.duel.DuelPlugin;
import org.bukkit.GameMode;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

public class PlayerJoinListener implements Listener {

    private final DuelPlugin plugin;

    public PlayerJoinListener(DuelPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        // إخفاء رسالة الدخول من الشات
        if (plugin.getConfig().getBoolean("settings.hide-join-quit-messages", true)) {
            event.joinMessage(null);
        }
        plugin.getSettingsManager().preloadAsync(player.getUniqueId());
        // لو بقي له أثر جلسة بارتي قديمة (خرج وسط ماتش) → ننظّفه ونرجّعه للسبون
        if (plugin.getPartyDuelManager().isInPartyDuel(player)) {
            plugin.getPartyDuelManager().forceRelease(player);
        }
        // لاعب خرج وهو متفرج (أو أي وضع) وسط ماتش ورجع والعالم لسا موجود → ينزل عند الفايت. نرجّعه للسبون.
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> sendStrayToSpawn(player), 1L);
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            giveDuelSword(player);
            // Apply saved settings (hide players, scoreboard, etc.)
            plugin.getSettingsManager().applyAll(player);
            // Refresh party hotbar (in case they rejoined mid-party, unlikely but safe)
            plugin.getPartyManager().refreshHotbar(player);
            // أبلغ TAB isolation manager بالجوين الجديد
            // حتى يُخفى من TAB اللاعبين المعزولين
            plugin.getTabIsolationManager().onPlayerJoin(player);
        }, 5L);
    }

    /** رجوع للسبون (أو أي تغيير عالم) → مزامنة الـ TAB بعد التيليبورت. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChange(org.bukkit.event.player.PlayerChangedWorldEvent event) {
        plugin.getTabIsolationManager().scheduleResync(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        plugin.getTabIsolationManager().onPlayerQuit(player);
        // إخفاء رسالة المغادرة من الشات
        if (plugin.getConfig().getBoolean("settings.hide-join-quit-messages", true)) {
            event.quitMessage(null);
        }

        plugin.getDuelRequestManager().cancelAllFor(player);

        // Remove from queue if queued
        if (plugin.getQueueManager().isQueued(player)) {
            plugin.getQueueManager().removeFromQueue(player);
        }

        // 1v1 — الخصم يفوز تلقائياً
        if (plugin.getDuelManager().isInDuel(player)) {
            var session = plugin.getDuelManager().getSession(player);
            if (session != null) {
                Player opponent = session.getOpponent(player);
                if (opponent != null && opponent.isOnline()) {
                    plugin.getDuelManager().forfeitMatch(session, opponent);
                } else {
                    // كلاهما offline — نظف الجلسة بدون endDuel
                    plugin.getDuelManager().forceCleanup(session);
                }
            }
        }

        // Party Duel (Party vs Party أو Party FFA)
        if (plugin.getPartyDuelManager().isInPartyDuel(player)) {
            plugin.getPartyDuelManager().onPlayerDisconnect(player);
        }

        // Party cleanup is handled by PartyListener

        // Free caches
        plugin.getPlayerKitManager().unloadPlayer(player.getUniqueId());
        plugin.getSettingsManager().unload(player.getUniqueId());
    }

    /** هل هذا عالم نسخة ماتش مؤقتة (duel_arena_...)؟ */
    private boolean isMatchWorld(World w) {
        if (w == null) return false;
        String prefix = plugin.getConfig().getString("settings.arena-copy-prefix", "duel_arena_");
        return !prefix.isEmpty() && w.getName().startsWith(prefix);
    }

    /**
     * لو اللاعب دخل السيرفر وهو داخل عالم ماتش وما هو داخل أي جلسة (متفرج/ميت خرج وسط المباراة):
     * نطلّعه من وضع المشاهدة وننظّف أغراضه وننقله للسبون.
     */
    private void sendStrayToSpawn(Player p) {
        if (!p.isOnline() || !isMatchWorld(p.getWorld())) return;
        if (plugin.getDuelManager().isInDuel(p) || plugin.getPartyDuelManager().isInPartyDuel(p)) return;
        try {
            // لو بقيت حالة متفرج بالذاكرة (نادر) نطلّعه منها أول
            if (plugin.getSpectateCommand().isSpectating(p)) plugin.getSpectateCommand().stopSpectating(p);
            plugin.getFlySpectatorManager().exit(p);

            // شيل أغراض المتفرج المحفوظة في ملف اللاعب (بوصلة + ريشة السرعة)
            for (int i = 0; i < p.getInventory().getSize(); i++) {
                ItemStack it = p.getInventory().getItem(i);
                if (plugin.getFlySpectatorManager().isCompass(it) || plugin.getFlySpectatorManager().isSpeedItem(it)) {
                    p.getInventory().setItem(i, null);
                }
            }
            p.setWalkSpeed(0.2f);
            p.setFlySpeed(0.1f);
            p.setInvulnerable(false);
            p.setCollidable(true);
            p.setFlying(false);
            p.setAllowFlight(false);
            p.setFallDistance(0f);
            p.setFireTicks(0);
            plugin.getArenaManager().clearArenaPotions(p);
            p.setGameMode(GameMode.SURVIVAL);
            p.teleport(plugin.getSpawnManager().getSpawn());
            p.setScoreboard(org.bukkit.Bukkit.getScoreboardManager().getMainScoreboard());
        } catch (Throwable t) {
            plugin.getLogger().log(java.util.logging.Level.WARNING,
                    "[Join] failed to send stray player to spawn: " + p.getName(), t);
        }
    }

    public void giveDuelSword(Player player) {
        // لو في انتظار rematch ورجع للسبون = رفض
        if (plugin.getRematchManager().isOffering(player)) {
            plugin.getRematchManager().decline(player);
        }
        plugin.getHotbarManager().applyHotbar(player);
    }
}
