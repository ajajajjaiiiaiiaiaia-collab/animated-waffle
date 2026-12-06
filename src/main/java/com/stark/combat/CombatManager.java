package com.stark.combat;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Holds who is in combat and drives the action bar timer. */
public final class CombatManager {

    private static final class Tag {
        long expiresAt;
        UUID opponent;
        String opponentName;
    }

    private final StarkCombat plugin;
    private final Map<UUID, Tag> tags = new ConcurrentHashMap<>();
    private BukkitTask task;

    public CombatManager(StarkCombat plugin) {
        this.plugin = plugin;
    }

    public void start() {
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 5L, 5L);
    }

    public void stop() {
        if (task != null) task.cancel();
        tags.clear();
    }

    public boolean isInCombat(Player p) {
        Tag t = tags.get(p.getUniqueId());
        return t != null && t.expiresAt > System.currentTimeMillis();
    }

    /** Tags both players (or refreshes the timers). */
    public void tag(Player a, Player b) {
        long until = System.currentTimeMillis() + plugin.getConfig().getInt("combat-time", 15) * 1000L;
        boolean aNew = !isInCombat(a);
        boolean bNew = !isInCombat(b);
        put(a, b, until);
        put(b, a, until);
        if (aNew) a.sendMessage(plugin.msg("combat-start", "%player%", b.getName()));
        if (bNew) b.sendMessage(plugin.msg("combat-start", "%player%", a.getName()));
        showBar(a);
        showBar(b);
    }

    private void put(Player p, Player opponent, long until) {
        Tag t = tags.computeIfAbsent(p.getUniqueId(), k -> new Tag());
        t.expiresAt = until;
        t.opponent = opponent.getUniqueId();
        t.opponentName = opponent.getName();
    }

    /** Ends combat for a player and for anyone whose current opponent is that player. */
    public void clear(Player p) {
        UUID id = p.getUniqueId();
        tags.remove(id);
        for (Map.Entry<UUID, Tag> e : new ArrayList<>(tags.entrySet())) {
            if (id.equals(e.getValue().opponent)) {
                tags.remove(e.getKey());
                Player other = Bukkit.getPlayer(e.getKey());
                if (other != null) endMessage(other);
            }
        }
    }

    private void endMessage(Player p) {
        p.sendActionBar(plugin.msg("combat-end"));
        p.sendMessage(plugin.msg("combat-end"));
    }

    private void showBar(Player p) {
        Tag t = tags.get(p.getUniqueId());
        if (t == null) return;
        long left = Math.max(0, t.expiresAt - System.currentTimeMillis());
        int seconds = (int) Math.ceil(left / 1000.0);
        p.sendActionBar(StarkCombat.color(plugin.getConfig().getString("actionbar",
                        "&c&lCombat: &f%time% &7( vs %player% )")
                .replace("%time%", String.valueOf(seconds))
                .replace("%player%", t.opponentName == null ? "?" : t.opponentName)));
    }

    private void tick() {
        long now = System.currentTimeMillis();
        for (Map.Entry<UUID, Tag> e : new ArrayList<>(tags.entrySet())) {
            Player p = Bukkit.getPlayer(e.getKey());
            if (p == null || !p.isOnline()) {
                tags.remove(e.getKey());
                continue;
            }
            if (e.getValue().expiresAt <= now) {
                tags.remove(e.getKey());
                endMessage(p);
                continue;
            }
            showBar(p);
        }
    }
}
