package net.godlycow.org.vaultleaderboards;

import net.godlycow.org.vaultleaderboards.faststats.FastStatsManager;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.milkbowl.vault.economy.Economy;
import org.bstats.bukkit.Metrics;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;
import java.util.Locale;
import java.util.stream.IntStream;
import java.util.stream.Stream;

public final class VaultLeaderboards extends JavaPlugin implements Listener, TabExecutor {
   private static final int BSTATS_ID = 27346;
   private static final int PAGE_SIZE = 10;
   private static final List<String> COMMANDS = List.of("help", "reload", "version", "status", "sync", "top");

   private static VaultLeaderboards instance;
   private LeaderboardManager leaderboardManager;
   private UpdateChecker updateChecker;
   private FastStatsManager fastStats;

   @Override
   public void onEnable() {
      instance = this;
      saveDefaultConfig();

      Economy economy = findEconomy();
      if (economy != null) {
         start(economy);
         return;
      }
      // Economy plugins may register after us. By the first tick every plugin has been enabled.
      Bukkit.getScheduler().runTask(this, () -> {
         Economy late = findEconomy();
         if (late == null) {
            getLogger().severe("No Vault economy plugin found! Disabling...");
            getServer().getPluginManager().disablePlugin(this);
         } else {
            start(late);
         }
      });
   }

   private void start(Economy economy) {
      leaderboardManager = new LeaderboardManager(this, economy);
      leaderboardManager.start();

      if (Bukkit.getPluginManager().getPlugin("PlaceholderAPI") != null) {
         new LeaderboardPlaceholder(this, leaderboardManager).register();
         getLogger().info("Registered PlaceholderAPI placeholders.");
      } else {
         getLogger().warning("PlaceholderAPI not found, placeholders won't work.");
      }

      updateChecker = new UpdateChecker(getDescription().getVersion());
      if (getConfig().getBoolean("settings.check-updates", true)) {
         checkForUpdates(null);
      }

      Bukkit.getPluginManager().registerEvents(this, this);
      getCommand("vaultleaderboards").setExecutor(this);
      getCommand("vaultleaderboards").setTabCompleter(this);

      new Metrics(this, BSTATS_ID);
      fastStats = new FastStatsManager();
      fastStats.init(this);
      getLogger().info("VaultLeaderboards enabled, using " + economy.getName() + " for balances.");
   }

   @Override
   public void onDisable() {
      if (leaderboardManager != null) leaderboardManager.shutdown();
      if (fastStats != null) fastStats.shutdown();
   }

   private Economy findEconomy() {
      RegisteredServiceProvider<Economy> provider = getServer().getServicesManager().getRegistration(Economy.class);
      return provider == null ? null : provider.getProvider();
   }

   @EventHandler
   public void onPlayerJoin(PlayerJoinEvent event) {
      Player player = event.getPlayer();
      // Economy plugins that load balances on join need a moment first.
      Bukkit.getScheduler().runTaskLater(this, () -> {
         if (player.isOnline()) leaderboardManager.saveAsync(player);
      }, 20L);

      if (player.isOp() && getConfig().getBoolean("settings.check-updates", true)
              && getConfig().getBoolean("settings.notify-op-updates", true)
              && updateChecker.updateAvailable()) {
         sendVersionUpdate(player);
      }
   }

   @EventHandler
   public void onPlayerQuit(PlayerQuitEvent event) {
      leaderboardManager.saveAsync(event.getPlayer());
   }

   @Override
   public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
      if (args.length == 0) {
         sendMessage(sender, "<gold>VaultLeaderboards by _GodlyCow");
         sendMessage(sender, "<gray>Use /vaultleaderboards help");
         return true;
      }

      String sub = args[0].toLowerCase(Locale.ROOT);
      if (!COMMANDS.contains(sub)) {
         sendMessage(sender, "<red>Unknown command. Use /vaultleaderboards help");
         return true;
      }
      if (!hasPermission(sender, sub)) {
         sendMessage(sender, message("no-permission"));
         return true;
      }

      switch (sub) {
         case "help" -> getConfig().getStringList("messages.help").forEach(line -> sendMessage(sender, line));
         case "reload" -> reload(sender);
         case "version" -> sendVersionInfo(sender);
         case "status" -> sendStatus(sender);
         case "sync" -> forceSync(sender);
         default -> showTop(sender, args);
      }
      return true;
   }

   @Override
   public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
      Stream<String> options = Stream.empty();
      if (args.length == 1) {
         options = COMMANDS.stream().filter(sub -> hasPermission(sender, sub));
      } else if (args.length == 2 && args[0].equalsIgnoreCase("top") && leaderboardManager != null) {
         options = IntStream.rangeClosed(1, Math.min(pageCount(), 20)).mapToObj(String::valueOf);
      }
      String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
      return options.filter(option -> option.startsWith(typed)).toList();
   }

   private void reload(CommandSender sender) {
      reloadConfig();
      // Off-thread because stopping waits for a running refresh, which may be waiting on MySQL.
      Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
         leaderboardManager.shutdown();
         onMainThread(() -> {
            leaderboardManager.start();
            sendMessage(sender, message("reload"));
         });
      });
   }

   private void sendStatus(CommandSender sender) {
      sendMessage(sender, "<gold>=== VaultLeaderboards Status ===");
      sendMessage(sender, "<yellow>Players tracked: <aqua>" + leaderboardManager.snapshot().size());
      if (!leaderboardManager.isDatabaseWanted()) {
         sendMessage(sender, "<yellow>Database Mode: <gray>Disabled");
         return;
      }
      sendMessage(sender, "<yellow>Database Mode: <green>Enabled");
      Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
         boolean reachable = leaderboardManager.isDatabaseReachable();
         onMainThread(() -> sendMessage(sender, "<yellow>Connection: "
                 + (reachable ? "<green>Active" : "<red>Failed, see the console")));
      });
   }

   private void forceSync(CommandSender sender) {
      if (!leaderboardManager.isDatabaseEnabled()) {
         sendMessage(sender, "<red>Not connected to a database!");
         return;
      }
      sendMessage(sender, "<yellow>Forcing database synchronization...");
      Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
         boolean ok = leaderboardManager.refresh();
         onMainThread(() -> sendMessage(sender, ok
                 ? "<green>Synchronization complete!"
                 : "<red>Synchronization failed, see the console."));
      });
   }

   private int pageCount() {
      return Math.max(1, (leaderboardManager.snapshot().size() + PAGE_SIZE - 1) / PAGE_SIZE);
   }

   private void showTop(CommandSender sender, String[] args) {
      LeaderboardSnapshot board = leaderboardManager.snapshot();
      int pages = pageCount();
      int page = 1;
      if (args.length > 1) {
         try {
            page = Integer.parseInt(args[1]);
         } catch (NumberFormatException e) {
            page = 0;
         }
         if (page < 1 || page > pages) {
            sendMessage(sender, "<red>Page must be a number from 1 to " + pages + ".");
            return;
         }
      }

      sendMessage(sender, "<gold>=== Top Balances (Page " + page + "/" + pages + ") ===");
      int first = (page - 1) * PAGE_SIZE + 1;
      int last = Math.min(page * PAGE_SIZE, board.size());
      for (int rank = first; rank <= last; rank++) {
         sender.sendMessage(LegacyComponentSerializer.legacySection()
                 .serialize(leaderboardManager.topLine(board.at(rank), rank)));
      }
   }

   private void sendVersionInfo(CommandSender sender) {
      sendMessage(sender, "<gold>VaultLeaderboards <gray>v" + getDescription().getVersion() + "</gray></gold>");
      if (updateChecker.latestVersion() != null) {
         sendVersionUpdate(sender);
         return;
      }
      sendMessage(sender, "<gray>Checking for updates...</gray>");
      checkForUpdates(() -> sendVersionUpdate(sender));
   }

   private void checkForUpdates(Runnable whenDone) {
      updateChecker.check().whenComplete((ignored, error) -> {
         if (error != null) {
            getLogger().warning("Could not check for updates: " + error.getMessage());
         }
         if (whenDone != null) onMainThread(whenDone);
      });
   }

   private void sendVersionUpdate(CommandSender sender) {
      if (updateChecker.updateAvailable()) {
         sendMessage(sender, message("version.available").replace("<new-version>", updateChecker.latestVersion()));
         sendMessage(sender, message("version.download").replace("<url>", updateChecker.downloadUrl()));
      } else {
         sendMessage(sender, message(updateChecker.latestVersion() == null ? "version.error" : "version.up-to-date"));
      }
   }

   private void onMainThread(Runnable action) {
      if (isEnabled()) Bukkit.getScheduler().runTask(this, action);
   }

   private boolean hasPermission(CommandSender sender, String command) {
      return sender.hasPermission("vaultleaderboards." + command) || sender.isOp();
   }

   private String message(String key) {
      // No fallback argument: it would hide the bundled default when an older config.yml lacks the key.
      return getConfig().getString("messages." + key);
   }

   private void sendMessage(CommandSender sender, String message) {
      sender.sendMessage(LegacyComponentSerializer.legacySection()
              .serialize(MiniMessage.miniMessage().deserialize(message("prefix") + " " + message)));
   }

   public static VaultLeaderboards getInstance() {
      return instance;
   }
}
