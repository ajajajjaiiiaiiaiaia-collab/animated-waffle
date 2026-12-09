package xyz.stark.uhc;

import io.papermc.paper.event.player.AsyncChatEvent;
import com.destroystokyo.paper.event.player.PlayerSetSpawnEvent;
import net.kyori.adventure.audience.Audience;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.Tameable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.Locale;
import java.util.UUID;

final class GameListener implements Listener {
    private final StarkUHC plugin;

    GameListener(StarkUHC plugin) {
        this.plugin = plugin;
    }

    private Game game() {
        return plugin.game();
    }

    private boolean inEvent(Entity e) {
        return plugin.worlds().isEventWorld(e.getWorld());
    }

    private boolean frozen(Player p) {
        return game().phase() == Game.Phase.STARTING && game().isFighting(p.getUniqueId()) && inEvent(p);
    }

    // ───── connection ─────

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        Participant part = game().participant(p.getUniqueId());
        if (part != null && part.alive && game().isFighting(p.getUniqueId()) && inEvent(p)) {
            part.offlineSince = 0;
            part.logoutItems.clear();
            game().broadcast("<green>" + p.getName() + " <gray>" + Text.t("عاد إلى اللعبة", "is back"));
            return;
        }
        if (plugin.snapshots().has(p.getUniqueId())) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline()) {
                    p.setInvulnerable(false);
                    plugin.snapshots().restore(p);
                }
            }, 2L);
            return;
        }
        Location spawn = plugin.settings().spawn();
        if (spawn != null && plugin.settings().spawnOnServerJoin()) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline()) {
                    p.teleport(spawn);
                }
            }, 2L);
        }
        if (game().phase() == Game.Phase.LOBBY) {
            Text.send(p, "<click:run_command:'/uhc join'><yellow>" + Text.t("حدث UHC مفتوح! ", "A UHC event is open! ")
                    + "<green><bold>" + Text.t("[ انضم ]", "[ JOIN ]"));
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        game().handleQuit(e.getPlayer());
        plugin.hud().clear(e.getPlayer());
    }

    // ───── death ─────

    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent e) {
        Player p = e.getPlayer();
        if (!inEvent(p)) {
            return;
        }
        e.deathMessage(null);
        Participant part = game().participant(p.getUniqueId());
        if (part == null || !part.alive || !game().isFighting(p.getUniqueId()) || game().phase() == Game.Phase.ENDING) {
            return;
        }
        Participant killer = p.getKiller() == null ? null : game().participant(p.getKiller().getUniqueId());
        long window = plugin.settings().get(Settings.Num.COMBAT_TAG) * 1000L;
        if (killer == null && part.lastAttacker != null && System.currentTimeMillis() - part.lastAttackedAt < window) {
            killer = game().participant(part.lastAttacker);
        }
        Location at = p.getLocation();
        e.setKeepInventory(false);
        game().prepareLoot(part, at, e.getDrops());
        game().eliminate(part, killer, at);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        Participant part = game().participant(p.getUniqueId());
        boolean watching = part != null && !part.alive && game().phase() != Game.Phase.IDLE
                && plugin.snapshots().has(p.getUniqueId()) && plugin.worlds().world() != null;
        if (watching) {
            e.setRespawnLocation(plugin.worlds().center());
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (p.isOnline() && plugin.snapshots().has(p.getUniqueId())) {
                    p.setGameMode(GameMode.SPECTATOR);
                    Text.send(p, Text.t("أنت الآن تشاهد. <yellow>/uhc tp</yellow> للتنقل، <yellow>/uhc leave</yellow> للخروج",
                            "You are now spectating. <yellow>/uhc tp</yellow> to travel, <yellow>/uhc leave</yellow> to exit"));
                }
            });
        } else if (plugin.snapshots().has(p.getUniqueId())) {
            Bukkit.getScheduler().runTask(plugin, () -> plugin.snapshots().restore(p));
        }
    }

    @EventHandler
    public void onSetSpawn(PlayerSetSpawnEvent e) {
        if (e.getLocation() != null && plugin.worlds().isEventWorld(e.getLocation().getWorld())) {
            e.setCancelled(true);
        }
    }

    // ───── damage ─────

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p) || !inEvent(p)) {
            return;
        }
        Game.Phase phase = game().phase();
        if (!phase.running()) {
            e.setCancelled(true);
            return;
        }
        Participant part = game().participant(p.getUniqueId());
        if (part == null) {
            return;
        }
        EntityDamageEvent.DamageCause cause = e.getCause();
        if (plugin.settings().on(Scenario.NO_FALL) && cause == EntityDamageEvent.DamageCause.FALL) {
            e.setCancelled(true);
        } else if (plugin.settings().on(Scenario.FIRELESS) && switch (cause) {
            case FIRE, FIRE_TICK, LAVA, HOT_FLOOR, CAMPFIRE -> true;
            default -> false;
        }) {
            e.setCancelled(true);
            p.setFireTicks(0);
        } else if (part.protectedUntil > System.currentTimeMillis()) {
            e.setCancelled(true);
        }
    }

    private static Player attacker(Entity damager) {
        if (damager instanceof Player p) {
            return p;
        }
        if (damager instanceof Projectile pr && pr.getShooter() instanceof Player p) {
            return p;
        }
        if (damager instanceof TNTPrimed tnt && tnt.getSource() instanceof Player p) {
            return p;
        }
        if (damager instanceof Tameable pet && pet.getOwner() instanceof Player p) {
            return p;
        }
        return null;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim) || !inEvent(victim)) {
            return;
        }
        Player source = attacker(e.getDamager());
        if (source == null || source == victim) {
            return;
        }
        Participant v = game().participant(victim.getUniqueId());
        Participant a = game().participant(source.getUniqueId());
        if (v == null || a == null) {
            return;
        }
        if (!game().pvpAllowed() || (a.team != null && a.team == v.team && !plugin.settings().friendlyFire())) {
            e.setCancelled(true);
            return;
        }
        a.protectedUntil = 0; // attacking ends No Clean protection
        v.lastAttacker = a.id;
        v.lastAttackedAt = System.currentTimeMillis();
        a.lastTarget = v.id;
        a.lastHitAt = System.currentTimeMillis();

        if (plugin.settings().on(Scenario.SWITCHEROO) && e.getDamager() instanceof AbstractArrow) {
            Location one = victim.getLocation();
            Location two = source.getLocation();
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!victim.isDead() && !source.isDead() && victim.isOnline() && source.isOnline()
                        && game().isFighting(victim.getUniqueId())) {
                    victim.teleport(two);
                    source.teleport(one);
                }
            });
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onSplash(PotionSplashEvent e) {
        if (!(e.getPotion().getShooter() instanceof Player source) || !inEvent(source) || game().pvpAllowed()) {
            return;
        }
        for (var target : e.getAffectedEntities()) {
            if (target instanceof Player other && other != source) {
                e.setIntensity(target, 0);
            }
        }
    }

    // ───── grace period: no indirect PvP ─────

    private boolean nearEnemy(Player source, Location at) {
        if (game().phase() != Game.Phase.GRACE || !inEvent(source)) {
            return false;
        }
        Participant a = game().participant(source.getUniqueId());
        if (a == null) {
            return false;
        }
        for (Player other : at.getWorld().getPlayers()) {
            Participant b = game().participant(other.getUniqueId());
            if (other != source && b != null && b.alive && b.team != a.team && other.getLocation().distanceSquared(at) < 36) {
                return true;
            }
        }
        return false;
    }

    @EventHandler(ignoreCancelled = true)
    public void onBucket(PlayerBucketEmptyEvent e) {
        if (frozen(e.getPlayer()) || e.getBucket() == Material.LAVA_BUCKET && nearEnemy(e.getPlayer(), e.getBlock().getLocation())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent e) {
        if (e.getPlayer() != null && nearEnemy(e.getPlayer(), e.getBlock().getLocation())) {
            e.setCancelled(true);
        }
    }

    // ───── freeze during countdown ─────

    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        if (!e.hasChangedPosition() || !frozen(e.getPlayer())) {
            return;
        }
        Location back = e.getFrom().clone();
        back.setYaw(e.getTo().getYaw());
        back.setPitch(e.getTo().getPitch());
        e.setTo(back);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (frozen(e.getPlayer())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (frozen(e.getPlayer())) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        if (frozen(e.getPlayer())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        if (frozen(e.getPlayer())) {
            e.setCancelled(true);
        }
    }

    // ───── containment ─────

    @EventHandler(ignoreCancelled = true)
    public void onPortal(PlayerPortalEvent e) {
        if (plugin.worlds().isEventWorld(e.getFrom().getWorld())) {
            e.setCancelled(true);
        }
    }

    /** Nobody carries event items or spectator mode out of the event world. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        if (plugin.worlds().isEventWorld(e.getFrom().getWorld()) && !plugin.worlds().isEventWorld(e.getTo().getWorld())
                && game().phase() != Game.Phase.IDLE && plugin.snapshots().has(id) && !plugin.snapshots().restoring.contains(id)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        Player p = e.getPlayer();
        // spectators are held to the same list, or /home would let them fly around survival
        boolean visiting = plugin.snapshots().has(p.getUniqueId()) && !StarkUHC.isHost(p);
        if (!inEvent(p) || !(game().isFighting(p.getUniqueId()) || visiting)) {
            return;
        }
        String label = e.getMessage().substring(1).split(" ", 2)[0].toLowerCase(Locale.ROOT);
        if (label.startsWith("starkuhc:")) {
            label = label.substring("starkuhc:".length());
        }
        if (!plugin.settings().allowedCommands().contains(label)) {
            e.setCancelled(true);
            Text.send(p, Text.t("<red>هذا الأمر ممنوع أثناء اللعبة", "<red>That command is disabled during the game"));
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onChat(AsyncChatEvent e) {
        var dead = plugin.hud().deadChat;
        if (!dead.contains(e.getPlayer().getUniqueId())) {
            return;
        }
        // the dead may only talk to the dead, so they cannot leak positions
        e.viewers().removeIf((Audience viewer) -> viewer instanceof Player p && !dead.contains(p.getUniqueId()));
        e.message(Text.mm("<gray>[☠] ").append(e.message()));
    }

    // ───── golden heads and tools ─────

    @EventHandler
    public void onPrepareCraft(PrepareItemCraftEvent e) {
        Recipe recipe = e.getRecipe();
        if (recipe == null || !(e.getView().getPlayer() instanceof Player p)) {
            return;
        }
        if (recipe instanceof ShapedRecipe shaped && shaped.getKey().equals(plugin.goldenHeadKey)) {
            if (!inEvent(p) || !plugin.settings().flag("golden-heads")) {
                e.getInventory().setResult(null);
            }
            return;
        }
        ItemStack result = e.getInventory().getResult();
        if (result == null || !inEvent(p) || !plugin.settings().on(Scenario.HASTEY_BOYS)) {
            return;
        }
        String type = result.getType().name();
        if (type.endsWith("_PICKAXE") || type.endsWith("_AXE") || type.endsWith("_SHOVEL") || type.endsWith("_HOE")) {
            ItemStack boosted = result.clone();
            ItemMeta meta = boosted.getItemMeta();
            meta.addEnchant(Enchantment.EFFICIENCY, 3, true);
            meta.addEnchant(Enchantment.UNBREAKING, 3, true);
            boosted.setItemMeta(meta);
            e.getInventory().setResult(boosted);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onConsume(PlayerItemConsumeEvent e) {
        ItemMeta meta = e.getItem().getItemMeta();
        NamespacedKey key = plugin.goldenHeadKey;
        if (meta == null || !meta.getPersistentDataContainer().has(key)) {
            return;
        }
        Player p = e.getPlayer();
        World world = p.getWorld();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (p.getWorld() == world && !p.isDead()) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 200, 1));
                p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 200, 0));
            }
        });
    }
}
