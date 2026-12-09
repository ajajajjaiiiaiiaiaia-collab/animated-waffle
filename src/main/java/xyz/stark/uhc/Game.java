package xyz.stark.uhc;

import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FireworkEffect;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** The event state machine: lobby, scatter, grace, PvP, shrinking border, meetup and finish. */
final class Game {
    enum Phase {
        IDLE, LOBBY, STARTING, GRACE, PVP, SHRINK, MEETUP, ENDING;

        boolean running() {
            return this == GRACE || this == PVP || this == SHRINK || this == MEETUP;
        }

        String label() {
            return switch (this) {
                case IDLE -> Text.t("لا يوجد حدث", "No event");
                case LOBBY -> Text.t("التسجيل مفتوح", "Lobby open");
                case STARTING -> Text.t("البداية", "Starting");
                case GRACE -> Text.t("فترة السلام", "Grace period");
                case PVP -> Text.t("القتال مفعل", "PvP enabled");
                case SHRINK -> Text.t("الحدود تتقلص", "Border shrinking");
                case MEETUP -> Text.t("المواجهة الأخيرة", "Meetup");
                case ENDING -> Text.t("انتهت", "Finished");
            };
        }
    }

    private final StarkUHC plugin;
    final Map<UUID, Participant> participants = new LinkedHashMap<>();
    final List<Team> teams = new ArrayList<>();
    final Set<UUID> spectators = new HashSet<>();
    /** invited player -> inviter, only used while the lobby is open */
    final Map<UUID, Set<UUID>> invites = new HashMap<>();

    private Phase phase = Phase.IDLE;
    private int elapsed;
    private int countdown;
    private int endingLeft;
    private int nextTeam = 1;
    private int startedPlayers;
    private int run;
    private boolean scattered;
    private boolean healed;
    private boolean glowing;
    private int meetupAt;
    private int borderSeconds;
    private Team winner;

    // Settings are frozen at start so editing the panel mid-game cannot corrupt the timeline.
    private int teamSize;
    private int healAt;
    private int pvpAt;
    private int borderAt;
    private int shrinkFor;
    private int glowAfter;

    Game(StarkUHC plugin) {
        this.plugin = plugin;
    }

    Phase phase() {
        return phase;
    }

    int elapsed() {
        return elapsed;
    }

    int countdown() {
        return countdown;
    }

    boolean pvpAllowed() {
        return phase == Phase.PVP || phase == Phase.SHRINK || phase == Phase.MEETUP;
    }

    Participant participant(UUID id) {
        return participants.get(id);
    }

    /** True while this player is a living contestant of a started game. */
    boolean isFighting(UUID id) {
        Participant p = participants.get(id);
        return p != null && p.alive && (phase == Phase.STARTING || phase.running() || phase == Phase.ENDING);
    }

    /** Everyone who should see event messages. */
    List<Player> audience() {
        List<Player> out = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (participants.containsKey(p.getUniqueId()) || spectators.contains(p.getUniqueId())) {
                out.add(p);
            }
        }
        return out;
    }

    void broadcast(String message) {
        audience().forEach(p -> Text.send(p, message));
        Bukkit.getConsoleSender().sendMessage(Text.mm(Text.PREFIX + message));
    }

    private void announce(String title, String subtitle, String sound) {
        for (Player p : audience()) {
            Text.title(p, title, subtitle, 2500);
            Text.sound(p, sound, 1f);
        }
    }

    long aliveCount() {
        return participants.values().stream().filter(p -> p.alive).count();
    }

    long aliveTeams() {
        return teams.stream().filter(Team::alive).count();
    }

    /** Seconds until the next timeline event, or -1 when there is none. */
    int nextEventIn() {
        return nextEventAt() < 0 ? -1 : nextEventAt() - elapsed;
    }

    String nextEventName() {
        if (!healed && elapsed < healAt) {
            return Text.t("الشفاء الأخير", "Final heal");
        }
        return switch (phase) {
            case GRACE -> Text.t("تفعيل القتال", "PvP");
            case PVP -> Text.t("تقلص الحدود", "Border");
            case SHRINK -> Text.t("المواجهة", "Meetup");
            case MEETUP -> glowing || glowAfter == 0 ? "" : Text.t("التوهج", "Glow");
            default -> "";
        };
    }

    private int nextEventAt() {
        if (!phase.running()) {
            return -1;
        }
        if (!healed && elapsed < healAt) {
            return healAt;
        }
        return switch (phase) {
            case GRACE -> pvpAt;
            case PVP -> borderAt;
            case SHRINK -> borderAt + shrinkFor;
            case MEETUP -> glowing || glowAfter == 0 ? -1 : meetupAt + glowAfter;
            default -> -1;
        };
    }

    /** Length of the segment leading to the next event, for the boss bar. */
    float nextEventProgress() {
        int at = nextEventAt();
        if (at < 0) {
            return 1f;
        }
        int from;
        if (!healed && elapsed < healAt) {
            from = 0;
        } else {
            from = switch (phase) {
                case GRACE -> healAt < pvpAt ? healAt : 0;
                case PVP -> pvpAt;
                case SHRINK -> borderAt;
                case MEETUP -> meetupAt;
                default -> 0;
            };
        }
        return Math.max(0f, Math.min(1f, (at - elapsed) / (float) Math.max(1, at - from)));
    }

    // ───────────────────────── lobby ─────────────────────────

    boolean open(Player host) {
        if (phase != Phase.IDLE) {
            return false;
        }
        phase = Phase.LOBBY;
        if (plugin.worlds().world() == null && plugin.worlds().create() == null) {
            phase = Phase.IDLE;
            return false;
        }
        Bukkit.getServer().sendMessage(Text.mm(Text.PREFIX
                + Text.t("<yellow>تم فتح التسجيل في حدث UHC! </yellow>", "<yellow>A UHC event is open! </yellow>")
                + "<click:run_command:'/uhc join'><hover:show_text:'/uhc join'><bold><green>"
                + Text.t("[ اضغط للانضمام ]", "[ CLICK TO JOIN ]") + "</green></bold></hover></click>"));
        Bukkit.getOnlinePlayers().forEach(p -> Text.sound(p, "minecraft:block.note_block.bell", 1.2f));
        String scenarios = plugin.settings().scenarios.stream().map(s -> s.title).reduce((a, b) -> a + ", " + b).orElse("Vanilla");
        Settings set = plugin.settings();
        plugin.webhook().send(set.discordText("open.title", Text.t("🏆 حدث UHC مفتوح الآن", "🏆 A UHC event is open")),
                set.discordText("open.description", Text.t("ادخل السيرفر واكتب `/uhc join`\n**السيناريوهات:** {scenarios}",
                        "Join the server and type `/uhc join`\n**Scenarios:** {scenarios}")).replace("{scenarios}", scenarios), 0xFFB52E);
        return true;
    }

    boolean join(Player p) {
        if (phase != Phase.LOBBY) {
            return false;
        }
        spectators.remove(p.getUniqueId());
        if (participants.putIfAbsent(p.getUniqueId(), new Participant(p.getUniqueId(), p.getName())) != null) {
            return false;
        }
        broadcast("<green>+ <white>" + p.getName() + " <dark_gray>(" + participants.size() + ")");
        Location spawn = plugin.settings().spawn();
        if (spawn != null) {
            p.leaveVehicle();
            p.teleport(spawn);
        }
        Text.sound(p, "minecraft:entity.experience_orb.pickup", 1f);
        return true;
    }

    void leaveLobby(UUID id) {
        Participant p = participants.remove(id);
        if (p == null) {
            return;
        }
        leaveTeam(p);
        invites.remove(id);
        invites.values().forEach(s -> s.remove(id));
        broadcast("<red>- <white>" + p.name + " <dark_gray>(" + participants.size() + ")");
    }

    void leaveTeam(Participant p) {
        Team t = p.team;
        if (t == null) {
            return;
        }
        t.members.remove(p);
        p.team = null;
        if (t.members.isEmpty()) {
            teams.remove(t);
        }
    }

    Team newTeam() {
        Team t = new Team(nextTeam++);
        teams.add(t);
        return t;
    }

    private void formTeams() {
        teamSize = plugin.settings().get(Settings.Num.TEAM_SIZE);
        List<Participant> solo = new ArrayList<>(participants.values().stream().filter(p -> p.team == null).toList());
        Collections.shuffle(solo);
        for (Participant p : solo) {
            Team target = null;
            if (teamSize > 1 && teams.size() >= 2 && plugin.settings().flag("fill-teams")) {
                target = teams.stream().filter(t -> t.members.size() < teamSize)
                        .min(Comparator.comparingInt(t -> t.members.size())).orElse(null);
            }
            (target != null ? target : newTeam()).add(p);
        }
    }

    // ───────────────────────── start ─────────────────────────

    /** Returns null on success, otherwise the reason the game cannot start. */
    String start() {
        if (phase != Phase.LOBBY) {
            return Text.t("افتح التسجيل أولا", "Open the lobby first");
        }
        if (plugin.worlds().pregenerating()) {
            return Text.t("انتظر انتهاء تجهيز العالم", "Wait for pre-generation to finish");
        }
        participants.values().removeIf(p -> {
            if (p.player() != null) {
                return false;
            }
            leaveTeam(p);
            return true;
        });
        int min = plugin.settings().get(Settings.Num.MIN_PLAYERS);
        if (participants.size() < min) {
            return Text.t("اللاعبون أقل من " + min, "Fewer than " + min + " players");
        }
        World world = plugin.worlds().world();
        if (world == null) {
            return Text.t("لا يوجد عالم", "No event world");
        }

        Settings s = plugin.settings();
        healAt = s.get(Settings.Num.FINAL_HEAL) * 60;
        pvpAt = s.get(Settings.Num.PVP) * 60;
        borderAt = Math.max(pvpAt, s.get(Settings.Num.BORDER_AT) * 60);
        shrinkFor = s.get(Settings.Num.SHRINK) * 60;
        glowAfter = s.get(Settings.Num.GLOW) * 60;
        formTeams();
        if (participants.size() > 1 && teams.size() < 2) {
            return Text.t("يلزم فريقان على الأقل", "At least two teams are needed");
        }
        world.getWorldBorder().setSize(s.get(Settings.Num.BORDER_SIZE));
        world.setTime(1000);

        phase = Phase.STARTING;
        scattered = false;
        countdown = s.get(Settings.Num.COUNTDOWN);
        elapsed = 0;
        healed = healAt == 0;
        glowing = false;
        startedPlayers = participants.size();
        invites.clear();
        announce("<gradient:#ffd452:#ff7a18><bold>UHC</bold></gradient>",
                Text.t("<gray>جار توزيع اللاعبين...", "<gray>Scattering players..."), "minecraft:block.beacon.activate");
        scatter(new ArrayList<>(teams), 0, new ArrayList<>(), ++run);
        return null;
    }

    private void scatter(List<Team> queue, int index, List<Location> taken, int thisRun) {
        if (thisRun != run || phase != Phase.STARTING) {
            return;
        }
        if (index >= queue.size()) {
            scattered = true;
            if (!checkWinner()) {
                broadcast(Text.t("<green>تم توزيع الجميع!", "<green>Everyone is in place!"));
            }
            return;
        }
        plugin.worlds().findSpot(taken, 0).whenComplete((spot, error) -> {
            if (thisRun != run || phase != Phase.STARTING) {
                return;
            }
            if (error != null) {
                plugin.getLogger().warning("Scatter failed: " + error);
                broadcast(Text.t("<red>فشل التوزيع، تم إلغاء الحدث", "<red>Scatter failed, event cancelled"));
                stop();
                return;
            }
            for (Participant p : new ArrayList<>(queue.get(index).members)) {
                enter(p, spot);
            }
            Bukkit.getScheduler().runTaskLater(plugin, () -> scatter(queue, index + 1, taken, thisRun), 4L);
        });
    }

    private void enter(Participant p, Location spot) {
        Player player = p.player();
        if (player == null || player.isDead() || !plugin.snapshots().save(player)) {
            // not safe to take this player in: drop them instead of risking their items
            participants.remove(p.id);
            leaveTeam(p);
            startedPlayers--;
            if (player != null) {
                Text.send(player, Text.t("<red>تعذر إدخالك للحدث", "<red>Could not add you to the event"));
            }
            return;
        }
        player.leaveVehicle();
        if (!player.teleport(spot)) {
            plugin.snapshots().restore(player);
            participants.remove(p.id);
            leaveTeam(p);
            startedPlayers--;
            return;
        }
        Snapshots.reset(player);
        player.setGameMode(GameMode.SURVIVAL);
        player.setInvulnerable(false);
        plugin.stats().add(p, "games", 1);
    }

    private void begin() {
        phase = Phase.GRACE;
        int food = plugin.settings().get(Settings.Num.STARTER_FOOD);
        for (Participant p : participants.values()) {
            Player player = p.player();
            if (player != null && food > 0) {
                player.getInventory().addItem(new ItemStack(Material.COOKED_BEEF, food));
            }
        }
        announce(Text.t("<green><bold>انطلقوا!", "<green><bold>GO!"),
                Text.t("<gray>القتال بعد " + (pvpAt / 60) + " دقيقة", "<gray>PvP in " + (pvpAt / 60) + " minutes"),
                "minecraft:entity.ender_dragon.growl");
        plugin.webhook().send(plugin.settings().discordText("start.title", Text.t("⚔️ بدأ حدث UHC", "⚔️ UHC started")),
                plugin.settings().discordText("start.description", Text.t("عدد اللاعبين: {players}", "Players: {players}"))
                        .replace("{players}", String.valueOf(participants.size())), 0x43D17A);
        advance();
    }

    // ───────────────────────── timeline ─────────────────────────

    /** Called once per second. */
    void tick() {
        if (phase == Phase.STARTING) {
            if (!scattered) {
                return;
            }
            if (countdown > 0) {
                for (Player p : audience()) {
                    if (countdown <= 5 || countdown % 5 == 0) {
                        Text.title(p, "<gradient:#ffd452:#ff7a18><bold>" + countdown, Text.t("<gray>استعد", "<gray>Get ready"), 900);
                        Text.sound(p, "minecraft:block.note_block.pling", countdown <= 3 ? 1.6f : 1f);
                    }
                }
                countdown--;
            } else {
                begin();
            }
        } else if (phase.running()) {
            elapsed++;
            warn();
            advance();
            expireOffline();
            if (glowing) {
                participants.values().stream().filter(p -> p.alive && p.player() != null)
                        .forEach(p -> p.player().addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 60, 0, false, false)));
            }
        } else if (phase == Phase.ENDING) {
            if (winner != null && endingLeft > 4) {
                fireworks();
            }
            if (--endingLeft <= 0) {
                finish();
            }
        }
    }

    private void warn() {
        int left = nextEventIn();
        if (left == 300 || left == 60 || left == 30 || left == 10 || (left > 0 && left <= 5)) {
            String time = Text.clock(left);
            broadcast("<yellow>" + nextEventName() + " <gray>" + Text.t("بعد", "in") + " <white>" + time);
            audience().forEach(p -> Text.sound(p, "minecraft:block.note_block.hat", 1.4f));
        }
    }

    private void advance() {
        if (!healed && elapsed >= healAt) {
            healed = true;
            for (Participant p : participants.values()) {
                Player player = p.player();
                if (p.alive && player != null) {
                    player.setHealth(Snapshots.maxHealth(player));
                    player.setFoodLevel(20);
                }
            }
            announce(Text.t("<red>❤ <white>الشفاء الأخير", "<red>❤ <white>Final Heal"),
                    Text.t("<gray>لا شفاء طبيعي بعد الآن", "<gray>No more free healing"), "minecraft:entity.player.levelup");
        }
        if (phase == Phase.GRACE && elapsed >= pvpAt) {
            phase = Phase.PVP;
            announce(Text.t("<red><bold>⚔ القتال مفعل ⚔", "<red><bold>⚔ PVP ENABLED ⚔"),
                    Text.t("<gray>احذر من خلفك", "<gray>Watch your back"), "minecraft:entity.wither.spawn");
        }
        if (phase == Phase.PVP && elapsed >= borderAt) {
            startShrink(shrinkFor);
        }
        if (phase == Phase.SHRINK && elapsed >= borderAt + shrinkFor) {
            phase = Phase.MEETUP;
            meetupAt = elapsed;
            announce(Text.t("<gold><bold>المواجهة الأخيرة", "<gold><bold>MEETUP"),
                    Text.t("<gray>توجهوا إلى المركز 0 , 0", "<gray>Head to 0 , 0"), "minecraft:event.raid.horn");
        }
        if (phase == Phase.MEETUP && !glowing && glowAfter > 0 && elapsed >= meetupAt + glowAfter) {
            glowing = true;
            broadcast(Text.t("<yellow>جميع اللاعبين يتوهجون الآن!", "<yellow>Everyone is glowing now!"));
        }
    }

    private void startShrink(int seconds) {
        phase = Phase.SHRINK;
        borderSeconds = seconds;
        World world = plugin.worlds().world();
        double end = Math.min(world.getWorldBorder().getSize(), plugin.settings().get(Settings.Num.BORDER_END));
        world.getWorldBorder().changeSize(end, borderSeconds * 20L);
        announce(Text.t("<aqua><bold>الحدود تتقلص", "<aqua><bold>BORDER SHRINKING"),
                Text.t("<gray>القطر النهائي " + (int) end, "<gray>Final size " + (int) end), "minecraft:block.bell.use");
    }

    /** Host shortcut: jump straight to the next phase. */
    boolean skip() {
        if (!phase.running()) {
            return false;
        }
        if (!healed) {
            healAt = elapsed;
        } else if (phase == Phase.GRACE) {
            pvpAt = elapsed;
            borderAt = Math.max(borderAt, elapsed);
        } else if (phase == Phase.PVP) {
            borderAt = elapsed;
        } else if (phase == Phase.SHRINK) {
            shrinkFor = elapsed - borderAt;
            jumpBorder();
        } else {
            glowing = true;
        }
        advance();
        return true;
    }

    /** Closes the border at once, first moving inside anyone the new wall would leave out. */
    private void jumpBorder() {
        World world = plugin.worlds().world();
        double end = Math.min(world.getWorldBorder().getSize(), plugin.settings().get(Settings.Num.BORDER_END));
        double limit = end / 2 - 3;
        for (Participant p : participants.values()) {
            Player player = p.player();
            if (!p.alive || player == null || player.getWorld() != world) {
                continue;
            }
            Location at = player.getLocation();
            if (Math.abs(at.getX()) > limit || Math.abs(at.getZ()) > limit) {
                int x = (int) Math.floor(Math.max(-limit, Math.min(limit, at.getX())));
                int z = (int) Math.floor(Math.max(-limit, Math.min(limit, at.getZ())));
                player.leaveVehicle();
                player.setFallDistance(0);
                player.teleport(new Location(world, x + 0.5, world.getHighestBlockYAt(x, z) + 1, z + 0.5, at.getYaw(), at.getPitch()));
            }
        }
        world.getWorldBorder().setSize(end);
    }

    private void expireOffline() {
        long limit = plugin.settings().get(Settings.Num.REJOIN) * 60_000L;
        long now = System.currentTimeMillis();
        for (Participant p : new ArrayList<>(participants.values())) {
            if (p.alive && p.offlineSince > 0 && now - p.offlineSince >= limit) {
                eliminateOffline(p, null);
            }
        }
    }

    // ───────────────────────── deaths ─────────────────────────

    /** Handles quitting while alive. Returns after either eliminating or starting the rejoin timer. */
    void handleQuit(Player player) {
        UUID id = player.getUniqueId();
        spectators.remove(id);
        Participant p = participants.get(id);
        if (p == null) {
            return;
        }
        if (phase == Phase.LOBBY) {
            leaveLobby(id);
            return;
        }
        if (!p.alive || !(phase.running() || phase == Phase.STARTING)) {
            return;
        }
        if (phase == Phase.STARTING && !plugin.snapshots().has(id)) {
            // not scattered yet: their inventory is still their survival one
            participants.remove(id);
            leaveTeam(p);
            startedPlayers--;
            return;
        }
        p.offlineSince = System.currentTimeMillis();
        p.logoutLocation = player.getLocation();
        p.logoutItems.clear();
        for (ItemStack item : player.getInventory().getContents()) {
            if (item != null && !item.isEmpty()) {
                p.logoutItems.add(item.clone());
            }
        }
        long tag = plugin.settings().get(Settings.Num.COMBAT_TAG) * 1000L;
        long now = System.currentTimeMillis();
        boolean attacked = p.lastAttacker != null && now - p.lastAttackedAt < tag;
        boolean attacking = p.lastTarget != null && now - p.lastHitAt < tag;
        if (pvpAllowed() && (attacked || attacking)) {
            eliminateOffline(p, participants.get(attacked ? p.lastAttacker : p.lastTarget));
        } else {
            broadcast("<yellow>" + p.name + " <gray>" + Text.t("خرج، لديه " + plugin.settings().get(Settings.Num.REJOIN) + " دقائق للعودة",
                    "left and has " + plugin.settings().get(Settings.Num.REJOIN) + " minutes to return"));
        }
    }

    private void eliminateOffline(Participant p, Participant killer) {
        List<ItemStack> loot = new ArrayList<>(p.logoutItems);
        p.logoutItems.clear();
        if (p.logoutLocation != null && p.logoutLocation.getWorld() == plugin.worlds().world()) {
            dropLoot(p, p.logoutLocation, loot);
        }
        eliminate(p, killer, p.logoutLocation);
    }

    /** Builds the loot for a fallen player: adds the head and applies Timebomb. Clears {@code loot} if consumed. */
    void prepareLoot(Participant dead, Location at, List<ItemStack> loot) {
        if (plugin.settings().flag("golden-heads")) {
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            SkullMeta meta = (SkullMeta) head.getItemMeta();
            meta.setOwningPlayer(Bukkit.getOfflinePlayer(dead.id));
            head.setItemMeta(meta);
            loot.add(head);
        }
        Inventory pack = dead.team != null ? dead.team.backpackIfAny() : null;
        if (pack != null && dead.team.members.stream().noneMatch(m -> m != dead && m.alive)) {
            for (ItemStack item : pack.getContents()) {
                if (item != null) {
                    loot.add(item);
                }
            }
            pack.clear();
        }
        if (plugin.settings().on(Scenario.TIMEBOMB) && !loot.isEmpty()) {
            timebomb(dead, at, loot);
        }
    }

    private void dropLoot(Participant dead, Location at, List<ItemStack> loot) {
        prepareLoot(dead, at, loot);
        loot.forEach(item -> at.getWorld().dropItemNaturally(at, item));
    }

    private void timebomb(Participant dead, Location at, List<ItemStack> loot) {
        World w = at.getWorld();
        int y = Math.max(w.getMinHeight() + 1, Math.min(w.getMaxHeight() - 2, at.getBlockY()));
        Block left = w.getBlockAt(at.getBlockX(), y, at.getBlockZ());
        Block right = left.getRelative(1, 0, 0);
        left.setType(Material.CHEST);
        right.setType(Material.CHEST);
        org.bukkit.block.data.type.Chest a = (org.bukkit.block.data.type.Chest) left.getBlockData();
        org.bukkit.block.data.type.Chest b = (org.bukkit.block.data.type.Chest) right.getBlockData();
        a.setType(org.bukkit.block.data.type.Chest.Type.LEFT);
        b.setType(org.bukkit.block.data.type.Chest.Type.RIGHT);
        left.setBlockData(a, false);
        right.setBlockData(b, false);
        Inventory inv = ((Chest) left.getState()).getInventory();
        List<ItemStack> overflow = new ArrayList<>();
        loot.forEach(item -> overflow.addAll(inv.addItem(item).values()));
        loot.clear();
        loot.addAll(overflow);

        ArmorStand label = w.spawn(left.getLocation().add(1, 1.1, 0.5), ArmorStand.class, stand -> {
            stand.setInvisible(true);
            stand.setMarker(true);
            stand.setCustomNameVisible(true);
            stand.setPersistent(false);
        });
        int[] seconds = {plugin.settings().timebombSeconds()};
        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            if (plugin.worlds().world() != w) {
                task.cancel();
                return;
            }
            if (seconds[0] > 0) {
                label.customName(Text.mm("<red>☠ <white><v> <gray>• <yellow>" + seconds[0] + "s", dead.name));
                seconds[0]--;
                return;
            }
            task.cancel();
            label.remove();
            for (Block block : new Block[]{left, right}) {
                if (block.getState() instanceof Chest chest) {
                    chest.getBlockInventory().clear();
                    block.setType(Material.AIR);
                }
            }
            w.createExplosion(left.getLocation().add(1, 0.5, 0.5), 5f, false, true);
        }, 0L, 20L);
    }

    /** Marks a contestant out, credits the killer and checks for a winner. */
    void eliminate(Participant p, Participant killer, Location where) {
        if (!p.alive) {
            return;
        }
        p.alive = false;
        p.offlineSince = 0;
        plugin.stats().add(p, "deaths", 1);
        if (killer != null && killer != p) {
            killer.kills++;
            plugin.stats().add(killer, "kills", 1);
            Player k = killer.player();
            if (k != null) {
                Text.sound(k, "minecraft:entity.arrow.hit_player", 1f);
                if (plugin.settings().on(Scenario.NO_CLEAN)) {
                    killer.protectedUntil = System.currentTimeMillis() + 20_000;
                    Text.send(k, Text.t("<aqua>أنت محمي لمدة 20 ثانية", "<aqua>You are protected for 20 seconds"));
                }
            }
            broadcast("<red>☠ <white>" + p.name + " <gray>" + Text.t("قتل على يد", "was slain by") + " <gold>" + killer.name
                    + " <dark_gray>[" + killer.kills + "]");
        } else {
            broadcast("<red>☠ <white>" + p.name + " <gray>" + Text.t("خرج من المنافسة", "was eliminated"));
        }
        if (where != null && where.getWorld() != null) {
            where.getWorld().strikeLightningEffect(where);
        }
        broadcast("<gray>" + Text.t("المتبقي: ", "Remaining: ") + "<white>" + aliveCount());
        checkWinner();
    }

    private boolean checkWinner() {
        if (!(phase.running() || phase == Phase.STARTING && scattered)) {
            return false;
        }
        // A one-player test run only ends when that player dies.
        long needed = startedPlayers <= 1 || teams.size() <= 1 ? 0 : 1;
        if (aliveTeams() > needed) {
            return false;
        }
        winner = teams.stream().filter(Team::alive).findFirst().orElse(null);
        phase = Phase.ENDING;
        endingLeft = 15;
        glowing = false;
        plugin.worlds().world().getWorldBorder().setSize(plugin.worlds().world().getWorldBorder().getSize());
        if (winner == null) {
            announce(Text.t("<gray>انتهت اللعبة", "<gray>Game over"), Text.t("<gray>لا يوجد فائز", "<gray>No winner"),
                    "minecraft:block.note_block.bass");
        } else {
            winner.members.forEach(m -> plugin.stats().add(m, "wins", 1));
            announce("<gradient:#ffd452:#ff7a18><bold>" + Text.t("👑 الفائز 👑", "👑 VICTORY 👑"),
                    "<white><bold>" + winner.names(), "minecraft:ui.toast.challenge_complete");
        }
        summary();
        return true;
    }

    private void summary() {
        List<Participant> top = participants.values().stream().filter(p -> p.kills > 0)
                .sorted(Comparator.comparingInt((Participant p) -> p.kills).reversed()).limit(3).toList();
        StringBuilder ranking = new StringBuilder();
        List<String> lines = new ArrayList<>();
        lines.add("<dark_gray><st>                                        </st>");
        lines.add("<gold><bold>" + Text.t("ملخص المباراة", "MATCH SUMMARY") + "</bold>  <gray>" + Text.clock(elapsed));
        if (winner != null) {
            lines.add("<yellow>👑 <white>" + winner.names() + " <gray>(" + winner.kills() + " " + Text.t("قتلات", "kills") + ")");
        }
        String[] medals = {"<gold>①", "<gray>②", "<#cd7f32>③"};
        for (int i = 0; i < top.size(); i++) {
            Participant p = top.get(i);
            lines.add(medals[i] + " <white>" + p.name + " <dark_gray>— <red>" + p.kills + " ⚔");
            ranking.append("\n").append(i + 1).append(". ").append(p.name.replace("_", "\\_")).append(" — ").append(p.kills).append(" ⚔");
        }
        lines.add("<dark_gray><st>                                        </st>");
        audience().forEach(p -> lines.forEach(l -> p.sendMessage(Text.mm(l))));
        String description = plugin.settings()
                .discordText("finish.description", Text.t("**الفائز:** {winner}\n**المدة:** {duration}{top}",
                        "**Winner:** {winner}\n**Duration:** {duration}{top}"))
                .replace("{winner}", winner == null ? "—" : winner.names().replace("_", "\\_"))
                .replace("{duration}", Text.clock(elapsed))
                .replace("{top}", ranking.toString());
        plugin.webhook().send(plugin.settings().discordText("finish.title", Text.t("👑 انتهى حدث UHC", "👑 UHC finished")),
                description, 0xFFD452);
    }

    private void fireworks() {
        for (Participant p : winner.members) {
            Player player = p.player();
            if (player == null || !p.alive) {
                continue;
            }
            player.getWorld().spawn(player.getLocation().add(0, 1, 0), Firework.class, fw -> {
                FireworkMeta meta = fw.getFireworkMeta();
                meta.addEffect(FireworkEffect.builder().with(FireworkEffect.Type.BALL_LARGE)
                        .withColor(Color.ORANGE, Color.YELLOW).withFade(Color.WHITE).trail(true).build());
                meta.setPower(1);
                fw.setFireworkMeta(meta);
            });
        }
    }

    // ───────────────────────── spectate / end ─────────────────────────

    /** Server shutdown: give everyone their things back now; the world is deleted on next start. */
    void shutdown() {
        run++;
        phase = Phase.IDLE;
        for (Player p : Bukkit.getOnlinePlayers()) {
            plugin.hud().clear(p);
            if (plugin.snapshots().has(p.getUniqueId())) {
                p.setInvulnerable(false);
                plugin.snapshots().restore(p);
            }
        }
    }

    boolean spectate(Player p) {
        if (phase == Phase.IDLE || phase == Phase.LOBBY || isFighting(p.getUniqueId())) {
            return false;
        }
        if (plugin.worlds().world() == null || !plugin.snapshots().save(p)) {
            return false;
        }
        spectators.add(p.getUniqueId());
        p.leaveVehicle();
        p.setGameMode(GameMode.SPECTATOR);
        p.teleport(plugin.worlds().center());
        return true;
    }

    /** Takes a spectator or eliminated player back to where they came from. */
    boolean leaveSpectating(Player p) {
        Participant part = participants.get(p.getUniqueId());
        if (part != null && part.alive) {
            return false;
        }
        if (!plugin.snapshots().has(p.getUniqueId())) {
            return false;
        }
        spectators.remove(p.getUniqueId());
        plugin.hud().clear(p);
        plugin.snapshots().restore(p);
        return true;
    }

    /** Aborts or closes the event and returns everyone to their previous state. */
    void stop() {
        if (phase == Phase.IDLE) {
            plugin.worlds().discard();
            return;
        }
        broadcast(Text.t("<red>تم إنهاء الحدث", "<red>The event was ended"));
        finish();
    }

    private void finish() {
        run++;
        phase = Phase.IDLE;
        for (Player p : Bukkit.getOnlinePlayers()) {
            plugin.hud().clear(p);
            if (plugin.snapshots().has(p.getUniqueId())) {
                p.setInvulnerable(false);
                plugin.snapshots().restore(p);
            }
        }
        participants.clear();
        teams.clear();
        spectators.clear();
        invites.clear();
        winner = null;
        nextTeam = 1;
        elapsed = 0;
        glowing = false;
        plugin.worlds().discard();
    }
}
