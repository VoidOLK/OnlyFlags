# Changelog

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
