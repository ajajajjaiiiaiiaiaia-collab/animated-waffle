package xyz.stark.uhc;

import java.io.File;
import java.io.IOException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/** The embedded SQLite database (data/uhc.db). Paper already ships the driver. Main thread only. */
final class Database implements AutoCloseable {
    private final Connection connection;

    Database(File dataFolder) throws SQLException, IOException {
        File dir = new File(dataFolder, "data");
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("Cannot create " + dir);
        }
        try {
            Class.forName("org.sqlite.JDBC");
        } catch (ClassNotFoundException e) {
            throw new SQLException("SQLite driver is missing", e);
        }
        connection = DriverManager.getConnection("jdbc:sqlite:" + new File(dir, "uhc.db").getAbsolutePath());
        try (Statement s = connection.createStatement()) {
            s.execute("CREATE TABLE IF NOT EXISTS stats (uuid TEXT PRIMARY KEY, name TEXT NOT NULL,"
                    + " wins INTEGER NOT NULL DEFAULT 0, kills INTEGER NOT NULL DEFAULT 0,"
                    + " deaths INTEGER NOT NULL DEFAULT 0, games INTEGER NOT NULL DEFAULT 0)");
            s.execute("CREATE TABLE IF NOT EXISTS snapshots (uuid TEXT PRIMARY KEY, data TEXT NOT NULL)");
            s.execute("CREATE TABLE IF NOT EXISTS kv (key TEXT PRIMARY KEY, value TEXT NOT NULL)");
        }
    }

    void update(String sql, Object... args) throws SQLException {
        try (PreparedStatement s = prepare(sql, args)) {
            s.executeUpdate();
        }
    }

    interface Row<T> {
        T read(ResultSet r) throws SQLException;
    }

    <T> List<T> query(String sql, Row<T> row, Object... args) throws SQLException {
        try (PreparedStatement s = prepare(sql, args); ResultSet r = s.executeQuery()) {
            List<T> out = new ArrayList<>();
            while (r.next()) {
                out.add(row.read(r));
            }
            return out;
        }
    }

    private PreparedStatement prepare(String sql, Object... args) throws SQLException {
        PreparedStatement s = connection.prepareStatement(sql);
        for (int i = 0; i < args.length; i++) {
            s.setObject(i + 1, args[i]);
        }
        return s;
    }

    /** Small key/value entries: the spawn point and the event worlds still on disk. */
    String value(String key) {
        try {
            List<String> found = query("SELECT value FROM kv WHERE key = ?", r -> r.getString(1), key);
            return found.isEmpty() ? null : found.get(0);
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    void setValue(String key, String value) {
        try {
            if (value == null) {
                update("DELETE FROM kv WHERE key = ?", key);
            } else {
                update("INSERT OR REPLACE INTO kv (key, value) VALUES (?, ?)", key, value);
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public void close() {
        try {
            connection.close();
        } catch (SQLException ignored) {
            // nothing useful to do during shutdown
        }
    }
}
