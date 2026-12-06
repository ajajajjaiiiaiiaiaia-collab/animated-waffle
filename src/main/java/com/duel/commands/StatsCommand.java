package com.duel.commands;

import com.duel.DuelPlugin;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/** /menu [player] — لوحة الإحصائيات ثلاثية الأبعاد (لك أو للاعب ثاني). */
public class StatsCommand implements CommandExecutor, TabCompleter {

    private final DuelPlugin plugin;

    public StatsCommand(DuelPlugin plugin) { this.plugin = plugin; }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!(sender instanceof Player p)) { sender.sendMessage("Players only."); return true; }
        plugin.getStatsPanelManager().toggle(p, args.length > 0 ? args[0] : null);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length != 1) return out;
        String pre = args[0].toLowerCase();
        for (Player pl : Bukkit.getOnlinePlayers()) {
            if (pl.getName().toLowerCase().startsWith(pre)) out.add(pl.getName());
        }
        return out;
    }
}
