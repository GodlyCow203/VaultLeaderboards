package net.godlycow.org.vaultleaderboards;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Immutable, sorted view of all balances. Built off-thread and swapped in whole, so readers never see a partial board. */
public final class LeaderboardSnapshot {
   public record Entry(UUID uuid, String name, double balance) {
   }

   public record Ranked(int rank, Entry entry) {
   }

   private final List<Entry> sorted;
   private final Map<String, Ranked> byName;
   private final double average;
   /** Finished placeholder text by identifier. Dropped together with the snapshot it was rendered from. */
   private final Map<String, String> rendered = new ConcurrentHashMap<>();

   public LeaderboardSnapshot(Collection<Entry> entries) {
      List<Entry> list = new ArrayList<>(entries);
      list.sort(Comparator.comparingDouble(Entry::balance).reversed()
              .thenComparing(Entry::name, String.CASE_INSENSITIVE_ORDER));
      this.sorted = List.copyOf(list);
      this.byName = new HashMap<>(list.size() * 2);
      double sum = 0.0D;
      for (int i = 0; i < sorted.size(); i++) {
         Entry entry = sorted.get(i);
         byName.putIfAbsent(entry.name().toLowerCase(Locale.ROOT), new Ranked(i + 1, entry));
         sum += entry.balance();
      }
      this.average = sorted.isEmpty() ? 0.0D : sum / sorted.size();
   }

   public int size() {
      return sorted.size();
   }

   /** @return the entry at this 1-based rank, or null */
   public Entry at(int rank) {
      return rank > 0 && rank <= sorted.size() ? sorted.get(rank - 1) : null;
   }

   /** @return the player's entry and rank (name is case-insensitive), or null */
   public Ranked find(String name) {
      return byName.get(name.toLowerCase(Locale.ROOT));
   }

   public Map<String, String> rendered() {
      return rendered;
   }

   public double average() {
      return average;
   }
}
