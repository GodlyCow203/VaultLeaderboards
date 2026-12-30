package net.godlycow.org.vaultleaderboards;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import net.godlycow.org.vaultleaderboards.LeaderboardSnapshot.Entry;
import net.godlycow.org.vaultleaderboards.LeaderboardSnapshot.Ranked;
import net.kyori.adventure.text.Component;
import org.bukkit.OfflinePlayer;
import org.jetbrains.annotations.NotNull;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class LeaderboardPlaceholder extends PlaceholderExpansion {
   private static final Pattern TOP = Pattern.compile("top_(\\d{1,9})(?:_(name|balance))?");
   private static final Pattern TOP_EARNER = Pattern.compile("topearner_(\\d{1,9})(?:_(\\d{1,9})d?)?");
   private static final Pattern PERIOD = Pattern.compile("(daily|weekly|monthly)_(\\d{1,9})");
   private static final Pattern PLAYER_NAME = Pattern.compile("[a-z0-9_]{3,16}");
   private static final Pattern KNOWN = Pattern.compile("top_\\d.*|topearner_\\d.*");

   private final VaultLeaderboards plugin;
   private final LeaderboardManager manager;

   public LeaderboardPlaceholder(VaultLeaderboards plugin, LeaderboardManager manager) {
      this.plugin = plugin;
      this.manager = manager;
   }

   @NotNull
   public String getIdentifier() {
      return "vaultleaderboards";
   }

   @NotNull
   public String getAuthor() {
      return "_GodlyCow";
   }

   @NotNull
   public String getVersion() {
      return this.plugin.getDescription().getVersion();
   }

   public boolean persist() {
      return true;
   }

   public String onRequest(OfflinePlayer viewer, @NotNull String identifier) {
      String id = identifier.toLowerCase(Locale.ROOT);
      if (id.equals("self_rank") || id.equals("self_balance")) {
         String name = viewer == null ? null : viewer.getName();
         Ranked self = name == null ? null : manager.snapshot().find(name);
         if (self == null) return manager.placeholder("n/a", board -> manager.notAvailable());
         return id.equals("self_rank") ? String.valueOf(self.rank())
                 : LeaderboardManager.formatBalance(self.entry().balance());
      }
      // Not a placeholder and not a possible player name, so leave the text as it is.
      if (!PLAYER_NAME.matcher(id).matches() && !KNOWN.matcher(id).matches() && manager.snapshot().find(id) == null) {
         return null;
      }
      return manager.placeholder(id, board -> render(board, id));
   }

   private Component render(LeaderboardSnapshot board, String id) {
      if (id.equals("server_average")) {
         return manager.averageLine(board);
      }

      Matcher matcher = TOP.matcher(id);
      if (matcher.matches()) {
         int rank = Integer.parseInt(matcher.group(1));
         Entry entry = rank > manager.topLimit() ? null : board.at(rank);
         if (entry == null || matcher.group(2) == null) return manager.topLine(entry, rank);
         return Component.text(matcher.group(2).equals("name") ? entry.name()
                 : LeaderboardManager.formatBalance(entry.balance()));
      }
      matcher = TOP_EARNER.matcher(id);
      if (matcher.matches()) {
         int days = matcher.group(2) == null ? 7 : Integer.parseInt(matcher.group(2));
         return manager.daysEarnerLine(Integer.parseInt(matcher.group(1)), days);
      }
      matcher = PERIOD.matcher(id);
      if (matcher.matches()) {
         TimePeriod period = TimePeriod.valueOf(matcher.group(1).toUpperCase(Locale.ROOT));
         return manager.periodEarnerLine(period, Integer.parseInt(matcher.group(2)));
      }
      return manager.playerLine(board.find(id));
   }
}
