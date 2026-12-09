package xyz.stark.uhc;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

final class Stats {
    record Row(UUID id, String name, int wins, int kills, int deaths, int games) {
    }

    private static final Set<String> COLUMNS = Set.of("wins", "kills", "deaths", "games");

    private final StarkUHC plugin;
    private final Database db;

    Stats(StarkUHC plugin, Database db) {
        this.plugin = plugin;
        this.db = db;
    }

    void add(Participant p, String column, int amount) {
        if (!COLUMNS.contains(column)) {
            throw new IllegalArgumentException(column);
        }
        try {
            db.update("INSERT INTO stats (uuid, name, " + column + ") VALUES (?, ?, ?) ON CONFLICT(uuid) DO UPDATE SET name = excluded.name, "
                    + column + " = " + column + " + excluded." + column, p.id.toString(), p.name, amount);
        } catch (SQLException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not save stats of " + p.name, e);
        }
    }

    private static Row read(ResultSet r) throws SQLException {
        return new Row(UUID.fromString(r.getString("uuid")), r.getString("name"), r.getInt("wins"), r.getInt("kills"),
                r.getInt("deaths"), r.getInt("games"));
    }

    Row row(UUID id, String fallbackName) {
        try {
            List<Row> rows = db.query("SELECT * FROM stats WHERE uuid = ?", Stats::read, id.toString());
            if (!rows.isEmpty()) {
                return rows.get(0);
            }
        } catch (SQLException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not read stats", e);
        }
        return new Row(id, fallbackName, 0, 0, 0, 0);
    }

    List<Row> top(int limit) {
        try {
            return db.query("SELECT * FROM stats ORDER BY wins DESC, kills DESC LIMIT ?", Stats::read, limit);
        } catch (SQLException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not read stats", e);
            return List.of();
        }
    }
}
