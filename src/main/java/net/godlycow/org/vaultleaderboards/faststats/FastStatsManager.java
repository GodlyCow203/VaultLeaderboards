package net.godlycow.org.vaultleaderboards.faststats;

import dev.faststats.bukkit.BukkitMetrics;
import dev.faststats.core.Metrics;
import org.bukkit.plugin.java.JavaPlugin;

public class FastStatsManager {
    private Metrics metrics;

    public void init(JavaPlugin plugin) {
        metrics = BukkitMetrics.factory().token("1d0d09238405e246aaf7a371455a9644").create(plugin);
        metrics.ready();
    }

    public void shutdown() {
        if (metrics != null) {
            metrics.shutdown();
            metrics = null;
        }
    }
}
