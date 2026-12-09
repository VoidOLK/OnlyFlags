# OnlyFlags

Displays players' country flags as custom Minecraft heads in TAB. Author: MrVoidx.

## Requirements
- Paper / Spigot / Folia 1.21+, Java 21
- PlaceholderAPI
- TAB (any version that supports `<head_texture:...>`, i.e. TAB 5.3+ / 6.x)
- **Heads only render on a 1.21.9+ server with 1.21.9+ clients** (Minecraft "object components").

## Folia
Fully supported (`folia-supported: true`). OnlyFlags never uses the Bukkit scheduler or touches worlds, entities or locations: all HTTP and image work runs on its own daemon threads, and `%onlyflags_flag%` is a lock-free in-memory lookup that is safe to call from any thread. Errors are caught and logged, never thrown into the server.

## Install
1. Drop `OnlyFlags-1.1.1.jar` into `plugins/` (PlaceholderAPI and TAB must be installed).
2. (Recommended) Put a free MineSkin API key in `plugins/OnlyFlags/config.yml`
   (`mineskin-api-key`, get one at https://account.mineskin.org/keys).
3. In TAB's `config.yml`, use the placeholder in the tablist name:
   ```yaml
   tablist-name-formatting:
     enabled: true
   ```
   and in `groups.yml` / `config.yml`:
   ```yaml
   tabprefix: "%onlyflags_flag% "
   ```
4. Optional: `/tab reload` after editing TAB's config.

## How it works
- On join, the player's IP is resolved to a country (api.country.is), asynchronously.
- The flag (flagcdn.com) is scaled to an 8x8 face on a 64x64 skin and uploaded **once per country**
  to MineSkin. The texture hash is stored in `plugins/OnlyFlags/cache.properties`.
- `%onlyflags_flag%` returns `<head_texture:HASH>`, which TAB renders as a real player-head object.
- Until a country's texture is ready (or if it fails), a neutral grey "?" head is shown, so names stay aligned.
- Flags that failed are retried automatically every 30 minutes (players already online get them without rejoining).
- MineSkin 429s are honoured (Retry-After); requests are sent one at a time, 3 s apart, never on the main thread.

## Config
- `mineskin-api-key` - MineSkin key (optional, recommended)
- `default-country` - country for LAN/localhost/unknown IPs (e.g. `PL`), empty = grey head
- `fallback-text` - text when no texture exists at all yet (default empty)
- `pregenerate` - list of country codes to create at startup, e.g. `[PL, DE, US, GB, FR]` (default empty)
- `remember-players` - remembers each player's country (UUID -> country, no IPs) for 7 days in `players.properties` (default `true`)
- `protect-flag-color` - keeps group/prefix colors from tinting the flag (default `true`; needs TAB's MiniMessage support, on by default on Paper/Folia)

## Commands
- `/onlyflags status` - flags ready, queued, failed, players tracked, API key state
- `/onlyflags reload` - re-reads `config.yml` and retries failed flags immediately
- Permission: `onlyflags.admin` (default: op)

## Country lookup
Two free providers are tried in order (api.country.is, then get.geojs.io). A provider that fails is skipped for 5 minutes, so a dead one never slows down joins.

## Build
`mvn clean package` -> `target/OnlyFlags-1.1.1.jar`

The included GitHub Actions workflow (`.github/workflows/build.yml`) does the same on every push and uploads the JAR as a build artifact.

## License
All rights reserved. See `LICENSE`.
