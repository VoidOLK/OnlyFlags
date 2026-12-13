# OnlyFlags

Displays players' country flags as custom player heads in the TAB list.

## 📸 See OnlyFlags in Action
Country Flags in the Player List:
<img width="834" height="458" alt="image" src="https://github.com/user-attachments/assets/efc30983-1141-46f9-b060-719d73900f63" />

Display country flags alongside player names, allowing everyone to see the different nationalities represented on your server.

## In-Game Flag Display
<img width="637" height="449" alt="image" src="https://github.com/user-attachments/assets/ba9609d7-3785-4095-a68d-8150bbbef291" />

See how the flag head appears above an individual player in-game.

## All Flags Preview
<img width="1056" height="1302" alt="image" src="https://github.com/user-attachments/assets/523d24db-5b5c-4128-8639-d7998d828907" />

## Requirements
- Paper / Spigot / Folia 1.21 through 26.x (built for Java 21, also runs on Java 25)
- PlaceholderAPI and TAB
- Flag heads render only on a 1.21.9+ server with 1.21.9+ clients

## Install
1. Put the JAR in `plugins/` next to PlaceholderAPI and TAB, then start the server.
2. Optional but recommended: add a free MineSkin API key in `plugins/OnlyFlags/config.yml` (`mineskin-api-key`, keys at https://account.mineskin.org/keys).
3. In TAB, enable tablist name formatting and use the placeholder in a prefix:
   ```yaml
   tabprefix: "%onlyflags_flag% "
   ```
4. Run `/tab reload`.

## Placeholders
| Placeholder | Result |
|---|---|
| `%onlyflags_flag%` | The flag head tag for TAB |
| `%onlyflags_country%` | Country name, for example `Poland` |
| `%onlyflags_code%` | Two-letter code, for example `PL` |

Unknown or hidden players show the neutral head, `Unknown` and `XX`.

## Commands and permissions
| Command | Permission | Description |
|---|---|---|
| `/onlyflags status` | `onlyflags.admin` | Flags ready, queued and failed, players, statistics, overrides |
| `/onlyflags top [day\|week\|month\|all]` | `onlyflags.admin` | Top countries (default: week). Each player is counted once per day, UTC |
| `/onlyflags lookup <player\|uuid>` | `onlyflags.admin` | A player's country, its source and flag texture state |
| `/onlyflags set <player\|uuid> <CC>` | `onlyflags.admin` | Set a player's country manually |
| `/onlyflags reset <player\|uuid>` | `onlyflags.admin` | Remove a manual override |
| `/onlyflags reload` | `onlyflags.admin` | Re-read `config.yml` and retry failed flags |
| `/onlyflags menu [period]` | `onlyflags.menu` | Chest menu with each country's flag head and player count |
| `/onlyflags hide` / `show` | `onlyflags.hide` | Hide or show your own flag (everyone by default) |

`onlyflags.update` (operators by default) gets a message on join when a new version is out. `onlyflags.admin` includes all the others.

## Config
- `mineskin-api-key` - MineSkin key (optional, recommended)
- `default-country` - country for LAN, localhost and undetectable IPs, for example `PL`
- `fallback-text` - text when no texture exists yet
- `protect-flag-color` - keeps group and prefix colors from tinting the flag (default `true`; needs TAB's MiniMessage support, on by default on Paper and Folia)
- `remember-players` - remembers each player's country (UUID and country only, no IPs) for 7 days
- `pregenerate` - country codes to create at startup, for example `[PL, DE, US, GB, FR]`
- `statistics` - counts players per country for `/onlyflags top` and the menu
- `update-checker` - checks Modrinth every 12 hours

## How it works
- On join, the player's IP is resolved to a country asynchronously (api.country.is, with get.geojs.io as backup).
- The flag from flagcdn.com is scaled to an 8x8 face on a 64x64 skin and uploaded once per country to MineSkin. The texture hash is stored in `plugins/OnlyFlags/cache.properties`.
- `%onlyflags_flag%` returns a `<head_texture:HASH>` tag that TAB renders as a real player head.
- Until a country's texture is ready, or if it fails, a neutral grey head is shown so names stay aligned. Failed flags are retried every 30 minutes.
- Network and file work never runs on the main thread, and the placeholders are in-memory lookups.

## Folia
Supported (`folia-supported: true`). The plugin never uses the Bukkit scheduler and does no world, entity or location access. Errors are caught and logged, never thrown into the server.

## Privacy
- IPs are sent to the geolocation services to detect a country and are never stored.
- `players.properties` stores a UUID and a country code. `stats.properties` stores only dates, country codes and counts. `overrides.properties` and `hidden.properties` store UUIDs.
- `/onlyflags hide` only stops the flag from being displayed. Detection and anonymous counting still happen.
- The update checker sends only the plugin version to Modrinth.
- `remember-players`, `statistics` and `update-checker` can each be turned off.

## Data files
`cache.properties`, `players.properties`, `stats.properties`, `overrides.properties` and `hidden.properties` are written atomically, so a crash cannot corrupt them. They are never overwritten by updates.

## Updating
Replace the JAR and restart. When a new version adds config options, `config.yml` is rewritten with the latest layout and comments, your values are kept, and the previous file is saved as `config.old.yml`.

## Project structure
```
me.mrvoidx.onlyflags
├── OnlyFlags, PlayerListener   plugin entry point, join and quit handling
├── core/      FlagService (tracking and lookups), Settings, Background (threads)
├── flag/      FlagSkin (image to skin), TextureCache, TextureQueue (MineSkin generation)
├── player/    Players (countries, overrides, hidden flags, remembered countries)
├── stats/     Stats (daily counters), Period
├── menu/      top-countries chest menu
├── net/       GeoIp, MineSkinClient, UpdateChecker, Http
├── command/   /onlyflags command and its reports
├── papi/      PlaceholderAPI expansion
├── country/   ISO codes and names
└── storage/   atomic file helpers, UUID store, config updater
```

## Build
`mvn clean package` produces `target/OnlyFlags-<version>.jar`.

Pushing a tag such as `v1.3.0` runs the release workflow: it builds the JAR, creates the GitHub release with the matching `CHANGELOG.md` section, and publishes to Modrinth when the `MODRINTH` environment is configured.

## License
All rights reserved. See `LICENSE`.
