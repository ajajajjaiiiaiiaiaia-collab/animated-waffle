package com.starkmc.moderation.commands;

import com.starkmc.moderation.ModerationPlugin;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

/** /wipe <player>: clears the whole inventory, the ender chest and the /pv vault (and any extra plugin through config commands). */
public class WipeCommand implements CommandExecutor, TabCompleter, Listener {
   private static final String PERM = "starkmod.wipe";
   private final ModerationPlugin plugin;
   private final MiniMessage mm = MiniMessage.miniMessage();
   private final File pendingFile;

   public WipeCommand(ModerationPlugin plugin) {
      this.plugin = plugin;
      this.pendingFile = new File(plugin.getDataFolder(), "pending-wipes.yml");
      var cfg = plugin.getConfig();
      cfg.addDefault("wipe.starkvault", true);
      cfg.addDefault("wipe.variableenderchests", true);
      cfg.addDefault("wipe.extra-commands", new ArrayList<String>());
      cfg.addDefault("wipe.messages.usage", "<red>Usage: /wipe <player>");
      cfg.addDefault("wipe.messages.no-permission", "<red>You don't have permission.");
      cfg.addDefault("wipe.messages.never-joined", "<red>That player has never joined this server.");
      cfg.addDefault("wipe.messages.done", "<green>✔ Wiped <white><player></white>: inventory, ender chest and vault.");
      cfg.addDefault("wipe.messages.queued", "<yellow>⏳ <white><player></white> is offline. The wipe runs the moment they join. The vault was cleared now.");
      cfg.addDefault("wipe.messages.applied-log", "Pending wipe applied to <player>");
   }

   private void send(CommandSender to, String key, String player) {
      String raw = this.plugin.getConfig().getString("wipe.messages." + key, "");
      if (!raw.isEmpty()) {
         to.sendMessage(this.mm.deserialize(raw.replace("<player>", MiniMessage.miniMessage().escapeTags(player))));
      }
   }

   public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
      if (!sender.hasPermission(PERM)) {
         this.send(sender, "no-permission", "");
         return true;
      }

      if (args.length < 1) {
         this.send(sender, "usage", "");
         return true;
      }

      Player online = Bukkit.getPlayerExact(args[0]);
      String name;
      UUID uuid;

      if (online != null) {
         name = online.getName();
         uuid = online.getUniqueId();
      } else {
         OfflinePlayer off = Bukkit.getOfflinePlayer(args[0]);

         if (!off.hasPlayedBefore()) {
            this.send(sender, "never-joined", args[0]);
            return true;
         }

         name = off.getName() == null ? args[0] : off.getName();
         uuid = off.getUniqueId();
      }

      this.runExternal(name);

      if (online != null) {
         wipePlayer(online);
         this.plugin.getLogger().info("[Wipe] " + sender.getName() + " wiped " + name);
         this.send(sender, "done", name);
      } else {
         this.addPending(uuid, name);
         this.plugin.getLogger().info("[Wipe] " + sender.getName() + " queued a wipe for offline " + name);
         this.send(sender, "queued", name);
      }

      return true;
   }

   /** Plugin storage that lives outside the player: the /pv vault and any extra command from the config. */
   private void runExternal(String name) {
      if (this.plugin.getConfig().getBoolean("wipe.starkvault", true) && Bukkit.getPluginManager().isPluginEnabled("StarkVault")) {
         Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "pvwipe " + name);
      }

      if (this.plugin.getConfig().getBoolean("wipe.variableenderchests", true) && Bukkit.getCommandMap().getCommand("clearechest") != null) {
         Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "clearechest " + name);
      }

      for (String cmd : this.plugin.getConfig().getStringList("wipe.extra-commands")) {
         String ready = cmd.replace("%player%", name);
         this.plugin.getLogger().info("[Wipe] running: " + ready);
         Bukkit.dispatchCommand(Bukkit.getConsoleSender(), ready);
      }
   }

   private static void wipePlayer(Player p) {
      p.closeInventory();
      p.setItemOnCursor(null);
      p.getInventory().clear();
      p.getEnderChest().clear();
      p.updateInventory();
   }

   private synchronized void addPending(UUID uuid, String name) {
      YamlConfiguration y = YamlConfiguration.loadConfiguration(this.pendingFile);
      y.set(uuid.toString(), name);
      this.savePending(y);
   }

   private void savePending(YamlConfiguration y) {
      try {
         y.save(this.pendingFile);
      } catch (IOException e) {
         this.plugin.getLogger().warning("[Wipe] could not save pending-wipes.yml: " + e.getMessage());
      }
   }

   @EventHandler(priority = EventPriority.MONITOR)
   public void onJoin(PlayerJoinEvent event) {
      Player p = event.getPlayer();
      YamlConfiguration y = YamlConfiguration.loadConfiguration(this.pendingFile);

      if (!y.contains(p.getUniqueId().toString())) {
         return;
      }

      // Later than other plugins that load their own player data on join.
      Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
         if (!p.isOnline()) {
            return;
         }

         synchronized (this) {
            YamlConfiguration again = YamlConfiguration.loadConfiguration(this.pendingFile);
            if (!again.contains(p.getUniqueId().toString())) {
               return;
            }
            again.set(p.getUniqueId().toString(), null);
            this.savePending(again);
         }

         this.runExternal(p.getName());
         wipePlayer(p);
         this.plugin.getLogger().info("[Wipe] " + this.plugin.getConfig().getString("wipe.messages.applied-log", "Pending wipe applied to <player>").replace("<player>", p.getName()));
      }, 20L);
   }

   public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
      List<String> out = new ArrayList<>();

      if (args.length == 1 && sender.hasPermission(PERM)) {
         String start = args[0].toLowerCase(Locale.ROOT);

         for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getName().toLowerCase(Locale.ROOT).startsWith(start)) {
               out.add(p.getName());
            }
         }
      }

      return out;
   }
}
