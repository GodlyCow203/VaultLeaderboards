# Changelog

## 1.8

Needs Paper 1.21 or newer and Java 21. Tested on Paper 1.21.1 and 26.4.1.

### Added

- Daily, weekly and monthly top earners: `%vaultleaderboards_daily_1%`, `%vaultleaderboards_weekly_1%` and `%vaultleaderboards_monthly_1%`. They need MySQL. Set the reset times under `time-periods` in `config.yml`.
- Placeholders without formatting: `%vaultleaderboards_top_1_name%`, `%vaultleaderboards_top_1_balance%`, `%vaultleaderboards_self_rank%` and `%vaultleaderboards_self_balance%`.
- `/vl top` pages through every tracked player instead of stopping at `top-limit`, and everyone can use it by default.
- `/vl status` tests the database connection and shows how many players are tracked.

### Fixed

- `%vaultleaderboards_topearner_1_7d%` never showed any data, because balance changes were not recorded.
- MySQL mode only saved a balance when a player joined. It now saves online players on every sync and when they leave, and adds existing offline players when it first connects.
- Leaderboards could show N/A or wrong ranks during a refresh.
- The plugin disabled itself if the economy plugin loaded after it.
- `/vl reload` ignored changes to the refresh interval and the database settings.
- `/vl top abc` threw an error.
- `/vl version` could report a failed check while it was still checking.
- `999,999.99` showed as `1000.00k`, and large negative balances were not shortened.
- MySQL 8 logins could fail with "Public Key Retrieval is not allowed".

### Performance

- Placeholders are rendered once per refresh instead of on every request, and no longer query the database on the main thread. With 5,000 players, one `top` placeholder went from about 1.6 ms to under 0.01 ms.
- The jar is 119 KB instead of 654 KB.
- The plugin uses one MySQL connection instead of a pool of up to 10.
- Offline player names are read from disk once instead of on every refresh.

### Updating from 1.7

Replace the jar and restart. Your `config.yml` and database keep working. `max-connections` and `auto-reconnect` no longer do anything, so you can delete them.
