package com.stark.combat;

import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class CombatCommand implements CommandExecutor, TabCompleter {

    private final StarkCombat plugin;

    public CombatCommand(StarkCombat plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        if (!s.hasPermission("starkcombat.admin")) {
            s.sendMessage(plugin.msg("no-permission"));
            return true;
        }
        if (a.length == 0) {
            s.sendMessage(plugin.msg("usage"));
            return true;
        }
        switch (a[0].toLowerCase(Locale.ROOT)) {
            case "reload" -> {
                plugin.reloadConfig();
                s.sendMessage(plugin.msg("reloaded"));
            }
            case "list" -> {
                List<String> list = plugin.getConfig().getStringList("blocked-commands");
                if (list.isEmpty()) {
                    s.sendMessage(plugin.msg("list-empty"));
                } else {
                    s.sendMessage(plugin.msg("list-header"));
                    for (String c : list) s.sendMessage(StarkCombat.color("&7- &e/" + c));
                }
            }
            case "add" -> {
                if (a.length < 2) { s.sendMessage(plugin.msg("usage")); return true; }
                String c = clean(a[1]);
                List<String> list = new ArrayList<>(plugin.getConfig().getStringList("blocked-commands"));
                if (list.stream().anyMatch(x -> x.equalsIgnoreCase(c))) {
                    s.sendMessage(plugin.msg("already-added", "%command%", c));
                    return true;
                }
                list.add(c);
                plugin.getConfig().set("blocked-commands", list);
                plugin.saveConfig();
                s.sendMessage(plugin.msg("added", "%command%", c));
            }
            case "remove" -> {
                if (a.length < 2) { s.sendMessage(plugin.msg("usage")); return true; }
                String c = clean(a[1]);
                List<String> list = new ArrayList<>(plugin.getConfig().getStringList("blocked-commands"));
                if (!list.removeIf(x -> x.equalsIgnoreCase(c))) {
                    s.sendMessage(plugin.msg("not-found", "%command%", c));
                    return true;
                }
                plugin.getConfig().set("blocked-commands", list);
                plugin.saveConfig();
                s.sendMessage(plugin.msg("removed", "%command%", c));
            }
            case "time" -> {
                if (a.length < 2) { s.sendMessage(plugin.msg("usage")); return true; }
                int t;
                try { t = Integer.parseInt(a[1]); } catch (NumberFormatException ex) { s.sendMessage(plugin.msg("usage")); return true; }
                t = Math.max(1, Math.min(600, t));
                plugin.getConfig().set("combat-time", t);
                plugin.saveConfig();
                s.sendMessage(plugin.msg("time-set", "%time%", String.valueOf(t)));
            }
            default -> s.sendMessage(plugin.msg("usage"));
        }
        return true;
    }

    private String clean(String c) {
        c = c.toLowerCase(Locale.ROOT);
        return c.startsWith("/") ? c.substring(1) : c;
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command cmd, String label, String[] a) {
        if (!s.hasPermission("starkcombat.admin")) return List.of();
        List<String> out = new ArrayList<>();
        if (a.length == 1) {
            for (String x : List.of("reload", "list", "add", "remove", "time")) {
                if (x.startsWith(a[0].toLowerCase(Locale.ROOT))) out.add(x);
            }
        } else if (a.length == 2 && a[0].equalsIgnoreCase("remove")) {
            for (String x : plugin.getConfig().getStringList("blocked-commands")) {
                if (x.toLowerCase(Locale.ROOT).startsWith(a[1].toLowerCase(Locale.ROOT))) out.add(x);
            }
        }
        return out;
    }
}
