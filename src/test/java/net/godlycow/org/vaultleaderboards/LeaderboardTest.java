package net.godlycow.org.vaultleaderboards;

import net.godlycow.org.vaultleaderboards.LeaderboardSnapshot.Entry;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class LeaderboardTest {
   private static ZonedDateTime start(TimePeriod period, String now, Object... config) {
      YamlConfiguration section = new YamlConfiguration();
      for (int i = 0; i < config.length; i += 2) section.set((String) config[i], config[i + 1]);
      return period.currentStart(section, ZonedDateTime.parse(now));
   }

   private static void assertStart(String expected, ZonedDateTime actual) {
      assertEquals(ZonedDateTime.parse(expected).toInstant(), actual.toInstant());
   }

   @Test
   void dailyBeforeAndAfterReset() {
      assertStart("2026-12-29T06:00Z", start(TimePeriod.DAILY, "2026-12-30T05:59Z", "reset-time", "06:00"));
      assertStart("2026-12-30T06:00Z", start(TimePeriod.DAILY, "2026-12-30T06:00Z", "reset-time", "06:00"));
   }

   @Test
   void dailyUsesConfiguredTimezone() {
      assertStart("2026-12-29T23:00Z", start(TimePeriod.DAILY, "2026-12-29T23:30Z", "timezone", "Europe/Berlin"));
   }

   @Test
   void weeklyResetsOnConfiguredDay() {
      // 2026-12-30 is a Wednesday
      assertStart("2026-12-28T00:00Z", start(TimePeriod.WEEKLY, "2026-12-30T12:00Z"));
      assertStart("2026-12-23T18:00Z", start(TimePeriod.WEEKLY, "2026-12-30T12:00Z", "reset-day", "wednesday", "reset-time", "18:00"));
   }

   @Test
   void monthlyClampsToMonthLength() {
      assertStart("2027-02-28T00:00Z", start(TimePeriod.MONTHLY, "2027-03-15T00:00Z", "reset-day", 31));
      assertStart("2026-12-01T00:00Z", start(TimePeriod.MONTHLY, "2026-12-30T00:00Z"));
   }

   @Test
   void snapshotRanksAndFindsByName() {
      LeaderboardSnapshot board = new LeaderboardSnapshot(List.of(
              new Entry(UUID.randomUUID(), "Alex", 50), new Entry(UUID.randomUUID(), "Steve", 100)));
      assertEquals("Steve", board.at(1).name());
      assertNull(board.at(3));
      assertNull(board.at(0));
      assertEquals(2, board.find("aLeX").rank());
      assertEquals(75, board.average());
   }

   @Test
   void balancesRollOverToTheNextUnit() {
      assertEquals(String.format("%.2fM", 1.0), LeaderboardManager.formatBalance(999_999.99));
      assertEquals(String.format("%.2fk", -2.5), LeaderboardManager.formatBalance(-2500));
      assertEquals(String.format("%.2f", 999.99), LeaderboardManager.formatBalance(999.99));
      assertEquals(String.format("%.2fT", 5000.0), LeaderboardManager.formatBalance(5e15));
   }

   @Test
   void versionsCompareNumerically() {
      assertTrue(UpdateChecker.compare("1.10", "1.9") > 0);
      assertTrue(UpdateChecker.compare("1.7", "1.8") < 0);
      assertEquals(0, UpdateChecker.compare("1.8", "1.8.0"));
   }
}
