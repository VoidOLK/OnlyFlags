# Changelog

## 1.4.2

### Improved
- Lower overhead: a running plugin now keeps 3 background threads instead of 6, and uses a single shared HTTP client. Lookup threads exit on their own after 30 seconds without work.
- The code is reorganized into focused packages instead of one large class. Commands, placeholders, permissions, config options and data files are unchanged.
- Placeholder speed is unchanged, about 8 nanoseconds per call.

### Updating from 1.4.1
- Replace the JAR and restart. Nothing else changes.

## 1.4.1

### Changed
- **Classic flag heads are back.** The sharper rendering from 1.4.0 has been removed. Flags are drawn exactly as in 1.3.0 and earlier.
- Your original flag textures are restored automatically from the backup that 1.4.0 made, so nothing has to be regenerated. The 1.4.0 textures are kept as `cache.v2.properties`.

### Kept from 1.4.0
- The redesigned top-countries menu: new colors and wording, rank colors for the top three, and a share bar for every country.

### Updating from 1.4.0
- Replace the JAR and restart. If you never ran 1.4.0, nothing changes for you.

## 1.4.0

### Improved
- **Sharper, cleaner flag heads.** Flags are now drawn with their real, pure colors instead of blended averages, so stripes stay crisp and emblems such as the Japanese disc stay visible. A higher-resolution flag image is used as the source.
- **Flag on every side.** The flag is painted on all six faces of the head, so heads in the menu look like clean flag blocks from any angle instead of showing a dull grey top and sides.
- **New menu design.** A dark frame, a new color scheme and shorter wording, gold, silver and red rank colors for the top three, a share bar for every country, and a clearer period selector.

### Updating from 1.3.0
- Flag textures are regenerated automatically as players join, with one MineSkin upload per country. Your old cache is kept as `cache.old.properties`. Until a country's new texture is ready, its players show the neutral grey head.
- To refresh many countries at once, list them under `pregenerate`. A MineSkin API key is recommended.

### Notes
- Minecraft always draws player heads as 3D cubes in inventory slots. A flat flag icon would need a resource pack with custom item models.

## 1.3.0

### Added
- **Admin tools.** `/onlyflags lookup <player|uuid>` shows a player's country, where it came from (detected, remembered, manual override or default) and the state of their flag texture. `/onlyflags set <player|uuid> <CC>` fixes a wrong country, for example when a VPN is detected, and `/onlyflags reset <player|uuid>` removes it. Overrides are permanent and stored in `overrides.properties`.
- **Text placeholders.** `%onlyflags_country%` (for example "Poland") and `%onlyflags_code%` (for example "PL"), for scoreboards, chat formats and menus. Players without a known country show "Unknown" and "XX".
- **Hide my flag.** Players can use `/onlyflags hide` and `/onlyflags show`. A hidden player shows the neutral head, "Unknown" and "XX" in every placeholder. Permission: `onlyflags.hide` (everyone by default).
- **Top-countries menu.** `/onlyflags menu [day|week|month|all]` opens a chest menu with each country's flag head, player count and share. The buttons at the bottom switch the period. Permission: `onlyflags.menu` (operators by default).
- **Update checker.** Checks Modrinth every 12 hours and tells players with `onlyflags.update` when a new version is out. Only the plugin version is sent. Turn it off with `update-checker: false`.

### Notes
- Hiding a flag only changes what is displayed. The country is still detected from the IP when the player joins, and the anonymous statistics still count them.
- New permissions: `onlyflags.menu`, `onlyflags.update` and `onlyflags.hide`, all included in `onlyflags.admin`. `/onlyflags` itself no longer needs a permission, and each subcommand checks its own.

### Updating from 1.2.2
1. Replace the JAR and restart.
2. `config.yml` is updated automatically and your settings are kept.
3. New files `overrides.properties` and `hidden.properties` are created when first needed. Nothing existing is changed.

## 1.2.2

Updates from 1.1.1. This release includes everything from 1.2.0, 1.2.1 and 1.2.2.

### Added
- **Country statistics.** `/onlyflags top [day|week|month|all]` shows the top countries with counts and percentages (default: week).
  - Each player is counted once per day, per server run, using UTC days.
  - Only dates, country codes and counts are stored in `stats.properties`. Players and IP addresses are never stored.
  - Turn it off with `statistics: false` in `config.yml`. Data older than a year is deleted automatically.
- `/onlyflags status` now shows whether statistics are on and how many players were counted today.
- **Automatic config updates.** When a new version adds options, `config.yml` is rewritten with the latest layout and comments. All your values are kept, and the previous file is saved as `config.old.yml`. A config that is already complete is never touched.

### Improved
- **Faster placeholder.** `%onlyflags_flag%` is now a precomputed lookup with no allocation on each call, so it is cheaper for TAB to refresh.
- **Safer saving.** The flag cache, remembered countries and statistics are written atomically, so a crash or power loss mid-write can no longer corrupt them.
- **Compatibility.** The plugin no longer uses a deprecated Paper call, and it was checked against the current Paper 26.x API and TAB 6.x.

### Updating from 1.1.1
1. Replace the JAR and restart.
2. `config.yml` is updated automatically, and your settings are kept.
3. Your flag cache and remembered countries are kept. A new `stats.properties` is created when the first player joins.

### Requirements
- Paper, Spigot or Folia 1.21 or newer, and Java 21 or newer.
- PlaceholderAPI and TAB.
- Flag heads only render on a 1.21.9+ server with 1.21.9+ clients.

## 1.1.1

- Added a license file (All Rights Reserved).
