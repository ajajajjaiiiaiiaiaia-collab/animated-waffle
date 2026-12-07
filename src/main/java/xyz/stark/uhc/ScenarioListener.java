package xyz.stark.uhc;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.entity.ExperienceOrb;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.block.LeavesDecayEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

final class ScenarioListener implements Listener {
    private static final Map<Material, Material> SMELTED = Map.of(
            Material.RAW_IRON, Material.IRON_INGOT,
            Material.RAW_GOLD, Material.GOLD_INGOT,
            Material.RAW_COPPER, Material.COPPER_INGOT,
            Material.BEEF, Material.COOKED_BEEF,
            Material.PORKCHOP, Material.COOKED_PORKCHOP,
            Material.CHICKEN, Material.COOKED_CHICKEN,
            Material.MUTTON, Material.COOKED_MUTTON,
            Material.RABBIT, Material.COOKED_RABBIT);

    private final StarkUHC plugin;

    ScenarioListener(StarkUHC plugin) {
        this.plugin = plugin;
    }

    private boolean active(Block block, Scenario s) {
        return plugin.settings().on(s) && plugin.worlds().isEventWorld(block.getWorld());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Block block = e.getBlock();
        Player p = e.getPlayer();
        if (!plugin.worlds().isEventWorld(block.getWorld())) {
            return;
        }
        Material type = block.getType();
        boolean diamond = type == Material.DIAMOND_ORE || type == Material.DEEPSLATE_DIAMOND_ORE;
        Participant part = plugin.game().participant(p.getUniqueId());
        if (diamond && part != null) {
            if (active(block, Scenario.DIAMOND_LIMIT)) {
                int limit = plugin.settings().get(Settings.Num.DIAMOND_LIMIT);
                if (part.diamonds >= limit) {
                    e.setDropItems(false);
                    block.getWorld().dropItemNaturally(block.getLocation(), new ItemStack(Material.GOLD_INGOT));
                    p.sendActionBar(Text.mm("<red>" + Text.t("وصلت حد الألماس", "Diamond limit reached")));
                } else {
                    part.diamonds++;
                    p.sendActionBar(Text.mm("<aqua>💎 " + part.diamonds + "<gray>/" + limit));
                }
            }
            if (active(block, Scenario.BLOOD_DIAMONDS)) {
                p.damage(1.0);
            }
        }
        if (active(block, Scenario.TIMBER) && Tag.LOGS.isTagged(type)) {
            fell(block, p.getInventory().getItemInMainHand());
        }
        if (active(block, Scenario.LUCKY_LEAVES) && Tag.LEAVES.isTagged(type)) {
            luckyApple(block);
        }
    }

    private void fell(Block origin, ItemStack tool) {
        Deque<Block> queue = new ArrayDeque<>();
        Set<Block> seen = new HashSet<>();
        queue.add(origin);
        seen.add(origin);
        int broken = 0;
        while (!queue.isEmpty() && broken < 150) {
            Block current = queue.poll();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = 0; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        Block next = current.getRelative(dx, dy, dz);
                        if (seen.add(next) && Tag.LOGS.isTagged(next.getType())) {
                            queue.add(next);
                        }
                    }
                }
            }
            if (!current.equals(origin)) {
                current.breakNaturally(tool);
                broken++;
            }
        }
    }

    private void luckyApple(Block leaves) {
        if (ThreadLocalRandom.current().nextInt(100) < 4) {
            Location at = leaves.getLocation().add(0.5, 0.5, 0.5);
            leaves.getWorld().dropItemNaturally(at, new ItemStack(Material.APPLE));
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDecay(LeavesDecayEvent e) {
        if (active(e.getBlock(), Scenario.LUCKY_LEAVES)) {
            luckyApple(e.getBlock());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDrops(BlockDropItemEvent e) {
        Block block = e.getBlock();
        if (!plugin.worlds().isEventWorld(block.getWorld())) {
            return;
        }
        Material broken = e.getBlockState().getType();
        boolean ore = broken.name().endsWith("_ORE");
        boolean cut = plugin.settings().on(Scenario.CUTCLEAN);
        boolean twice = plugin.settings().on(Scenario.DOUBLE_ORES);
        if (!ore || !(cut || twice)) {
            return;
        }
        for (Item entity : List.copyOf(e.getItems())) {
            ItemStack stack = entity.getItemStack();
            if (stack.getType() == broken) {
                continue; // silk touch: never multiply the ore block itself
            }
            Material smelted = cut ? SMELTED.get(stack.getType()) : null;
            if (smelted != null) {
                stack = new ItemStack(smelted, stack.getAmount());
                block.getWorld().spawn(block.getLocation().add(0.5, 0.5, 0.5), ExperienceOrb.class,
                        orb -> orb.setExperience(1));
            }
            if (twice) {
                stack.setAmount(Math.min(stack.getMaxStackSize(), stack.getAmount() * 2));
            }
            entity.setItemStack(stack);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onMobDeath(EntityDeathEvent e) {
        if (e.getEntity() instanceof Player || !plugin.settings().on(Scenario.CUTCLEAN)
                || !plugin.worlds().isEventWorld(e.getEntity().getWorld())) {
            return;
        }
        e.getDrops().replaceAll(stack -> {
            Material cooked = SMELTED.get(stack.getType());
            return cooked == null ? stack : new ItemStack(cooked, stack.getAmount());
        });
    }
}
