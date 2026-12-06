package com.stark.combat;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.command.Command;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class CombatListener implements Listener {

    private final StarkCombat plugin;
    private final CombatManager manager;

    public CombatListener(StarkCombat plugin, CombatManager manager) {
        this.plugin = plugin;
        this.manager = manager;
    }

    private boolean exempt(Player p) {
        return p.hasPermission("starkcombat.bypass")
                || p.getGameMode() == GameMode.CREATIVE
                || p.getGameMode() == GameMode.SPECTATOR;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim)) return;
        Entity damager = e.getDamager();
        if (damager instanceof Projectile proj && proj.getShooter() instanceof Entity shooter) damager = shooter;
        if (!(damager instanceof Player attacker)) return;
        if (attacker.equals(victim)) return;
        if (exempt(attacker) || exempt(victim)) return;
        manager.tag(attacker, victim);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        Player p = e.getPlayer();
        if (!manager.isInCombat(p) || p.hasPermission("starkcombat.bypass")) return;

        String msg = e.getMessage().trim();
        if (msg.startsWith("/")) msg = msg.substring(1);
        if (msg.isEmpty()) return;
        String label = msg.split("\\s+")[0].toLowerCase(Locale.ROOT);
        int colon = label.indexOf(':');
        if (colon >= 0) label = label.substring(colon + 1);

        Set<String> blocked = new HashSet<>();
        for (String s : plugin.getConfig().getStringList("blocked-commands")) {
            blocked.add(s.toLowerCase(Locale.ROOT).replaceFirst("^/", ""));
        }

        boolean match = blocked.contains(label);
        if (!match) {
            // also match when the typed command is an alias of a blocked command (and the other way around)
            Command c = Bukkit.getCommandMap().getCommand(label);
            if (c != null) {
                if (blocked.contains(c.getName().toLowerCase(Locale.ROOT))) match = true;
                for (String a : c.getAliases()) {
                    if (blocked.contains(a.toLowerCase(Locale.ROOT))) { match = true; break; }
                }
            }
        }
        if (!match) return;

        e.setCancelled(true);
        p.sendMessage(plugin.msg("blocked-command", "%command%", label));
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        boolean wasInCombat = manager.isInCombat(p);
        manager.clear(p);
        if (!wasInCombat || !plugin.getConfig().getBoolean("kill-on-quit", true)) return;
        if (p.isDead()) return;
        p.setHealth(0.0);
        Bukkit.broadcast(plugin.msg("quit-broadcast", "%player%", p.getName()));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent e) {
        manager.clear(e.getEntity());
    }
}
