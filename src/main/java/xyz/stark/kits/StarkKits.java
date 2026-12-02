package xyz.stark.kits;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ArmorMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.trim.ArmorTrim;
import org.bukkit.inventory.meta.trim.TrimMaterial;
import org.bukkit.inventory.meta.trim.TrimPattern;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.*;

public final class StarkKits extends JavaPlugin implements Listener {

    private static final Component PREFIX = Component.text("KITS ", NamedTextColor.BLUE, TextDecoration.BOLD)
            .append(Component.text("» ", NamedTextColor.DARK_GRAY).decoration(TextDecoration.BOLD, false));

    private final Map<String, Kit> kits = new LinkedHashMap<>();
    private final Map<UUID, Map<String, Long>> cooldowns = new HashMap<>();
    private File dataFile;

    /** Marker holder so we can recognise our GUI safely. */
    private static final class KitsHolder implements InventoryHolder {
        private Inventory inv;
        @Override public Inventory getInventory() { return inv; }
    }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        dataFile = new File(getDataFolder(), "data.yml");
        loadData();
        registerKits();
        Bukkit.getPluginManager().registerEvents(this, this);
        getLogger().info("StarkKits enabled with " + kits.size() + " kit(s).");
    }

    @Override
    public void onDisable() {
        saveData();
    }

    // ------------------------------------------------------------------ kits

    private void registerKits() {
        kits.clear();
        long hours = Math.max(1, getConfig().getLong("voter-cooldown-hours", 3));

        kits.put("voter", new Kit(
                "voter",
                "VOTER",
                NamedTextColor.GREEN,
                Material.LANTERN,
                11,                       // row 2, 3rd slot (like the screenshot)
                hours * 3600,
                "starkkits.kit.voter",
                List.of("Thanks for supporting", "STARK NETWORK by voting!"),
                this::voterItems));

        long mediaHours = Math.max(1, getConfig().getLong("media-cooldown-hours", 3));
        // Reddish lantern in the middle slot: copper lantern on 1.21.9+, normal lantern otherwise
        Material mediaIcon = Optional.ofNullable(Material.matchMaterial("COPPER_LANTERN")).orElse(Material.LANTERN);
        kits.put("media", new Kit(
                "media",
                "MEDIA",
                NamedTextColor.RED,
                mediaIcon,
                13,                       // row 2, middle slot
                mediaHours * 3600,
                "starkkits.kit.media",
                List.of("Made for our content creators.", "Show STARK NETWORK to the world!"),
                this::mediaItems));

        long starkHours = Math.max(1, getConfig().getLong("stark-cooldown-hours", 3));
        kits.put("stark", new Kit(
                "stark",
                "STARK",
                NamedTextColor.BLUE,
                Material.SOUL_LANTERN,
                15,                       // row 2, 7th slot
                starkHours * 3600,
                "starkkits.kit.stark",
                List.of("The signature kit of", "STARK NETWORK. Full netherite!"),
                this::starkItems));
    }

    private List<ItemStack> voterItems() {
        String tier = getConfig().getString("voter-tier", "DIAMOND").toUpperCase(Locale.ROOT);
        if (!tier.equals("NETHERITE")) tier = "DIAMOND";

        ItemStack helmet = item(Material.valueOf(tier + "_HELMET"),
                e(Enchantment.PROTECTION, 4), e(Enchantment.UNBREAKING, 3), e(Enchantment.MENDING, 1));
        ItemStack chest = item(Material.valueOf(tier + "_CHESTPLATE"),
                e(Enchantment.PROTECTION, 4), e(Enchantment.UNBREAKING, 3), e(Enchantment.MENDING, 1));
        ItemStack legs = item(Material.valueOf(tier + "_LEGGINGS"),
                e(Enchantment.BLAST_PROTECTION, 4), e(Enchantment.UNBREAKING, 3), e(Enchantment.MENDING, 1));
        ItemStack boots = item(Material.valueOf(tier + "_BOOTS"),
                e(Enchantment.PROTECTION, 4), e(Enchantment.UNBREAKING, 3), e(Enchantment.MENDING, 1));
        ItemStack sword = item(Material.valueOf(tier + "_SWORD"),
                e(Enchantment.KNOCKBACK, 1), e(Enchantment.UNBREAKING, 3), e(Enchantment.SHARPNESS, 4));
        ItemStack pick = item(Material.valueOf(tier + "_PICKAXE"),
                e(Enchantment.EFFICIENCY, 4), e(Enchantment.MENDING, 1), e(Enchantment.UNBREAKING, 3));
        return List.of(helmet, chest, legs, boots, sword, pick);
    }

    /** MEDIA kit: full diamond set, Silence trim with Copper material. */
    private List<ItemStack> mediaItems() { return fullSet("DIAMOND", "DIAMOND", TrimMaterial.COPPER, 1); }

    /** STARK kit: diamond armor (Silence trim, Gold) with netherite sword and pickaxe. */
    private List<ItemStack> starkItems() { return fullSet("DIAMOND", "NETHERITE", TrimMaterial.GOLD, 0); }

    /** Shared MEDIA/STARK loadout (same enchantments), only tier and trim material differ. */
    private List<ItemStack> fullSet(String armorTier, String toolTier, TrimMaterial trimMat, int down) {
        ItemStack helmet = trim(item(Material.valueOf(armorTier + "_HELMET"),
                e(Enchantment.PROTECTION, lv(4, down)), e(Enchantment.RESPIRATION, lv(3, down)), e(Enchantment.AQUA_AFFINITY, lv(1, down)),
                e(Enchantment.UNBREAKING, lv(3, down)), e(Enchantment.MENDING, lv(1, down))), trimMat);
        ItemStack chest = trim(item(Material.valueOf(armorTier + "_CHESTPLATE"),
                e(Enchantment.PROTECTION, lv(4, down)), e(Enchantment.UNBREAKING, lv(3, down)), e(Enchantment.MENDING, lv(1, down))), trimMat);
        ItemStack legs = trim(item(Material.valueOf(armorTier + "_LEGGINGS"),
                e(Enchantment.BLAST_PROTECTION, lv(4, down)), e(Enchantment.SWIFT_SNEAK, lv(3, down)),
                e(Enchantment.UNBREAKING, lv(3, down)), e(Enchantment.MENDING, lv(1, down))), trimMat);
        ItemStack boots = trim(item(Material.valueOf(armorTier + "_BOOTS"),
                e(Enchantment.BLAST_PROTECTION, lv(4, down)), e(Enchantment.FEATHER_FALLING, lv(4, down)),
                e(Enchantment.DEPTH_STRIDER, lv(3, down)), e(Enchantment.UNBREAKING, lv(3, down)), e(Enchantment.MENDING, lv(1, down))), trimMat);
        ItemStack sword = item(Material.valueOf(toolTier + "_SWORD"),
                e(Enchantment.SHARPNESS, lv(5, down)), e(Enchantment.SWEEPING_EDGE, lv(3, down)), e(Enchantment.KNOCKBACK, lv(1, down)),
                e(Enchantment.LOOTING, lv(3, down)), e(Enchantment.UNBREAKING, lv(3, down)), e(Enchantment.MENDING, lv(1, down)));
        ItemStack pick = item(Material.valueOf(toolTier + "_PICKAXE"),
                e(Enchantment.SILK_TOUCH, lv(1, down)), e(Enchantment.EFFICIENCY, lv(5, down)),
                e(Enchantment.UNBREAKING, lv(3, down)), e(Enchantment.MENDING, lv(1, down)));
        return List.of(helmet, chest, legs, boots, sword, pick);
    }

    private static ItemStack trim(ItemStack it, TrimMaterial mat) {
        if (it.getItemMeta() instanceof ArmorMeta am) {
            am.setTrim(new ArmorTrim(mat, TrimPattern.SILENCE));
            it.setItemMeta(am);
        }
        return it;
    }

    /** Level lowered by {@code down}, never below I. */
    private static int lv(int level, int down) { return Math.max(1, level - down); }

    private record Ench(Enchantment enchantment, int level) { }
    private static Ench e(Enchantment en, int lvl) { return new Ench(en, lvl); }

    private static ItemStack item(Material m, Ench... enchants) {
        ItemStack it = new ItemStack(m);
        for (Ench en : enchants) it.addUnsafeEnchantment(en.enchantment(), en.level());
        return it;
    }

    // ------------------------------------------------------------------- GUI

    private void openGui(Player p) {
        KitsHolder holder = new KitsHolder();
        Inventory inv = Bukkit.createInventory(holder, 27,
                Component.text("KITS", NamedTextColor.BLUE, TextDecoration.BOLD));
        holder.inv = inv;

        ItemStack glass = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
        ItemMeta gm = glass.getItemMeta();
        gm.displayName(Component.text(" "));
        glass.setItemMeta(gm);
        for (int i = 0; i < 27; i++) inv.setItem(i, glass);

        for (Kit kit : kits.values()) inv.setItem(kit.slot(), icon(p, kit));

        p.openInventory(inv);
        p.playSound(p.getLocation(), Sound.BLOCK_CHEST_OPEN, SoundCategory.MASTER, 0.6f, 1.2f);
    }

    private static Component line(String text, NamedTextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }

    private static Component line(Component c) {
        return c.decoration(TextDecoration.ITALIC, false);
    }

    private ItemStack icon(Player p, Kit kit) {
        ItemStack it = new ItemStack(kit.icon());
        ItemMeta meta = it.getItemMeta();
        meta.displayName(line(Component.text(kit.name(), kit.color(), TextDecoration.BOLD)));

        List<Component> lore = new ArrayList<>();
        lore.add(line("▪ ━━━━━━━━━━━━━━━━━━ ▪", NamedTextColor.DARK_GRAY));
        lore.add(line(Component.text("Cooldown: ", NamedTextColor.YELLOW)
                .append(Component.text(formatTime(kit.cooldownSeconds()), NamedTextColor.WHITE))));
        lore.add(Component.empty());

        if (!p.hasPermission(kit.permission())) {
            lore.add(line("✖ Your rank can't use this kit.", NamedTextColor.RED));
        } else {
            long left = remaining(p, kit);
            if (left > 0) {
                lore.add(line(Component.text("⌛ Available in ", NamedTextColor.RED)
                        .append(Component.text(formatTime(left), NamedTextColor.WHITE))));
            } else {
                lore.add(line("✔ Click to claim!", NamedTextColor.GREEN));
            }
        }
        lore.add(line("▪ ━━━━━━━━━━━━━━━━━━ ▪", NamedTextColor.DARK_GRAY));

        meta.lore(lore);
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS);
        it.setItemMeta(meta);
        return it;
    }

    @EventHandler
    public void onClick(InventoryClickEvent ev) {
        if (!(ev.getView().getTopInventory().getHolder() instanceof KitsHolder)) return;
        ev.setCancelled(true);
        if (!(ev.getWhoClicked() instanceof Player p)) return;
        if (ev.getClickedInventory() != ev.getView().getTopInventory()) return;

        for (Kit kit : kits.values()) {
            if (kit.slot() == ev.getSlot()) {
                claim(p, kit);
                // refresh icons
                Inventory inv = ev.getView().getTopInventory();
                for (Kit k : kits.values()) inv.setItem(k.slot(), icon(p, k));
                return;
            }
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent ev) {
        if (ev.getView().getTopInventory().getHolder() instanceof KitsHolder) ev.setCancelled(true);
    }

    // ----------------------------------------------------------------- claim

    private void claim(Player p, Kit kit) {
        if (!p.hasPermission(kit.permission())) {
            p.sendMessage(PREFIX.append(Component.text("Your rank can't use the ", NamedTextColor.RED)
                    .append(Component.text(kit.name(), kit.color(), TextDecoration.BOLD))
                    .append(Component.text(" kit.", NamedTextColor.RED))));
            deny(p);
            return;
        }
        long left = remaining(p, kit);
        if (left > 0) {
            p.sendMessage(PREFIX.append(Component.text("You can claim ", NamedTextColor.RED)
                    .append(Component.text(kit.name(), kit.color(), TextDecoration.BOLD))
                    .append(Component.text(" again in ", NamedTextColor.RED))
                    .append(Component.text(formatTime(left), NamedTextColor.WHITE))));
            deny(p);
            return;
        }

        boolean dropped = giveKit(p, kit);
        if (!p.hasPermission("starkkits.bypass")) {
            cooldowns.computeIfAbsent(p.getUniqueId(), k -> new HashMap<>())
                    .put(kit.id(), System.currentTimeMillis() + kit.cooldownSeconds() * 1000L);
            saveData();
        }

        p.sendMessage(PREFIX.append(Component.text("You claimed the ", NamedTextColor.GRAY)
                .append(Component.text(kit.name(), kit.color(), TextDecoration.BOLD))
                .append(Component.text(" kit!", NamedTextColor.GRAY))));
        if (dropped) p.sendMessage(PREFIX.append(
                Component.text("Your inventory was full, some items were dropped.", NamedTextColor.YELLOW)));
        success(p);
    }

    // ---------------------------------------------------------------- loadout

    /*
     * One string per row: hotbar (slots 0-8), then inventory rows 9-17, 18-26, 27-35.
     * S sword | P pickaxe | O obsidian | C end crystal | E ender pearl | T totem | A respawn anchor
     * G glowstone | F golden apple | H shield | B XP bottle | K ender chest | _ empty
     */
    private static final Map<String, String[]> LAYOUTS = Map.of(
            "stark", new String[]{"SOCETAGFH", "EETTTTTTB", "ECTTTTTTB", "OCTTTTTTP"},
            "media", new String[]{"SOCETAGFP", "EHTTTTTTB", "EKTTTTTTB", "OCTTTTTTT"},
            "voter", new String[]{"SOCETAGFP", "ETTTTTTTB", "ETTTTTTTB", "ETTTTTTTT"});

    private static ItemStack stack(Material m, int n) { return new ItemStack(m, n); }

    private static boolean isEmpty(ItemStack it) { return it == null || it.getType().isAir(); }

    private static ItemStack token(char c, List<ItemStack> gear, String kitId) {
        boolean voter = kitId.equals("voter");
        return switch (c) {
            case 'S' -> gear.get(4);
            case 'P' -> gear.get(5);
            case 'O' -> stack(Material.OBSIDIAN, voter ? 32 : 64);
            case 'C' -> stack(Material.END_CRYSTAL, 64);
            case 'E' -> stack(Material.ENDER_PEARL, 16);
            case 'T' -> stack(Material.TOTEM_OF_UNDYING, 1);
            case 'A' -> stack(Material.RESPAWN_ANCHOR, voter ? 32 : 64);
            case 'G' -> stack(Material.GLOWSTONE, 64);
            case 'F' -> stack(Material.GOLDEN_APPLE, 64);
            case 'H' -> stack(Material.SHIELD, 1);
            case 'B' -> stack(Material.EXPERIENCE_BOTTLE, 64);
            case 'K' -> stack(Material.ENDER_CHEST, 64);
            default -> null;
        };
    }

    /** Gives the kit using its own layout. Returns true if something had to be dropped. */
    private boolean giveKit(Player p, Kit kit) {
        List<ItemStack> gear = kit.items().get(); // helmet, chestplate, leggings, boots, sword, pickaxe
        PlayerInventory inv = p.getInventory();
        List<ItemStack> left = new ArrayList<>();

        if (isEmpty(inv.getHelmet())) inv.setHelmet(gear.get(0)); else left.add(gear.get(0));
        if (isEmpty(inv.getChestplate())) inv.setChestplate(gear.get(1)); else left.add(gear.get(1));
        if (isEmpty(inv.getLeggings())) inv.setLeggings(gear.get(2)); else left.add(gear.get(2));
        if (isEmpty(inv.getBoots())) inv.setBoots(gear.get(3)); else left.add(gear.get(3));

        ItemStack offTotem = stack(Material.TOTEM_OF_UNDYING, 1);
        if (isEmpty(inv.getItemInOffHand())) inv.setItemInOffHand(offTotem); else left.add(offTotem);

        String[] rows = LAYOUTS.get(kit.id());
        if (rows == null) {
            left.add(gear.get(4));
            left.add(gear.get(5));
        } else {
            for (int r = 0; r < rows.length; r++) {
                for (int c = 0; c < rows[r].length(); c++) {
                    ItemStack it = token(rows[r].charAt(c), gear, kit.id());
                    if (it == null) continue;
                    int slot = r * 9 + c;
                    if (isEmpty(inv.getItem(slot))) inv.setItem(slot, it); else left.add(it);
                }
            }
        }

        boolean dropped = false;
        for (ItemStack it : left) {
            for (ItemStack rest : inv.addItem(it).values()) {
                p.getWorld().dropItem(p.getLocation(), rest);
                dropped = true;
            }
        }
        return dropped;
    }

    private void success(Player p) {
        var loc = p.getLocation();
        p.playSound(loc, Sound.ENTITY_PLAYER_LEVELUP, SoundCategory.MASTER, 0.8f, 1.0f);
        p.playSound(loc, Sound.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.MASTER, 1.0f, 1.3f);
        p.playSound(loc, Sound.ITEM_ARMOR_EQUIP_DIAMOND, SoundCategory.MASTER, 0.9f, 1.0f);
        Bukkit.getScheduler().runTaskLater(this, () ->
                p.playSound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.MASTER, 1.0f, 1.7f), 4L);
    }

    private void deny(Player p) {
        p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, SoundCategory.MASTER, 0.8f, 1.0f);
    }

    // -------------------------------------------------------------- cooldown

    private long remaining(Player p, Kit kit) {
        if (p.hasPermission("starkkits.bypass")) return 0;
        Map<String, Long> m = cooldowns.get(p.getUniqueId());
        if (m == null) return 0;
        Long until = m.get(kit.id());
        if (until == null) return 0;
        long left = (until - System.currentTimeMillis() + 999) / 1000;
        return Math.max(0, left);
    }

    private void loadData() {
        cooldowns.clear();
        if (!dataFile.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(dataFile);
        var sec = y.getConfigurationSection("cooldowns");
        if (sec == null) return;
        for (String uuid : sec.getKeys(false)) {
            try {
                UUID id = UUID.fromString(uuid);
                Map<String, Long> m = new HashMap<>();
                var ks = sec.getConfigurationSection(uuid);
                if (ks == null) continue;
                for (String k : ks.getKeys(false)) m.put(k, ks.getLong(k));
                cooldowns.put(id, m);
            } catch (IllegalArgumentException ignored) { }
        }
    }

    private void saveData() {
        long now = System.currentTimeMillis();
        YamlConfiguration y = new YamlConfiguration();
        cooldowns.forEach((id, m) -> m.forEach((k, v) -> {
            if (v > now) y.set("cooldowns." + id + "." + k, v);
        }));
        try {
            getDataFolder().mkdirs();
            y.save(dataFile);
        } catch (IOException ex) {
            getLogger().warning("Could not save data.yml: " + ex.getMessage());
        }
    }

    // --------------------------------------------------------------- command

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        if (a.length >= 1 && a[0].equalsIgnoreCase("reload")) {
            if (!s.hasPermission("starkkits.admin")) { s.sendMessage(Component.text("No permission.", NamedTextColor.RED)); return true; }
            reloadConfig();
            registerKits();
            s.sendMessage(PREFIX.append(Component.text("Reloaded.", NamedTextColor.GREEN)));
            return true;
        }
        if (a.length >= 1 && a[0].equalsIgnoreCase("reset")) {
            if (!s.hasPermission("starkkits.admin")) { s.sendMessage(Component.text("No permission.", NamedTextColor.RED)); return true; }
            if (a.length < 3) { s.sendMessage(Component.text("Usage: /kit reset <player> <kit>", NamedTextColor.RED)); return true; }
            Player t = Bukkit.getPlayerExact(a[1]);
            if (t == null) { s.sendMessage(Component.text("Player not online.", NamedTextColor.RED)); return true; }
            Map<String, Long> m = cooldowns.get(t.getUniqueId());
            if (m != null) m.remove(a[2].toLowerCase(Locale.ROOT));
            saveData();
            s.sendMessage(PREFIX.append(Component.text("Cooldown reset for " + t.getName() + ".", NamedTextColor.GREEN)));
            return true;
        }
        if (!(s instanceof Player p)) { s.sendMessage("Players only."); return true; }
        if (!p.hasPermission("starkkits.use")) { p.sendMessage(Component.text("No permission.", NamedTextColor.RED)); return true; }
        openGui(p);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String l, String[] a) {
        if (!s.hasPermission("starkkits.admin")) return List.of();
        if (a.length == 1) return List.of("reload", "reset");
        if (a.length == 2 && a[0].equalsIgnoreCase("reset"))
            return Bukkit.getOnlinePlayers().stream().map(Player::getName).toList();
        if (a.length == 3 && a[0].equalsIgnoreCase("reset")) return new ArrayList<>(kits.keySet());
        return List.of();
    }

    // --------------------------------------------------------------- helpers

    private static String formatTime(long sec) {
        long h = sec / 3600, m = (sec % 3600) / 60, s = sec % 60;
        StringBuilder sb = new StringBuilder();
        if (h > 0) sb.append(h).append("h ");
        if (m > 0) sb.append(m).append("m ");
        if (s > 0 && h == 0) sb.append(s).append("s");
        String r = sb.toString().trim();
        return r.isEmpty() ? "0s" : r;
    }

    private static String pretty(Material m) {
        StringBuilder sb = new StringBuilder();
        for (String w : m.name().split("_")) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(w.charAt(0)).append(w.substring(1).toLowerCase(Locale.ROOT));
        }
        return sb.toString();
    }

    private static String enchName(Enchantment e) {
        StringBuilder sb = new StringBuilder();
        for (String w : e.getKey().getKey().split("_")) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        }
        return sb.toString();
    }

    private static String roman(int n) {
        return switch (n) { case 1 -> "I"; case 2 -> "II"; case 3 -> "III"; case 4 -> "IV"; case 5 -> "V"; default -> String.valueOf(n); };
    }
}
