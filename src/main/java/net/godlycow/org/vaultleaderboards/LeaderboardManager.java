package net.godlycow.org.vaultleaderboards;

import net.godlycow.org.vaultleaderboards.LeaderboardSnapshot.Entry;
import net.godlycow.org.vaultleaderboards.database.DatabaseConfig;
import net.godlycow.org.vaultleaderboards.database.DatabaseManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.sql.SQLException;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.logging.Level;

public class LeaderboardManager {
   private static final String DATABASE_REQUIRED = "<red>Time-based leaderboards require database</red>";
   private static final int MAX_DAYS = 30;
   private static final String[] UNITS = {"", "k", "M", "B", "T"};

   private final VaultLeaderboards plugin;
   private final Economy economy;
   private final MiniMessage mini = MiniMessage.miniMessage();
   /** Offline name lookups read player files from disk, so each one is done once. Empty means the player has no name. */
   private final Map<UUID, String> names = new ConcurrentHashMap<>();
   /** Top earners per board ("daily", "7d", ...). A board starts being refreshed the first time it is requested. */
   private final Map<String, List<Entry>> earners = new ConcurrentHashMap<>();

   private volatile LeaderboardSnapshot snapshot = new LeaderboardSnapshot(List.of());
   private volatile DatabaseManager database;
   private volatile boolean databaseWanted;
   private boolean seeded;
   private BukkitTask task;

   public LeaderboardManager(VaultLeaderboards plugin, Economy economy) {
      this.plugin = plugin;
      this.economy = economy;
   }

   /** Reads the config and starts refreshing. Call from the server thread. */
   public void start() {
      if (task != null) return;
      DatabaseConfig config = DatabaseConfig.from(plugin.getConfig());
      databaseWanted = config.enabled();
      boolean sync = databaseWanted && plugin.getConfig().getBoolean("database.sync.enabled", true);
      long seconds = Math.max(1L, sync
              ? plugin.getConfig().getLong("database.sync.interval-seconds", 30L)
              : plugin.getConfig().getLong("settings.refresh-interval", 60L));

      Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> connect(config));
      task = Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, this::refresh, 20L, seconds * 20L);
   }

   /** Stops refreshing. Waits for a refresh that is already running. */
   public synchronized void shutdown() {
      if (task != null) {
         task.cancel();
         task = null;
      }
      if (database != null) {
         save(Bukkit.getOnlinePlayers());
         database.close();
         database = null;
      }
      seeded = false;
      earners.clear();
   }

   private synchronized void connect(DatabaseConfig config) {
      if (!config.enabled() || task == null || database != null) return;
      try {
         database = new DatabaseManager(config);
         plugin.getLogger().info("Connected to MySQL. Cross-server leaderboards active.");
      } catch (SQLException | RuntimeException e) {
         plugin.getLogger().log(Level.SEVERE, "Could not connect to MySQL. Using local mode until /vl reload or a restart.", e);
      }
   }

   /** Rebuilds the leaderboard. Blocking, so never call this from the server thread. */
   public synchronized boolean refresh() {
      if (task == null) return false;
      try {
         if (database == null) {
            snapshot = new LeaderboardSnapshot(readAll(true));
            return true;
         }
         if (!seeded) {
            database.insertMissing(readAll(false));
            seeded = true;
         }
         database.saveBalances(read(Bukkit.getOnlinePlayers(), false));
         database.cleanupHistory();
         earners.keySet().forEach(this::loadEarners);
         snapshot = new LeaderboardSnapshot(database.loadBalances());
         return true;
      } catch (SQLException | RuntimeException e) {
         warn("Leaderboard refresh failed, keeping the previous data", e);
         return false;
      }
   }

   /** Writes one player's balance to the database right away. Does nothing in local mode. */
   public void saveAsync(Player player) {
      if (database == null) return;
      Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
         synchronized (this) {
            save(List.of(player));
         }
      });
   }

   private void save(Collection<? extends OfflinePlayer> players) {
      DatabaseManager db = database;
      if (db == null) return;
      try {
         db.saveBalances(read(players, false));
      } catch (SQLException | RuntimeException e) {
         warn("Could not save balances", e);
      }
   }

   /** Logs one line, since these repeat on every refresh while MySQL is down. The stack trace needs settings.debug. */
   private void warn(String message, Exception e) {
      boolean debug = plugin.getConfig().getBoolean("settings.debug", false);
      plugin.getLogger().log(Level.WARNING, message + ": " + String.valueOf(e.getMessage()).lines().findFirst().orElse(""), debug ? e : null);
   }

   private List<Entry> readAll(boolean zeroOnError) {
      return read(Arrays.asList(Bukkit.getOfflinePlayers()), zeroOnError);
   }

   private List<Entry> read(Collection<? extends OfflinePlayer> players, boolean zeroOnError) {
      boolean debug = plugin.getConfig().getBoolean("settings.debug", false);
      List<Entry> result = new ArrayList<>(players.size());
      for (OfflinePlayer player : players) {
         String name = nameOf(player);
         if (name.isEmpty()) continue;
         OptionalDouble balance = balanceOf(player);
         // A failed lookup must not reach the database as 0, that would wipe the stored balance.
         if (balance.isEmpty() && !zeroOnError) continue;
         result.add(new Entry(player.getUniqueId(), name, balance.orElse(0.0D)));
         if (debug) plugin.getLogger().info("Loaded " + name + " -> " + balance.orElse(0.0D));
      }
      return result;
   }

   private String nameOf(OfflinePlayer player) {
      if (player instanceof Player online) {
         names.put(online.getUniqueId(), online.getName());
         return online.getName();
      }
      return names.computeIfAbsent(player.getUniqueId(), id -> {
         String name = player.getName();
         return name == null ? "" : name;
      });
   }

   /** Some economy plugins throw for unknown players, see the 1.6 changelog. */
   private OptionalDouble balanceOf(OfflinePlayer player) {
      try {
         double balance = economy.getBalance(player);
         return Double.isFinite(balance) ? OptionalDouble.of(balance) : OptionalDouble.empty();
      } catch (RuntimeException e) {
         return OptionalDouble.empty();
      }
   }

   /**
    * Placeholder text for an identifier. Rendered once per refresh, because scoreboards ask for the same
    * lines many times a second on the server thread.
    */
   public String placeholder(String identifier, Function<LeaderboardSnapshot, Component> renderer) {
      LeaderboardSnapshot board = snapshot;
      String text = board.rendered().get(identifier);
      if (text == null) {
         text = LegacyComponentSerializer.legacySection().serialize(renderer.apply(board));
         board.rendered().put(identifier, text);
      }
      return text;
   }

   public LeaderboardSnapshot snapshot() {
      return snapshot;
   }

   public Component topLine(Entry entry, int rank) {
      return entry == null ? notAvailable() : render("top", "<rank>", String.valueOf(rank),
              "<player>", entry.name(), "<balance>", formatBalance(entry.balance()));
   }

   public Component playerLine(LeaderboardSnapshot.Ranked found) {
      return found == null ? notAvailable() : render("player", "<rank>", String.valueOf(found.rank()),
              "<player>", found.entry().name(), "<balance>", formatBalance(found.entry().balance()));
   }

   public Component averageLine(LeaderboardSnapshot board) {
      return board.size() == 0 ? notAvailable() : render("server-average", "<balance>", formatBalance(board.average()));
   }

   public Component daysEarnerLine(int rank, int days) {
      int clamped = Math.max(1, Math.min(days, MAX_DAYS));
      return earnerLine(clamped + "d", "top-earner", rank, clamped);
   }

   public Component periodEarnerLine(TimePeriod period, int rank) {
      return earnerLine(period.key(), period.key() + "-top", rank, 0);
   }

   private Component earnerLine(String board, String template, int rank, int days) {
      if (!databaseWanted) return mini.deserialize(DATABASE_REQUIRED);

      List<Entry> top = earners.get(board);
      if (top == null) requestEarners(board);
      if (top == null || rank < 1 || rank > top.size()) return notAvailable();
      Entry entry = top.get(rank - 1);
      return render(template, "<rank>", String.valueOf(rank), "<player>", entry.name(),
              "<amount>", formatBalance(entry.balance()), "<days>", String.valueOf(days));
   }

   private void requestEarners(String board) {
      if (database == null || !plugin.isEnabled() || earners.putIfAbsent(board, List.of()) != null) return;
      Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
         synchronized (this) {
            if (database == null) return;
            loadEarners(board);
            snapshot.rendered().clear();
         }
      });
   }

   /** Failures stay contained here, so a typo in one board's reset time cannot stop the whole refresh. */
   private void loadEarners(String board) {
      try {
         earners.put(board, database.topEarners(boardStart(board), topLimit()));
      } catch (SQLException | RuntimeException e) {
         warn("Could not load top earners (" + board + ")", e);
      }
   }

   private long boardStart(String board) {
      ZonedDateTime now = ZonedDateTime.now();
      if (board.endsWith("d")) {
         return now.minusDays(Integer.parseInt(board.substring(0, board.length() - 1))).toInstant().toEpochMilli();
      }
      ConfigurationSection section = plugin.getConfig().getConfigurationSection("time-periods." + board);
      return TimePeriod.valueOf(board.toUpperCase(Locale.ROOT)).currentStart(section, now).toInstant().toEpochMilli();
   }

   public int topLimit() {
      return plugin.getConfig().getInt("settings.top-limit", 10);
   }

   public Component notAvailable() {
      return mini.deserialize(plugin.getConfig().getString("placeholders.not-available"));
   }

   private Component render(String template, String... replacements) {
      // No fallback argument: it would hide the bundled default when an older config.yml lacks the key.
      String result = plugin.getConfig().getString("placeholders." + template);
      for (int i = 0; i < replacements.length; i += 2) {
         result = result.replace(replacements[i], replacements[i + 1]);
      }
      return mini.deserialize(result);
   }

   public static String formatBalance(double balance) {
      int unit = 0;
      // 999.995 and up would round to 1000.00, so it belongs to the next unit.
      while (Math.abs(balance) >= 999.995D && unit < UNITS.length - 1) {
         balance /= 1000.0D;
         unit++;
      }
      return String.format("%.2f%s", balance, UNITS[unit]);
   }

   /** Whether config.yml asks for the database, even if the connection failed. */
   public boolean isDatabaseWanted() {
      return databaseWanted;
   }

   public boolean isDatabaseEnabled() {
      return database != null;
   }

   /** Blocking. */
   public boolean isDatabaseReachable() {
      DatabaseManager db = database;
      return db != null && db.isReachable();
   }
}
