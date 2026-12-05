package com.duel.managers;

import com.duel.DuelPlugin;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * يسحب قائمة المحظورين من StarkModeration (GET /banned) كل فترة،
 * ولكل لاعب جديد في القائمة يصفّر نقاطه وستاتسه ونقاط التير في براكتس (مرة واحدة لكل باند).
 */
public class BanSyncManager {

    private static final Pattern ARRAY = Pattern.compile("\"banned\"\\s*:\\s*\\[(.*?)]", Pattern.DOTALL);
    private static final Pattern ITEM = Pattern.compile("\"([^\"]+)\"");

    private final DuelPlugin plugin;
    private final File dataFile;
    private final Set<String> handled = new HashSet<>();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private BukkitTask task;

    public BanSyncManager(DuelPlugin plugin) {
        this.plugin = plugin;
        this.dataFile = new File(plugin.getDataFolder(), "ban_sync.yml");
        if (!plugin.getConfig().getBoolean("ban-sync.enabled", false)) return;

        String url = plugin.getConfig().getString("ban-sync.url", "");
        String token = plugin.getConfig().getString("ban-sync.token", "");
        if (url == null || url.isBlank() || token == null || token.isBlank() || token.equals("CHANGE_ME")) {
            plugin.getLogger().warning("[BanSync] enabled لكن ban-sync.url أو ban-sync.token فاضي، ما راح يشتغل.");
            return;
        }

        handled.addAll(YamlConfiguration.loadConfiguration(dataFile).getStringList("handled"));
        long period = Math.max(10, plugin.getConfig().getInt("ban-sync.interval-seconds", 60)) * 20L;
        task = plugin.getServer().getScheduler().runTaskTimerAsynchronously(plugin, this::poll, 100L, period);
        plugin.getLogger().info("[BanSync] شغال، يسحب من " + url + " كل " + (period / 20) + " ثانية.");
    }

    public void stop() {
        if (task != null) task.cancel();
    }

    private void poll() {
        try {
            String url = plugin.getConfig().getString("ban-sync.url", "");
            if (plugin.getConfig().getBoolean("ban-sync.permanent-only", false)) {
                url += (url.contains("?") ? "&" : "?") + "permanent=true";
            }
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(8))
                    .header("Authorization", "Bearer " + plugin.getConfig().getString("ban-sync.token", ""))
                    .GET().build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() != 200) {
                plugin.getLogger().warning("[BanSync] الـ API رجّع " + res.statusCode());
                return;
            }

            Matcher arr = ARRAY.matcher(res.body());
            if (!arr.find()) return;
            Set<String> banned = new HashSet<>();
            Matcher it = ITEM.matcher(arr.group(1));
            while (it.find()) banned.add(it.group(1).toLowerCase(Locale.ROOT));

            boolean changed = handled.retainAll(banned);
            for (String name : banned) {
                if (handled.contains(name)) continue;
                purge(name);
                handled.add(name);
                changed = true;
            }
            if (changed) save();
        } catch (IOException | InterruptedException e) {
            plugin.getLogger().log(Level.WARNING, "[BanSync] تعذر الاتصال بـ StarkModeration: " + e.getMessage());
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "[BanSync] خطأ", e);
        }
    }

    private void purge(String name) {
        boolean resetAll = plugin.getConfig().getBoolean("ban-sync.reset-all-stats", false);
        boolean resetTier = plugin.getConfig().getBoolean("ban-sync.reset-tier", true);
        List<UUID> uuids = new ArrayList<>();

        try (Connection conn = plugin.getDatabaseManager().getConnection()) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT uuid FROM stats WHERE lower(name) = ? UNION SELECT uuid FROM tier_profiles WHERE lower(name) = ?")) {
                ps.setString(1, name);
                ps.setString(2, name);
                ResultSet rs = ps.executeQuery();
                while (rs.next()) {
                    try { uuids.add(UUID.fromString(rs.getString(1))); } catch (IllegalArgumentException ignored) { }
                }
            }
            String statsSql = resetAll
                    ? "DELETE FROM stats WHERE lower(name) = ?"
                    : "UPDATE stats SET points = 0 WHERE lower(name) = ?";
            try (PreparedStatement ps = conn.prepareStatement(statsSql)) {
                ps.setString(1, name);
                ps.executeUpdate();
            }
            if (resetTier) {
                try (PreparedStatement ps = conn.prepareStatement("DELETE FROM tier_profiles WHERE lower(name) = ?")) {
                    ps.setString(1, name);
                    ps.executeUpdate();
                }
            }
        } catch (SQLException e) {
            plugin.getLogger().log(Level.SEVERE, "[BanSync] فشل تصفير " + name, e);
            return;
        }

        plugin.getServer().getScheduler().runTask(plugin, () -> {
            for (UUID id : uuids) {
                plugin.getStatsManager().invalidate(id);
                plugin.getTierManager().forget(id);
            }
        });
        plugin.getLogger().info("[BanSync] تم تصفير نقاط المحظور " + name + " (" + uuids.size() + " سجل).");
    }

    private void save() {
        YamlConfiguration y = new YamlConfiguration();
        y.set("handled", new ArrayList<>(handled));
        try { y.save(dataFile); } catch (IOException e) {
            plugin.getLogger().warning("[BanSync] ما قدرت أحفظ ban_sync.yml: " + e.getMessage());
        }
    }
}
