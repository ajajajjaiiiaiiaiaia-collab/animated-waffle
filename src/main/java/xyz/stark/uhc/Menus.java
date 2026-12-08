package xyz.stark.uhc;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** All chest GUIs. */
final class Menus implements Listener {
    private static final class Menu implements InventoryHolder {
        final Inventory inventory;
        final Map<Integer, Consumer<ClickType>> actions = new HashMap<>();

        Menu(int rows, String title) {
            inventory = Bukkit.createInventory(this, rows * 9, Text.mm(title));
            ItemStack dark = Text.item(Material.BLACK_STAINED_GLASS_PANE, " ");
            ItemStack gold = Text.item(Material.ORANGE_STAINED_GLASS_PANE, " ");
            for (int i = 0; i < rows * 9; i++) {
                int col = i % 9;
                int row = i / 9;
                boolean corner = (col <= 1 || col >= 7) && (row == 0 || row == rows - 1)
                        && !(col == 1 && rows < 3) && !(col == 7 && rows < 3);
                inventory.setItem(i, corner ? gold : dark);
            }
        }

        void set(int slot, ItemStack item) {
            inventory.setItem(slot, item);
        }

        void set(int slot, ItemStack item, Consumer<ClickType> action) {
            inventory.setItem(slot, item);
            actions.put(slot, action);
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private final StarkUHC plugin;

    Menus(StarkUHC plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Menu menu)) {
            return;
        }
        e.setCancelled(true);
        if (e.getClickedInventory() != menu.inventory) {
            return;
        }
        Consumer<ClickType> action = menu.actions.get(e.getRawSlot());
        if (action != null) {
            ClickType click = e.getClick();
            Player p = (Player) e.getWhoClicked();
            Text.sound(p, "minecraft:ui.button.click", 1.2f);
            // run next tick: inventories must not be reopened from inside the click event
            Bukkit.getScheduler().runTask(plugin, () -> action.accept(click));
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Menu) {
            e.setCancelled(true);
        }
    }

    private static final String TITLE = "<bold><gradient:#c2410c:#7c2d12>";

    void main(Player p) {
        Menu menu = new Menu(3, TITLE + "✦ STARK UHC ✦");
        Game game = plugin.game();
        boolean joined = game.participant(p.getUniqueId()) != null;
        if (game.phase() == Game.Phase.LOBBY) {
            if (joined) {
                menu.set(11, Text.item(Material.RED_DYE, "<red><bold>" + Text.t("انسحاب", "Leave"),
                        Text.t("أنت مسجل في الحدث", "You are registered")), c -> {
                    game.leaveLobby(p.getUniqueId());
                    main(p);
                });
            } else {
                menu.set(11, Text.item(Material.LIME_DYE, "<green><bold>" + Text.t("انضم للحدث", "Join the event"),
                        Text.t("المسجلون: ", "Registered: ") + "<white>" + game.participants.size()), c -> {
                    game.join(p);
                    main(p);
                });
            }
        } else {
            menu.set(11, Text.item(Material.CLOCK, "<yellow><bold>" + game.phase().label(),
                    game.phase() == Game.Phase.IDLE ? Text.t("انتظر إعلان الحدث القادم", "Wait for the next event")
                            : Text.t("الأحياء: ", "Alive: ") + "<white>" + game.aliveCount()));
        }
        menu.set(13, Text.item(Material.ENCHANTED_BOOK, "<gold><bold>" + Text.t("السيناريوهات", "Scenarios"),
                Text.t("المفعلة: ", "Active: ") + "<white>" + plugin.settings().scenarios.size()), c -> scenarios(p, false));
        Stats.Row me = plugin.stats().row(p.getUniqueId(), p.getName());
        menu.set(15, Text.item(Material.NETHER_STAR, "<aqua><bold>" + Text.t("المتصدرون", "Leaderboard"),
                Text.t("انتصاراتك: ", "Your wins: ") + "<white>" + me.wins(),
                Text.t("قتلاتك: ", "Your kills: ") + "<white>" + me.kills(),
                Text.t("مبارياتك: ", "Your games: ") + "<white>" + me.games()), c -> top(p));
        if (game.phase().running() && !game.isFighting(p.getUniqueId())) {
            menu.set(22, Text.item(Material.ENDER_EYE, "<light_purple><bold>" + Text.t("مشاهدة", "Spectate")), c -> {
                p.closeInventory();
                if (plugin.snapshots().has(p.getUniqueId())) {
                    spectate(p);
                } else {
                    game.spectate(p);
                }
            });
        }
        if (StarkUHC.isHost(p)) {
            menu.set(26, Text.item(Material.COMMAND_BLOCK, "<red><bold>" + Text.t("لوحة المضيف", "Host panel")), c -> host(p));
        }
        p.openInventory(menu.inventory);
    }

    void host(Player p) {
        if (!StarkUHC.isHost(p)) {
            return;
        }
        Game game = plugin.game();
        Menu menu = new Menu(5, TITLE + Text.t("لوحة المضيف", "Host Panel"));
        menu.set(4, Text.item(Material.BEACON, "<gold><bold>" + game.phase().label(),
                Text.t("اللاعبون: ", "Players: ") + "<white>" + game.participants.size(),
                Text.t("الأحياء: ", "Alive: ") + "<white>" + game.aliveCount(),
                Text.t("العالم: ", "World: ") + "<white>" + (plugin.worlds().world() == null ? Text.t("غير جاهز", "none")
                        : plugin.worlds().pregenerating() ? plugin.worlds().pregenPercent() + "%" : Text.t("جاهز", "ready"))),
                c -> host(p));

        menu.set(19, Text.item(Material.OAK_DOOR, "<green><bold>" + Text.t("① فتح التسجيل", "① Open lobby"),
                Text.t("ينشئ عالما جديدا ويعلن الحدث", "Creates a world and announces")), c -> {
            if (!game.open(p)) {
                Text.send(p, Text.t("<red>يوجد حدث قائم", "<red>An event already exists"));
            }
            host(p);
        });
        menu.set(21, Text.item(Material.EMERALD_BLOCK, "<green><bold>" + Text.t("② ابدأ اللعبة", "② Start game"),
                Text.t("يوزع اللاعبين ويبدأ العد", "Scatters players and counts down")), c -> {
            String problem = game.start();
            if (problem != null) {
                Text.send(p, "<red>" + problem);
                host(p);
            } else {
                p.closeInventory();
            }
        });
        menu.set(23, Text.item(Material.SPECTRAL_ARROW, "<yellow><bold>" + Text.t("تخطي المرحلة", "Skip phase"),
                Text.t("ينتقل للحدث التالي فورا", "Jump to the next timeline event")), c -> {
            game.skip();
            host(p);
        });
        menu.set(25, Text.item(Material.BARRIER, "<red><bold>" + Text.t("إنهاء الحدث", "Stop event"),
                Text.t("<red>Shift + ضغطة للتأكيد", "<red>Shift-click to confirm")), c -> {
            if (c.isShiftClick()) {
                p.closeInventory();
                game.stop();
            }
        });

        menu.set(29, Text.item(Material.GRASS_BLOCK, "<green><bold>" + Text.t("عالم جديد", "New world"),
                Text.t("متاح قبل بدء اللعبة فقط", "Only before the game starts")), c -> {
            if (game.phase() == Game.Phase.IDLE || game.phase() == Game.Phase.LOBBY) {
                p.closeInventory();
                Text.send(p, Text.t("جار إنشاء العالم...", "Creating world..."));
                plugin.worlds().create();
                host(p);
            }
        });
        menu.set(30, Text.item(Material.FILLED_MAP, "<aqua><bold>" + Text.t("تجهيز العالم مسبقا", "Pre-generate"),
                Text.t("يقلل اللاق أثناء اللعبة (مستحسن)", "Less lag in game (recommended)")), c -> {
            if (plugin.worlds().world() != null && !game.phase().running()) {
                plugin.worlds().pregenerate(() -> game.broadcast(Text.t("<green>العالم جاهز!", "<green>World is ready!")));
                if (StarkUHC.isHost(p)) {
                    Text.send(p, Text.t("بدأ تجهيز العالم", "Pre-generation started"));
                }
                host(p);
            }
        });
        menu.set(31, Text.item(Material.RECOVERY_COMPASS, "<green><bold>" + Text.t("حدد السبون هنا", "Set spawn here"),
                plugin.settings().spawn() == null ? Text.t("<red>غير محدد", "<red>Not set") : Text.t("<green>محدد", "<green>Set")), c -> {
            p.closeInventory();
            p.performCommand("starkuhc:uhc setspawn");
        });
        menu.set(32, Text.item(Material.ENCHANTED_BOOK, "<gold><bold>" + Text.t("السيناريوهات", "Scenarios")), c -> scenarios(p, true));
        menu.set(33, Text.item(Material.COMPARATOR, "<gold><bold>" + Text.t("الإعدادات", "Settings")), c -> settings(p));
        p.openInventory(menu.inventory);
    }

    void scenarios(Player p, boolean editing) {
        Menu menu = new Menu(4, TITLE + Text.t("السيناريوهات", "Scenarios"));
        int[] slots = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25};
        Scenario[] all = Scenario.values();
        for (int i = 0; i < all.length && i < slots.length; i++) {
            Scenario s = all[i];
            boolean on = plugin.settings().on(s);
            ItemStack item = Text.item(s.icon, (on ? "<green><bold>✔ " : "<red><bold>✘ ") + s.title, s.description(),
                    "", on ? "<green>" + Text.t("مفعل", "Enabled") : "<dark_gray>" + Text.t("معطل", "Disabled"));
            ItemMeta meta = item.getItemMeta();
            meta.setEnchantmentGlintOverride(on);
            item.setItemMeta(meta);
            if (editing && StarkUHC.isHost(p)) {
                menu.set(slots[i], item, c -> {
                    plugin.settings().toggle(s);
                    scenarios(p, true);
                });
            } else {
                menu.set(slots[i], item);
            }
        }
        menu.set(31, back(), c -> {
            if (editing) {
                host(p);
            } else {
                main(p);
            }
        });
        p.openInventory(menu.inventory);
    }

    private void settings(Player p) {
        if (!StarkUHC.isHost(p)) {
            return;
        }
        Menu menu = new Menu(5, TITLE + Text.t("الإعدادات", "Settings"));
        int[] slots = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25};
        Settings.Num[] nums = Settings.Num.values();
        for (int i = 0; i < nums.length && i < slots.length; i++) {
            Settings.Num n = nums[i];
            menu.set(slots[i], Text.item(n.icon, "<yellow><bold>" + n.label(),
                    "<white><bold>" + plugin.settings().get(n), "",
                    Text.t("يسار: +", "Left: +") + n.step + Text.t("  يمين: -", "  Right: -") + n.step,
                    Text.t("مع Shift: ×10", "Shift: ×10")), c -> {
                int delta = n.step * (c.isShiftClick() ? 10 : 1);
                plugin.settings().set(n, plugin.settings().get(n) + (c.isRightClick() ? -delta : delta));
                settings(p);
            });
        }
        toggle(menu, p, 29, "eternal-day", Material.SUNFLOWER, Text.t("نهار دائم", "Eternal day"));
        toggle(menu, p, 31, "golden-heads", Material.PLAYER_HEAD, Text.t("الرؤوس الذهبية", "Golden heads"));
        toggle(menu, p, 33, "fill-teams", Material.CYAN_BANNER, Text.t("دمج الفرق عشوائيا", "Fill teams"));
        boolean onJoin = plugin.settings().spawnOnServerJoin();
        menu.set(28, Text.item(Material.RECOVERY_COMPASS, (onJoin ? "<green><bold>✔ " : "<red><bold>✘ ")
                + Text.t("نقل للسبون عند دخول السيرفر", "Spawn on server join")), c -> {
            plugin.settings().toggleSpawnOnServerJoin();
            settings(p);
        });
        menu.set(40, back(), c -> host(p));
        p.openInventory(menu.inventory);
    }

    private void toggle(Menu menu, Player p, int slot, String key, Material icon, String label) {
        boolean on = plugin.settings().flag(key);
        menu.set(slot, Text.item(icon, (on ? "<green><bold>✔ " : "<red><bold>✘ ") + label), c -> {
            plugin.settings().toggleFlag(key);
            settings(p);
        });
    }

    private void top(Player p) {
        Menu menu = new Menu(4, TITLE + Text.t("المتصدرون", "Leaderboard"));
        int[] slots = {13, 12, 14, 19, 20, 21, 22, 23, 24, 25};
        List<Stats.Row> rows = plugin.stats().top(slots.length);
        for (int i = 0; i < rows.size(); i++) {
            Stats.Row row = rows.get(i);
            menu.set(slots[i], head(row.id(), (i == 0 ? "<gold>" : i < 3 ? "<yellow>" : "<white>") + "<bold>#" + (i + 1) + " "
                    + Text.escape(row.name()),
                    Text.t("انتصارات: ", "Wins: ") + "<gold>" + row.wins(),
                    Text.t("قتلات: ", "Kills: ") + "<red>" + row.kills(),
                    Text.t("وفيات: ", "Deaths: ") + "<white>" + row.deaths(),
                    Text.t("مباريات: ", "Games: ") + "<white>" + row.games()));
        }
        menu.set(31, back(), c -> main(p));
        p.openInventory(menu.inventory);
    }

    /** Teleport menu for spectators and eliminated players. */
    void spectate(Player p) {
        Game game = plugin.game();
        if (game.isFighting(p.getUniqueId()) || !plugin.snapshots().has(p.getUniqueId())) {
            return;
        }
        Menu menu = new Menu(6, TITLE + Text.t("اللاعبون الأحياء", "Alive players"));
        int slot = 0;
        for (Participant part : game.participants.values()) {
            Player target = part.player();
            if (!part.alive || target == null || slot >= 54) {
                continue;
            }
            menu.set(slot++, head(part.id, "<yellow>" + Text.escape(part.name),
                    "<red>❤ " + (int) Math.ceil(target.getHealth()), "<gray>⚔ " + part.kills), c -> {
                p.closeInventory();
                if (target.isOnline() && !game.isFighting(p.getUniqueId()) && plugin.worlds().isEventWorld(target.getWorld())) {
                    p.teleport(target.getLocation());
                }
            });
        }
        p.openInventory(menu.inventory);
    }

    private static ItemStack back() {
        return Text.item(Material.ARROW, "<gray>" + Text.t("رجوع", "Back"));
    }

    private static ItemStack head(java.util.UUID owner, String name, String... lore) {
        ItemStack item = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta meta = (SkullMeta) item.getItemMeta();
        meta.setOwningPlayer(Bukkit.getOfflinePlayer(owner));
        Text.decorate(meta, name, lore);
        item.setItemMeta(meta);
        return item;
    }
}
