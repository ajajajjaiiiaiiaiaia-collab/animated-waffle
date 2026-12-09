package xyz.stark.uhc;

import io.papermc.paper.scoreboard.numbers.NumberFormat;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Score;
import org.bukkit.scoreboard.Scoreboard;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Sidebar, event timer, tab list and name health for everyone in the event. */
final class Hud {
    private static final class View {
        Scoreboard board;
        Objective sidebar;
        BossBar bar;
        int lines;
    }

    private final StarkUHC plugin;
    private final Map<UUID, View> views = new HashMap<>();
    /** Dead players and spectators; read from the async chat thread. */
    final Set<UUID> deadChat = ConcurrentHashMap.newKeySet();
    private float phase;

    Hud(StarkUHC plugin) {
        this.plugin = plugin;
    }

    void tick() {
        Game game = plugin.game();
        Set<UUID> dead = new HashSet<>();
        if (game.phase().running()) {
            dead.addAll(game.spectators);
            game.participants.values().stream().filter(p -> !p.alive && plugin.snapshots().has(p.id)).forEach(p -> dead.add(p.id));
        }
        deadChat.retainAll(dead);
        deadChat.addAll(dead);

        if (plugin.worlds().pregenerating()) {
            Component progress = Text.mm("<gold>" + Text.t("تجهيز العالم", "Generating world") + " <white>"
                    + plugin.worlds().pregenPercent() + "%");
            Bukkit.getOnlinePlayers().stream().filter(StarkUHC::isHost).forEach(p -> p.sendActionBar(progress));
        }
        if (game.phase() == Game.Phase.IDLE) {
            return;
        }
        game.audience().forEach(this::update);
    }

    /** Moving shine across the sidebar title and boss bar. */
    void animate() {
        if (views.isEmpty()) {
            return;
        }
        phase += 0.1f;
        if (phase > 1f) {
            phase -= 2f;
        }
        Component title = Text.mm("<bold><gradient:#ffd452:#ff7a18:#fff1a8:#ff7a18:" + phase + ">✦ "
                + plugin.settings().serverName() + " UHC ✦");
        views.values().forEach(v -> v.sidebar.displayName(title));
    }

    private View create(Player p) {
        View v = new View();
        v.board = Bukkit.getScoreboardManager().getNewScoreboard();
        v.sidebar = v.board.registerNewObjective("uhc", Criteria.DUMMY, Text.mm("<gold><bold>UHC"));
        v.sidebar.setDisplaySlot(DisplaySlot.SIDEBAR);
        v.sidebar.numberFormat(NumberFormat.blank());
        Objective tab = v.board.registerNewObjective("hp_tab", Criteria.DUMMY, Text.mm("<red>❤"));
        tab.setDisplaySlot(DisplaySlot.PLAYER_LIST);
        Objective name = v.board.registerNewObjective("hp_name", Criteria.DUMMY, Text.mm("<red>❤"));
        name.setDisplaySlot(DisplaySlot.BELOW_NAME);
        v.board.registerNewTeam("ally").color(NamedTextColor.GREEN);
        v.board.registerNewTeam("enemy").color(NamedTextColor.WHITE);
        v.bar = BossBar.bossBar(Component.empty(), 1f, BossBar.Color.YELLOW, BossBar.Overlay.PROGRESS);
        p.setScoreboard(v.board);
        return v;
    }

    private void update(Player p) {
        Game game = plugin.game();
        View v = views.computeIfAbsent(p.getUniqueId(), id -> create(p));
        Participant me = game.participant(p.getUniqueId());

        List<String> lines = new ArrayList<>();
        lines.add("<dark_gray><st>                          </st>");
        lines.add("<gold>▎<gray>" + Text.t("المرحلة: ", "Phase: ") + "<white>" + game.phase().label());
        if (game.phase() == Game.Phase.LOBBY) {
            lines.add("<gold>▎<gray>" + Text.t("المسجلون: ", "Players: ") + "<green>" + game.participants.size()
                    + "<dark_gray>/" + plugin.settings().get(Settings.Num.MIN_PLAYERS) + "+");
            int size = plugin.settings().get(Settings.Num.TEAM_SIZE);
            lines.add("<gold>▎<gray>" + Text.t("النمط: ", "Mode: ") + "<white>" + (size == 1 ? Text.t("فردي", "Solo") : "To" + size));
            lines.add("");
            for (Scenario s : plugin.settings().scenarios.stream().limit(5).toList()) {
                lines.add(" <yellow>• <white>" + s.title);
            }
        } else {
            lines.add("<gold>▎<gray>" + Text.t("الوقت: ", "Time: ") + "<white>" + Text.clock(game.elapsed()));
            lines.add("");
            lines.add("<gold>▎<gray>" + Text.t("الأحياء: ", "Alive: ") + "<green>" + game.aliveCount()
                    + (game.teams.stream().anyMatch(t -> t.members.size() > 1)
                    ? " <dark_gray>(" + game.aliveTeams() + " " + Text.t("فرق", "teams") + ")" : ""));
            if (me != null) {
                lines.add("<gold>▎<gray>" + Text.t("قتلاتك: ", "Kills: ") + "<red>" + me.kills);
            }
            if (plugin.worlds().world() != null) {
                int half = (int) (plugin.worlds().world().getWorldBorder().getSize() / 2);
                lines.add("<gold>▎<gray>" + Text.t("الحدود: ", "Border: ") + "<aqua>±" + half);
            }
        }
        lines.add("<dark_gray><st>                          </st> ");
        lines.add("<gradient:#ffd452:#ff7a18>" + plugin.settings().footer());
        render(v, lines);
        updateTimer(p, v);
        updateHealth(v);

        var ally = v.board.getTeam("ally");
        var enemy = v.board.getTeam("enemy");
        for (Participant other : game.participants.values()) {
            boolean friend = me != null && me.team != null && other.team == me.team;
            var team = friend ? ally : enemy;
            if (team != null && !team.hasEntry(other.name)) {
                team.addEntry(other.name);
            }
        }
        if (me != null) {
            String tag = me.team != null && me.team.members.size() > 1 ? "<gold>[#" + me.team.number + "] " : "";
            String color = me.alive ? "<white>" : "<dark_gray><st>";
            p.playerListName(Text.mm(tag + color + me.name));
        }
        p.sendPlayerListHeaderAndFooter(
                Text.mm("\n<bold><gradient:#ffd452:#ff7a18>" + plugin.settings().serverName() + " UHC</gradient></bold>\n"),
                Text.mm("\n<gray>" + game.phase().label() + "\n<gradient:#ffd452:#ff7a18>" + plugin.settings().footer() + "\n"));
    }

    /** Hearts under names and in the tab list, golden hearts included. */
    private void updateHealth(View v) {
        Objective tab = v.board.getObjective("hp_tab");
        Objective name = v.board.getObjective("hp_name");
        for (Participant other : plugin.game().participants.values()) {
            Player player = other.player();
            if (player == null || tab == null || name == null) {
                continue;
            }
            int health = (int) Math.ceil(player.getHealth() + player.getAbsorptionAmount());
            tab.getScore(other.name).setScore(health);
            name.getScore(other.name).setScore(health);
        }
    }

    private void render(View v, List<String> lines) {
        int count = Math.min(15, lines.size());
        for (int i = 0; i < count; i++) {
            Score score = v.sidebar.getScore("line" + i);
            score.setScore(count - i);
            score.customName(Text.mm(lines.get(i)));
        }
        for (int i = count; i < v.lines; i++) {
            v.board.resetScores("line" + i);
        }
        v.lines = count;
    }

    private void updateTimer(Player p, View v) {
        Game game = plugin.game();
        String text;
        float progress = 1f;
        BossBar.Color color = BossBar.Color.YELLOW;
        if (game.phase() == Game.Phase.LOBBY) {
            text = "<yellow>" + Text.t("بانتظار المضيف لبدء اللعبة", "Waiting for the host to start");
        } else if (game.phase() == Game.Phase.STARTING) {
            text = "<yellow>" + Text.t("تبدأ بعد ", "Starting in ") + "<white>" + game.countdown() + "s";
        } else if (game.phase() == Game.Phase.ENDING) {
            text = "<gold>👑 " + Text.t("انتهى الحدث", "Event over");
        } else if (game.nextEventIn() >= 0) {
            text = "<white>" + game.nextEventName() + " <dark_gray>» <yellow>" + Text.clock(game.nextEventIn());
            progress = game.nextEventProgress();
            color = game.pvpAllowed() ? BossBar.Color.RED : BossBar.Color.GREEN;
        } else {
            text = "<red>⚔ " + Text.t("قاتل حتى النهاية", "Fight to the end");
            color = BossBar.Color.RED;
        }
        v.bar.name(Text.mm(text));
        v.bar.progress(progress);
        v.bar.color(color);

        // actionbar (above the hotbar), bossbar (top of the screen) or both
        String where = plugin.getConfig().getString("timer-position", "actionbar").toLowerCase(Locale.ROOT);
        if (where.equals("bossbar") || where.equals("both")) {
            p.showBossBar(v.bar);
        } else {
            p.hideBossBar(v.bar);
        }
        if (!where.equals("bossbar")) {
            String gauge = "";
            if (game.phase().running() && game.nextEventIn() >= 0) {
                int filled = Math.max(0, Math.min(10, Math.round(progress * 10)));
                String tint = color == BossBar.Color.RED ? "<red>" : "<green>";
                gauge = "  " + tint + "■".repeat(filled) + "<dark_gray>" + "■".repeat(10 - filled);
            }
            p.sendActionBar(Text.mm(text + gauge));
        }
    }

    void clear(Player p) {
        deadChat.remove(p.getUniqueId());
        View v = views.remove(p.getUniqueId());
        if (v == null) {
            return;
        }
        p.hideBossBar(v.bar);
        p.sendActionBar(Component.empty());
        p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
        p.playerListName(null);
        p.sendPlayerListHeaderAndFooter(Component.empty(), Component.empty());
    }
}
