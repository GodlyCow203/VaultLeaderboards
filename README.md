<div align="center">

<img src=".github/assets/logo.svg" width="245" alt="">

# VaultLeaderboards

Balance leaderboards for Paper servers, on top of any Vault economy.<br>Use them in scoreboards, tab lists and holograms through PlaceholderAPI.

[Download](https://modrinth.com/plugin/vaultleaderboards) · [Wiki](https://wiki.godlycow.org/vaultleaderboards) · [Changelog](CHANGELOG.md) · [Issues](https://github.com/GodlyCow203/VaultLeaderboards/issues)

</div>

## Install

You need Paper 1.21 or newer (or a fork such as Purpur), Java 21, [Vault](https://www.spigotmc.org/resources/vault.34315/) and an economy plugin that supports it, such as EssentialsX. Install [PlaceholderAPI](https://modrinth.com/plugin/placeholderapi) as well if you want the placeholders.

Put the jar in `plugins/` and restart. `/vl top` should list your players right away.

## Placeholders

They work in any plugin that reads PlaceholderAPI. Change the numbers to get other ranks.

| Placeholder | Shows |
|---|---|
| `%vaultleaderboards_top_1%` | Richest player, formatted |
| `%vaultleaderboards_top_1_name%` | Only the name |
| `%vaultleaderboards_top_1_balance%` | Only the balance |
| `%vaultleaderboards_Steve%` | Rank and balance of Steve |
| `%vaultleaderboards_self_rank%` | Rank of the player looking at it |
| `%vaultleaderboards_self_balance%` | Balance of the player looking at it |
| `%vaultleaderboards_server_average%` | Average balance on the server |

Ranks stop at `settings.top-limit`, which is 10 by default.

### Top earners

These rank players by money gained instead of money owned. They need [MySQL](#mysql), because the plugin keeps the balance history there.

| Placeholder | Shows |
|---|---|
| `%vaultleaderboards_daily_1%` | Top earner today |
| `%vaultleaderboards_weekly_1%` | Top earner this week |
| `%vaultleaderboards_monthly_1%` | Top earner this month |
| `%vaultleaderboards_topearner_1_7d%` | Top earner over the last 7 days (1 to 30) |

All income counts and spending is not subtracted. You can set when each period resets, and in which timezone, under `time-periods`.

## Commands

`/vl` is short for `/vaultleaderboards`. Each permission is `vaultleaderboards.` plus the command name, for example `vaultleaderboards.top`.

| Command | Does | Default |
|---|---|---|
| `/vl top [page]` | Lists all balances, 10 per page | everyone |
| `/vl help` | Lists the commands | everyone |
| `/vl version` | Checks Modrinth for an update | everyone |
| `/vl status` | Shows tracked players and tests the database connection | op |
| `/vl sync` | Syncs with the database now | op |
| `/vl reload` | Reloads `config.yml`, including database settings | op |

## Configuration

Formats use [MiniMessage](https://docs.papermc.io/adventure/minimessage/format/):

```yaml
placeholders:
  top: "<yellow><rank>. <green><player></green> - <aqua>$<balance>"
  not-available: "<red>N/A</red>"

settings:
  refresh-interval: 60   # seconds
  top-limit: 10
```

[config.yml](src/main/resources/config.yml) has every option with its default.

## MySQL

Optional. Use it to share one leaderboard between servers, or to get the top earner placeholders. MariaDB works too.

1. Create a database: `CREATE DATABASE vaultleaderboards;`
2. Fill in the `database` section of `config.yml` and set `enabled: true`
3. Run `/vl reload`, then `/vl status` to check the connection

The plugin creates its own tables. Earnings count from the moment you connect. If the database goes down, the last leaderboard stays up until it is back.

> [!NOTE]
> There is one balance per player. Servers that share a database should also share an economy, otherwise they overwrite each other's balances.

## Build

```bash
git clone https://github.com/GodlyCow203/VaultLeaderboards.git
cd VaultLeaderboards
mvn clean package
```

The jar ends up in `target/`. You need JDK 21 or newer.

## License

[MIT](LICENSE)
