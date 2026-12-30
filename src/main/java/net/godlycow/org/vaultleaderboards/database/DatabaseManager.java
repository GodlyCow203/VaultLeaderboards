package net.godlycow.org.vaultleaderboards.database;

import net.godlycow.org.vaultleaderboards.LeaderboardSnapshot.Entry;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Blocking MySQL access over one connection, reopened when it drops. Never call this from the server thread.
 */
public class DatabaseManager {
    private static final int CHUNK = 500;
    private static final int NAME_LENGTH = 16;
    private static final BigDecimal MAX_BALANCE = new BigDecimal("999999999999999999.99");
    /** Longest month plus a day, so monthly boards always have their full history. */
    private static final long HISTORY_MILLIS = TimeUnit.DAYS.toMillis(32);
    private static final long CLEANUP_INTERVAL_NANOS = TimeUnit.HOURS.toNanos(1);

    private final DatabaseConfig config;
    private final String balances;
    private final String history;
    private Connection connection;
    private long lastCleanup = System.nanoTime() - CLEANUP_INTERVAL_NANOS;

    public DatabaseManager(DatabaseConfig config) throws SQLException {
        this.config = config;
        this.balances = config.tablePrefix() + "balances";
        this.history = config.tablePrefix() + "balance_history";
        try {
            Class.forName("com.mysql.cj.jdbc.Driver");
        } catch (ClassNotFoundException e) {
            throw new SQLException("This server does not include the MySQL driver", e);
        }
        try {
            createTables();
        } catch (SQLException e) {
            close();
            throw e;
        }
    }

    private Connection connection() throws SQLException {
        if (connection == null || !connection.isValid(3)) {
            close();
            connection = DriverManager.getConnection(config.url(), config.username(), config.password());
        }
        return connection;
    }

    public synchronized void close() {
        if (connection == null) return;
        try {
            connection.close();
        } catch (SQLException ignored) {
            // Already broken, nothing left to release.
        }
        connection = null;
    }

    public synchronized boolean isReachable() {
        try {
            connection();
            return true;
        } catch (SQLException e) {
            return false;
        }
    }

    private interface Work {
        void run(Connection conn) throws SQLException;
    }

    private void transaction(Work work) throws SQLException {
        Connection conn = connection();
        try {
            conn.setAutoCommit(false);
            work.run(conn);
            conn.commit();
            conn.setAutoCommit(true);
        } catch (SQLException | RuntimeException e) {
            close(); // Rolls back
            throw e;
        }
    }

    private void createTables() throws SQLException {
        try (Statement stmt = connection().createStatement()) {
            stmt.execute("""
                CREATE TABLE IF NOT EXISTS %s (
                    uuid VARCHAR(36) PRIMARY KEY,
                    player_name VARCHAR(16) NOT NULL,
                    balance DECIMAL(20, 2) NOT NULL DEFAULT 0.00,
                    last_seen BIGINT NOT NULL DEFAULT 0,
                    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                    INDEX idx_balance (balance DESC),
                    INDEX idx_last_seen (last_seen)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                """.formatted(balances));
            stmt.execute("""
                CREATE TABLE IF NOT EXISTS %s (
                    id INT AUTO_INCREMENT PRIMARY KEY,
                    uuid VARCHAR(36) NOT NULL,
                    old_balance DECIMAL(20, 2) NOT NULL,
                    new_balance DECIMAL(20, 2) NOT NULL,
                    change_amount DECIMAL(20, 2) NOT NULL,
                    timestamp BIGINT NOT NULL,
                    INDEX idx_uuid_timestamp (uuid, timestamp),
                    INDEX idx_timestamp (timestamp)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                """.formatted(history));
        }
    }

    /** Adds players the database has never seen, leaving existing rows alone. */
    public synchronized void insertMissing(Collection<Entry> entries) throws SQLException {
        if (!entries.isEmpty()) transaction(conn -> insert(conn, entries));
    }

    private void insert(Connection conn, Collection<Entry> entries) throws SQLException {
        String sql = "INSERT IGNORE INTO " + balances + " (uuid, player_name, balance, last_seen) VALUES (?, ?, ?, ?)";
        long now = System.currentTimeMillis();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            int batched = 0;
            for (Entry entry : entries) {
                ps.setString(1, entry.uuid().toString());
                ps.setString(2, columnName(entry.name()));
                ps.setBigDecimal(3, money(entry.balance()));
                ps.setLong(4, now);
                ps.addBatch();
                if (++batched % CHUNK == 0) ps.executeBatch();
            }
            ps.executeBatch();
        }
    }

    /** Stores current balances and records every change in the history table. */
    public synchronized void saveBalances(List<Entry> entries) throws SQLException {
        for (int i = 0; i < entries.size(); i += CHUNK) {
            List<Entry> chunk = entries.subList(i, Math.min(i + CHUNK, entries.size()));
            Map<UUID, Stored> stored = fetch(connection(), chunk);
            List<Entry> added = new ArrayList<>();
            List<Entry> changed = new ArrayList<>();
            for (Entry entry : chunk) {
                Stored old = stored.get(entry.uuid());
                if (old == null) added.add(entry);
                else if (!old.matches(entry)) changed.add(entry);
            }
            if (added.isEmpty() && changed.isEmpty()) continue;
            transaction(conn -> {
                insert(conn, added);
                update(conn, changed, stored);
            });
        }
    }

    private record Stored(String name, BigDecimal balance) {
        boolean matches(Entry entry) {
            return name.equals(columnName(entry.name())) && balance.compareTo(money(entry.balance())) == 0;
        }
    }

    private void update(Connection conn, List<Entry> entries, Map<UUID, Stored> stored) throws SQLException {
        // Matching on the old balance means two servers seeing the same change only record it once.
        String update = "UPDATE " + balances + " SET player_name = ?, balance = ?, last_seen = ? WHERE uuid = ? AND balance = ?";
        String record = "INSERT INTO " + history + " (uuid, old_balance, new_balance, change_amount, timestamp) VALUES (?, ?, ?, ?, ?)";
        long now = System.currentTimeMillis();
        try (PreparedStatement updatePs = conn.prepareStatement(update);
             PreparedStatement recordPs = conn.prepareStatement(record)) {
            for (Entry entry : entries) {
                BigDecimal old = stored.get(entry.uuid()).balance();
                BigDecimal balance = money(entry.balance());

                updatePs.setString(1, columnName(entry.name()));
                updatePs.setBigDecimal(2, balance);
                updatePs.setLong(3, now);
                updatePs.setString(4, entry.uuid().toString());
                updatePs.setBigDecimal(5, old);
                if (updatePs.executeUpdate() == 0 || old.compareTo(balance) == 0) continue;

                recordPs.setString(1, entry.uuid().toString());
                recordPs.setBigDecimal(2, old);
                recordPs.setBigDecimal(3, balance);
                recordPs.setBigDecimal(4, balance.subtract(old));
                recordPs.setLong(5, now);
                recordPs.executeUpdate();
            }
        }
    }

    private Map<UUID, Stored> fetch(Connection conn, List<Entry> entries) throws SQLException {
        String marks = String.join(",", Collections.nCopies(entries.size(), "?"));
        Map<UUID, Stored> result = new HashMap<>();
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT uuid, player_name, balance FROM " + balances + " WHERE uuid IN (" + marks + ")")) {
            for (int i = 0; i < entries.size(); i++) {
                ps.setString(i + 1, entries.get(i).uuid().toString());
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.put(UUID.fromString(rs.getString(1)), new Stored(rs.getString(2), rs.getBigDecimal(3)));
                }
            }
        }
        return result;
    }

    public synchronized List<Entry> loadBalances() throws SQLException {
        List<Entry> result = new ArrayList<>();
        try (Statement stmt = connection().createStatement();
             ResultSet rs = stmt.executeQuery("SELECT uuid, player_name, balance FROM " + balances)) {
            while (rs.next()) {
                result.add(new Entry(UUID.fromString(rs.getString(1)), rs.getString(2), rs.getDouble(3)));
            }
        }
        return result;
    }

    /** @return players by total money gained since the given time; the entry balance is the amount gained */
    public synchronized List<Entry> topEarners(long sinceMillis, int limit) throws SQLException {
        String sql = """
            SELECT h.uuid, b.player_name, SUM(h.change_amount) AS total_earned
            FROM %s h JOIN %s b ON h.uuid = b.uuid
            WHERE h.timestamp >= ? AND h.change_amount > 0
            GROUP BY h.uuid, b.player_name
            ORDER BY total_earned DESC LIMIT ?
            """.formatted(history, balances);
        List<Entry> result = new ArrayList<>();
        try (PreparedStatement ps = connection().prepareStatement(sql)) {
            ps.setLong(1, sinceMillis);
            ps.setInt(2, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new Entry(UUID.fromString(rs.getString(1)), rs.getString(2), rs.getDouble(3)));
                }
            }
        }
        return result;
    }

    public synchronized void cleanupHistory() throws SQLException {
        if (System.nanoTime() - lastCleanup < CLEANUP_INTERVAL_NANOS) return;
        try (PreparedStatement ps = connection().prepareStatement("DELETE FROM " + history + " WHERE timestamp < ?")) {
            ps.setLong(1, System.currentTimeMillis() - HISTORY_MILLIS);
            ps.executeUpdate();
        }
        lastCleanup = System.nanoTime();
    }

    private static BigDecimal money(double balance) {
        return BigDecimal.valueOf(balance).setScale(2, RoundingMode.HALF_UP).min(MAX_BALANCE).max(MAX_BALANCE.negate());
    }

    private static String columnName(String name) {
        return name.length() > NAME_LENGTH ? name.substring(0, NAME_LENGTH) : name;
    }
}
