package net.godlycow.org.vaultleaderboards.database;

import org.bukkit.configuration.Configuration;

public record DatabaseConfig(boolean enabled, String url, String username, String password, String tablePrefix) {
    private static final int SOCKET_TIMEOUT_MILLIS = 30_000;

    public static DatabaseConfig from(Configuration config) {
        boolean ssl = config.getBoolean("database.ssl");
        // MySQL 8 logins need public key retrieval when SSL is off.
        String url = "jdbc:mysql://%s:%d/%s?useSSL=%b&allowPublicKeyRetrieval=%b&connectTimeout=%d&socketTimeout=%d&rewriteBatchedStatements=true"
                .formatted(config.getString("database.host"), config.getInt("database.port"),
                        config.getString("database.database"), ssl, !ssl,
                        config.getLong("database.connection-timeout"), SOCKET_TIMEOUT_MILLIS);
        return new DatabaseConfig(config.getBoolean("database.enabled"), url,
                config.getString("database.username"), config.getString("database.password"),
                config.getString("database.table-prefix"));
    }
}
