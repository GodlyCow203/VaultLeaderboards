package net.godlycow.org.vaultleaderboards;

import org.bukkit.configuration.ConfigurationSection;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.Locale;

public enum TimePeriod {
   DAILY, WEEKLY, MONTHLY;

   public String key() {
      return name().toLowerCase(Locale.ROOT);
   }

   /**
    * @param section the matching time-periods section of config.yml
    * @return when the current period began
    * @throws RuntimeException if the configured time, day or timezone is invalid
    */
   public ZonedDateTime currentStart(ConfigurationSection section, ZonedDateTime now) {
      ZoneId zone = ZoneId.of(section.getString("timezone", "UTC"));
      LocalTime time = LocalTime.parse(section.getString("reset-time", "00:00"));
      ZonedDateTime local = now.withZoneSameInstant(zone);
      LocalDate today = local.toLocalDate();

      switch (this) {
         case DAILY -> {
            ZonedDateTime start = today.atTime(time).atZone(zone);
            return start.isAfter(local) ? today.minusDays(1).atTime(time).atZone(zone) : start;
         }
         case WEEKLY -> {
            DayOfWeek day = DayOfWeek.valueOf(section.getString("reset-day", "MONDAY").toUpperCase(Locale.ROOT));
            LocalDate date = today.with(TemporalAdjusters.previousOrSame(day));
            ZonedDateTime start = date.atTime(time).atZone(zone);
            return start.isAfter(local) ? date.minusWeeks(1).atTime(time).atZone(zone) : start;
         }
         default -> {
            int day = section.getInt("reset-day", 1);
            ZonedDateTime start = monthDay(YearMonth.from(today), day).atTime(time).atZone(zone);
            return start.isAfter(local)
                    ? monthDay(YearMonth.from(today).minusMonths(1), day).atTime(time).atZone(zone)
                    : start;
         }
      }
   }

   private static LocalDate monthDay(YearMonth month, int day) {
      return month.atDay(Math.max(1, Math.min(day, month.lengthOfMonth())));
   }
}
