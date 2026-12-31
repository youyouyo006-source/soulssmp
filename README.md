# SOULS

A PvP Souls plugin for Paper 1.21 servers. Every player starts with a set number of Souls, killing another player steals one, and the last Soul takes you out of the round until an admin revives you.

Built for Java 21 and Paper 1.21.11. PlaceholderAPI and Skript are optional; the plugin runs without them.

**License:** All rights reserved. See [LICENSE](LICENSE) for the full notice.

## Plugin ideas and development

Have an idea for a plugin, or need a developer for your Minecraft server? Message me on Discord: `bacicly`

For bugs and feature requests in SOULS, opening an issue on this repo works too.

## How it works

- A new player gets `souls.starting` Souls (10 by default).
- A PvP kill moves `souls.per-kill` Souls (1 by default) from the victim to the killer. The amount actually moved is clamped so the victim never drops below `souls.minimum` and the killer never goes above `souls.maximum`.
- No transfer happens when the victim is already at the minimum, the killer is at the maximum, or the same killer has taken Souls from the same victim within `souls.pair-cooldown-seconds` (30 minutes by default). The cooldown is per killer/victim pair and is written to disk, so restarting does not reset it. Set it to `0` to turn it off.
- Hitting 0 Souls marks the player as eliminated. With `elimination.mode: spectator` they are put into spectator mode and their previous game mode is stored so it can be restored. With `elimination.mode: ban` they are banned through Paper's profile ban list with the source set to `SOULS`, and login is also blocked in `AsyncPlayerPreLoginEvent` as a fallback.
- Elimination only ends with `/souls revive`. Giving an eliminated player Souls, or setting their balance back above 0, does not clear the flag; the admin gets a reminder that a revive is still needed.
- Each Soul adds `strength.damage-per-soul` bonus damage (0.1 by default) to damage dealt by the player, melee or projectile, capped at `strength.max-damage-bonus`. Set `damage-per-soul` to `0` to disable it.

Profiles are keyed by UUID. Data lives in `plugins/SOULS/data/players.yml` and `plugins/SOULS/data/anti-farm.yml`, and both files are rewritten atomically after a successful change.

## Install

1. Build the jar (see below) or grab `build/libs/SOULS-1.0.0.jar`.
2. Drop it into your server's `plugins/` folder.
3. Start the server once. `plugins/SOULS/config.yml` is created from the bundled defaults.
4. Edit the config and run `/souls reload` (or restart).

Built and tested against Paper 1.21.11 and Java 21. Other server versions and forks (Spigot, older Paper) have not been tested.

`PlaceholderAPI` and `Skript` do not need to be installed. If they are present when SOULS enables, the matching hook is registered. If a hook fails to load, the error is logged and SOULS keeps running.

## Commands

| Command | Permission | What it does |
| --- | --- | --- |
| `/souls` | `souls.use` | Show your Souls and rank. |
| `/souls top [page]` | `souls.top` | Open the leaderboard GUI, or a chat page if the GUI is disabled. |
| `/souls top chat [page]` | `souls.top` | Always print the leaderboard in chat. Works from console. |
| `/souls check <player>` | `souls.check` | Show another player's Souls, rank and elimination state. |
| `/souls give <player> <amount>` | `souls.give` | Add Souls, clamped to the maximum. |
| `/souls set <player> <amount>` | `souls.set` | Set Souls to an exact value inside the configured limits. Setting a non-eliminated player to `0` eliminates them. |
| `/souls revive <player>` | `souls.revive` | Clear elimination, restore the saved game mode or pardon the SOULS ban, and grant `souls.revive` Souls. |
| `/souls reload` | `souls.reload` | Reload `config.yml`. |
| `/souls help` | `souls.use` | List the commands you can use. |

`souls.admin` is a parent permission for `souls.give`, `souls.set`, `souls.revive` and `souls.reload`. `souls.use`, `souls.top` and `souls.check` default to true; the admin nodes default to op. `/soul` works as an alias for `/souls`.

Player names are matched against stored profiles, so the target has to have joined the server at least once. Offline players can be checked, given Souls, set, and revived from the console.

## Configuration

The bundled `config.yml` documents every key. A few things worth knowing:

- **Reloads are strict.** Unknown keys are ignored, but a malformed or out-of-range value fails the whole reload and the previous settings and messages stay active. Missing keys fall back to the bundled defaults, so old configs keep working when new options are added.
- **Soul limits on reload.** Changing `souls.minimum` or `souls.maximum` clamps existing balances into the new range. The eliminated flag is kept even if a raised minimum brings a stored `0` up to a positive number.
- **Elimination needs `souls.minimum: 0`.** Kills cannot take a player below the minimum, and `/souls set` refuses values outside the limits. The default is `0`.
- **Ban mode and other plugins.** SOULS only pardons profile bans whose source is `SOULS`. A ban issued by an admin or another plugin is left alone. Switching from ban to spectator mode pardons stale SOULS bans for non-eliminated or no-longer-banned profiles on reload and on startup.
- **Scoreboard lines** are rendered as team prefixes, so each line can be up to 64 characters. Up to 15 lines. Set `scoreboard.enabled: false` to turn the sidebar off.
- **Announcements** are action bar messages, one frame per `interval-ticks`, shown to `SERVER`, `WORLD` or `NEARBY` players. Announcements are queued, so a kill and an elimination triggered together play one after the other instead of overwriting each other.
- **Particles** are resolved on startup and reload. Only particles that take no extra data (for example `SCULK_SOUL`, `SMOKE`, `SOUL`) can be used; anything else is logged and skipped. Sound keys are vanilla namespaced IDs such as `entity.experience_orb.pickup`; `minecraft:` is optional. Unknown names are logged and that sound is skipped.
- **Colours** use `&` codes and `&#RRGGBB` hex. The same format works in messages, the scoreboard, the GUI and announcement frames.

### Message and announcement placeholders

| Where | Placeholders |
| --- | --- |
| Scoreboard lines | `%souls%` `%max%` `%min%` `%rank%` `%damage_bonus%` `%player%` |
| Kill announcements | `%killer%` `%victim%` `%amount%` `%killer_souls%` `%victim_souls%` |
| Elimination announcements | `%victim%` `%killer%` (only set for an online PvP elimination) |
| Revive announcements | `%player%` `%souls%` |
| Kill / death messages | `%killer%` `%victim%` `%amount%` `%killer_souls%` `%victim_souls%` `%max%` |
| Leaderboard GUI entry | `%rank%` `%player%` `%souls%` `%damage_bonus%` `%status%` |

Death messages are set with Paper's `PlayerDeathEvent#deathMessage`. If another plugin also replaces that message at a higher priority, that plugin wins.

## PlaceholderAPI

When PlaceholderAPI is installed, the `souls` expansion is registered with these placeholders:

| Placeholder | Returns |
| --- | --- |
| `%souls_souls%` | Player's Souls (`0` if they have no profile) |
| `%souls_rank%` | Leaderboard rank (`0` if no profile) |
| `%souls_eliminated%` | `true` or `false` |
| `%souls_status%` | The configured active or eliminated status text |
| `%souls_damage_bonus%` | Current damage bonus, formatted to two decimals |
| `%souls_max%`, `%souls_min%` | Configured limits |
| `%souls_top_<position>_name%` | Name at that leaderboard position, empty if out of range |
| `%souls_top_<position>_souls%` | Souls at that position, empty if out of range |
| `%souls_top_<position>_uuid%` | UUID at that position, empty if out of range |

## Skript

When Skript is installed, SOULS registers three read-only syntaxes:

- `souls of %player%` / `%player%'s souls` returns an integer.
- `souls rank of %player%` / `%player%'s souls rank` returns an integer.
- `%player% is eliminated` / `%player% isn't eliminated` returns a boolean.

They only read values. Change Souls through the `/souls` commands so the plugin's saves, scoreboard updates and elimination handling stay in sync. See `scripts/souls-example.sk` for a small script that uses all three. The syntaxes are registered through Skript's legacy `Skript.registerExpression` / `Skript.registerCondition` methods because they still work in Skript 2.17.2.

## Build and test

Requires JDK 21. The Gradle wrapper downloads Gradle 8.14.3 on first run, and the build resolves Paper, PlaceholderAPI and Skript from their Maven repositories.

```
# Windows
gradlew.bat test
gradlew.bat build

# Linux / macOS
./gradlew test
./gradlew build
```

The plugin jar is written to `build/libs/SOULS-1.0.0.jar` (the `-sources` jar next to it is just the source code). `test` runs 54 JUnit 5 tests covering config merging and validation, YAML persistence, anti-farm cooldowns, the Soul transaction rules and text formatting. Those tests do not need a Minecraft server.

## What has and has not been tested

Tested:

- `gradle clean test build` on Windows with JDK 21.0.5 and Gradle 8.14.3 (the version the wrapper pins): 54 tests, all passing.
- The built jar on a Paper 1.21.11 server (build 133, offline mode), alone and with PlaceholderAPI 2.12.3 and Skript 2.17.2 installed. Both hooks loaded, the `souls` expansion registered and the bundled particles and sounds resolved without warnings.
- Console commands against two seeded profiles: `/souls help`, `/souls top`, `/souls top chat`, `/souls check`, `/souls give`, `/souls set`, `/souls revive` and `/souls reload`. This covered the Soul cap, the positive-amount and range errors, the unknown-player replies, elimination through `/souls set <player> 0`, the still-eliminated note when Souls were added back, revive, leaderboard order and the resulting `players.yml`.
- `/souls reload` with a deliberately invalid `config.yml`: the command reported the error, and a PlaceholderAPI placeholder confirmed the old value was still active.
- `%souls_max%`, `%souls_min%`, `%souls_damage_bonus%` and `%souls_top_<n>_name%` / `_souls%` through `/papi parse`.
- `scripts/souls-example.sk` parsed and reloaded in Skript 2.17.2 with no errors, which confirms the registered syntaxes were accepted.

Not tested with live players:

- No Minecraft client connected during the smoke tests. These paths are covered by unit tests and code review only: PvP kills and the damage bonus in a real fight, death messages, action bar announcements, spectator mode and game mode restore after respawn, ban mode at pre-login and in the profile ban list, sidebar scoreboard rendering, leaderboard GUI clicks and drag cancellation, join/quit handling, and Skript expression values at runtime. Do a two-player check on a staging server before using it on a live world, especially if you choose ban mode.
- There is no database or cross-server sync. Each server keeps its own `players.yml` and `anti-farm.yml`; if you run a network of servers, they will drift apart.

## Notes for anyone editing the code

- `SoulService` owns every read and write of Soul data. Mutating methods are synchronized and save once per transaction, so a kill transfer can't persist only the killer's half.
- `ConfigLoader` returns an immutable `Settings` record and a `Messages` snapshot; reloads swap both only after the whole file parses cleanly.
- `EliminationHandler` schedules game mode changes and bans for the next tick because kills, respawns and commands are still mid-flight when they are triggered.
- The optional hooks live behind `PluginHook` and are loaded by class name from `SoulsPlugin` only when the other plugin is present. The main code has no compile-time reference to PlaceholderAPI or Skript classes.
- Use `/souls reload` or a full server restart when updating the plugin. Plugin-manager hot reloads create a new class loader and are not supported, particularly for the Skript syntaxes.
