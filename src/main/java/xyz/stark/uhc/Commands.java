package xyz.stark.uhc;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

final class Commands implements TabExecutor {
    private static final List<String> PLAYER = List.of("join", "leave", "spec", "tp", "scenarios", "top", "stats", "spawn");
    private static final List<String> HOST = List.of("panel", "open", "start", "skip", "stop", "world", "pregen", "status", "reload", "setspawn", "delspawn");

    private final StarkUHC plugin;

    Commands(StarkUHC plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String name = command.getName().toLowerCase(Locale.ROOT);
        if (name.equals("uhc")) {
            uhc(sender, args);
            return true;
        }
        if (!(sender instanceof Player p)) {
            Text.send(sender, "Players only.");
            return true;
        }
        switch (name) {
            case "team" -> team(p, args);
            case "tc" -> teamChat(p, String.join(" ", args));
            case "sc" -> {
                Location l = p.getLocation();
                teamChat(p, "📍 X " + l.getBlockX() + "  Y " + l.getBlockY() + "  Z " + l.getBlockZ());
            }
            case "bp" -> backpack(p);
            default -> {
                return false;
            }
        }
        return true;
    }

    private void uhc(CommandSender sender, String[] args) {
        Game game = plugin.game();
        Player p = sender instanceof Player player ? player : null;
        if (args.length == 0) {
            if (p != null) {
                plugin.menus().main(p);
            } else {
                Text.send(sender, "/uhc " + String.join("|", HOST));
            }
            return;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (HOST.contains(sub) && !sender.hasPermission("starkuhc.host")) {
            Text.send(sender, Text.t("<red>ليس لديك صلاحية", "<red>No permission"));
            return;
        }
        switch (sub) {
            case "open" -> {
                if (!game.open(p)) {
                    Text.send(sender, Text.t("<red>تعذر فتح التسجيل (يوجد حدث؟)", "<red>Could not open (event exists?)"));
                }
            }
            case "start" -> {
                String problem = game.start();
                if (problem != null) {
                    Text.send(sender, "<red>" + problem);
                }
            }
            case "skip" -> {
                if (!game.skip()) {
                    Text.send(sender, Text.t("<red>اللعبة لم تبدأ", "<red>Game is not running"));
                }
            }
            case "stop" -> {
                game.stop();
                Text.send(sender, Text.t("تم", "Done"));
            }
            case "world" -> {
                if (game.phase() != Game.Phase.IDLE && game.phase() != Game.Phase.LOBBY) {
                    Text.send(sender, Text.t("<red>اللعبة قائمة", "<red>Game is running"));
                } else {
                    Text.send(sender, plugin.worlds().create() != null
                            ? Text.t("<green>تم إنشاء العالم ", "<green>World created ") + plugin.worlds().world().getName()
                            : Text.t("<red>فشل إنشاء العالم", "<red>World creation failed"));
                }
            }
            case "pregen" -> {
                if (plugin.worlds().world() == null || game.phase().running()) {
                    Text.send(sender, Text.t("<red>أنشئ عالما أولا", "<red>Create a world first"));
                } else {
                    plugin.worlds().pregenerate(() -> Text.send(sender, Text.t("<green>العالم جاهز!", "<green>World is ready!")));
                    Text.send(sender, Text.t("بدأ تجهيز العالم", "Pre-generation started"));
                }
            }
            case "status" -> Text.send(sender, game.phase().label() + " <dark_gray>| <white>players " + game.participants.size()
                    + " alive " + game.aliveCount() + " time " + Text.clock(game.elapsed()) + " world "
                    + (plugin.worlds().world() == null ? "-" : plugin.worlds().world().getName())
                    + (plugin.worlds().pregenerating() ? " pregen " + plugin.worlds().pregenPercent() + "%" : ""));
            case "reload" -> {
                plugin.reloadAll();
                Text.send(sender, Text.t("<green>تمت إعادة التحميل", "<green>Reloaded"));
            }
            case "setspawn" -> {
                if (p == null) {
                    Text.send(sender, "Players only.");
                } else {
                    setSpawn(p);
                }
            }
            case "delspawn" -> {
                plugin.settings().setSpawn(null);
                Text.send(sender, Text.t("<yellow>تم حذف السبون", "<yellow>Spawn removed"));
            }
            case "spawn" -> {
                if (p == null) {
                    return;
                }
                Location spawn = plugin.settings().spawn();
                if (spawn == null) {
                    Text.send(p, Text.t("<red>لم يتم تحديد السبون", "<red>No spawn is set"));
                } else if (game.isFighting(p.getUniqueId()) || plugin.snapshots().has(p.getUniqueId())) {
                    // the event inventory must never leave the event world
                    Text.send(p, Text.t("<red>لا يمكنك أثناء الحدث. للمشاهدين: /uhc leave",
                            "<red>Not during the event. Spectators: /uhc leave"));
                } else {
                    p.teleport(spawn);
                }
            }
            case "panel" -> {
                if (p != null) {
                    plugin.menus().host(p);
                }
            }
            case "join" -> {
                if (p != null && p.hasPermission("starkuhc.play") && !game.join(p)) {
                    Text.send(p, Text.t("<red>التسجيل مغلق أو أنت مسجل", "<red>Lobby closed or already joined"));
                }
            }
            case "leave" -> {
                if (p == null) {
                    return;
                }
                if (game.phase() == Game.Phase.LOBBY) {
                    game.leaveLobby(p.getUniqueId());
                } else if (!game.leaveSpectating(p)) {
                    Text.send(p, Text.t("<red>لا يمكنك الخروج الآن", "<red>You cannot leave right now"));
                }
            }
            case "spec" -> {
                if (p != null && !game.spectate(p)) {
                    Text.send(p, Text.t("<red>لا توجد لعبة لمشاهدتها", "<red>Nothing to spectate"));
                }
            }
            case "tp" -> {
                if (p != null) {
                    plugin.menus().spectate(p);
                }
            }
            case "scenarios" -> {
                if (p != null) {
                    plugin.menus().scenarios(p, false);
                }
            }
            case "stats" -> {
                if (p != null) {
                    Stats.Row r = plugin.stats().row(p.getUniqueId(), p.getName());
                    Text.send(p, Text.t("انتصارات ", "Wins ") + "<gold>" + r.wins() + " <gray>" + Text.t("قتلات ", "Kills ")
                            + "<red>" + r.kills() + " <gray>" + Text.t("وفيات ", "Deaths ") + "<white>" + r.deaths()
                            + " <gray>" + Text.t("مباريات ", "Games ") + "<white>" + r.games());
                }
            }
            case "top" -> {
                int i = 1;
                for (Stats.Row r : plugin.stats().top(10)) {
                    Text.send(sender, "<gold>#" + i++ + " <white>" + Text.escape(r.name()) + " <dark_gray>— <yellow>" + r.wins()
                            + " 👑 <red>" + r.kills() + " ⚔");
                }
            }
            default -> Text.send(sender, "/uhc " + String.join("|", PLAYER));
        }
    }

    void setSpawn(Player p) {
        if (plugin.worlds().isEventWorld(p.getWorld())) {
            Text.send(p, Text.t("<red>لا يمكن وضع السبون في عالم الحدث", "<red>The spawn cannot be in the event world"));
            return;
        }
        plugin.settings().setSpawn(p.getLocation());
        Text.send(p, Text.t("<green>تم تحديد السبون هنا", "<green>Spawn set here"));
    }

    private void team(Player p, String[] args) {
        Game game = plugin.game();
        Participant me = game.participant(p.getUniqueId());
        String sub = args.length > 0 ? args[0].toLowerCase(Locale.ROOT) : "info";
        if (sub.equals("info")) {
            Text.send(p, me == null || me.team == null ? Text.t("لست في فريق. /team invite <اسم>", "No team. /team invite <name>")
                    : "<gold>#" + me.team.number + " <white>" + me.team.names());
            return;
        }
        int size = plugin.settings().get(Settings.Num.TEAM_SIZE);
        if (game.phase() != Game.Phase.LOBBY || me == null || size < 2) {
            Text.send(p, Text.t("<red>الفرق تتكون أثناء التسجيل فقط، بعد /uhc join وفي نمط الفرق",
                    "<red>Teams are formed in the lobby of a team game, after /uhc join"));
            return;
        }
        if (sub.equals("leave")) {
            game.leaveTeam(me);
            Text.send(p, Text.t("خرجت من الفريق", "You left the team"));
            return;
        }
        Player target = args.length > 1 ? Bukkit.getPlayerExact(args[1]) : null;
        Participant other = target == null ? null : game.participant(target.getUniqueId());
        if (other == null || target == p) {
            Text.send(p, Text.t("<red>هذا اللاعب غير مسجل", "<red>That player has not joined"));
            return;
        }
        if (sub.equals("invite")) {
            game.invites.computeIfAbsent(target.getUniqueId(), k -> new HashSet<>()).add(p.getUniqueId());
            Text.send(p, Text.t("تم إرسال الدعوة إلى ", "Invite sent to ") + "<white>" + target.getName());
            Text.send(target, "<white>" + p.getName() + " <gray>" + Text.t("دعاك لفريقه ", "invited you ")
                    + "<click:run_command:'/team accept " + p.getName() + "'><green><bold>" + Text.t("[ قبول ]", "[ ACCEPT ]"));
        } else if (sub.equals("accept")) {
            Set<?> from = game.invites.get(p.getUniqueId());
            if (from == null || !from.remove(target.getUniqueId())) {
                Text.send(p, Text.t("<red>لا توجد دعوة منه", "<red>No invite from them"));
                return;
            }
            if (other.team != null && other.team.members.size() >= size) {
                Text.send(p, Text.t("<red>الفريق ممتلئ", "<red>That team is full"));
                return;
            }
            game.leaveTeam(me);
            if (other.team == null) {
                game.newTeam().add(other);
            }
            other.team.add(me);
            for (Participant m : other.team.members) {
                if (m.player() != null) {
                    Text.send(m.player(), "<green>" + p.getName() + " <gray>" + Text.t("انضم للفريق", "joined the team"));
                }
            }
        }
    }

    private void teamChat(Player p, String message) {
        Participant me = plugin.game().participant(p.getUniqueId());
        if (me == null || me.team == null || !me.alive || message.isBlank()) {
            Text.send(p, Text.t("<red>/tc <رسالة> داخل فريق وأنت حي", "<red>/tc <message> while alive in a team"));
            return;
        }
        for (Participant m : me.team.members) {
            Player other = m.player();
            if (other != null && m.alive) {
                other.sendMessage(Text.mm("<green>[TEAM] <white>" + p.getName() + "<gray>: <v>", message));
            }
        }
    }

    private void backpack(Player p) {
        Participant me = plugin.game().participant(p.getUniqueId());
        if (!plugin.settings().on(Scenario.BACKPACK) || me == null || me.team == null || !me.alive
                || !plugin.game().phase().running() || !plugin.worlds().isEventWorld(p.getWorld())) {
            Text.send(p, Text.t("<red>الحقيبة غير متاحة", "<red>Backpack unavailable"));
            return;
        }
        p.openInventory(me.team.backpack());
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> options = new ArrayList<>();
        if (command.getName().equalsIgnoreCase("uhc") && args.length == 1) {
            options.addAll(PLAYER);
            if (sender.hasPermission("starkuhc.host")) {
                options.addAll(HOST);
            }
        } else if (command.getName().equalsIgnoreCase("team")) {
            if (args.length == 1) {
                options.addAll(List.of("invite", "accept", "leave", "info"));
            } else {
                return null; // player names
            }
        }
        String typed = args.length == 0 ? "" : args[args.length - 1].toLowerCase(Locale.ROOT);
        return options.stream().filter(o -> o.startsWith(typed)).toList();
    }
}
