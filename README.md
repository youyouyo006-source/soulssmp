# SOULS

A PvP Souls plugin for Paper 1.21 servers. Every player starts with a set number of Souls, killing another player steals one, and the last Soul takes you out of the round until an admin revives you.

On top of that, every player gets a weapon ability (activated with `/ability`), can reroll it for Souls, and can turn Souls into withdrawable, redeemable Soul Shards. A small resource pack embedded in the jar gives the chat, scoreboard and Soul Shard item their pixel-art icons and textures.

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
- Each player is assigned a weapon ability. `/ability` (or `/souls ability`) activates it while the matching weapon is in their main hand, with a per-ability cooldown. The defaults are Kaboom (mace), Tidal Surge (trident), Soul Slash (sword), Arrow Volley (bow) and Whirlwind (axe).
- `/souls reroll` rolls a different ability for Souls (2 by default). The result is saved on the profile, rerolls have their own cooldown, and the cost never takes a player below 1 Soul (or `souls.minimum`, if that is higher).
- `/souls withdraw <amount>` turns Souls into Soul Shards, leaving `withdraw.minimum-remaining` Souls behind. Right-clicking a Shard turns it back into one Soul, up to the Soul limit; Shards that would go over the limit stay in the player's hand.

Profiles are keyed by UUID. Data lives in `plugins/SOULS/data/players.yml` and `plugins/SOULS/data/anti-farm.yml`, and both files are rewritten atomically after a successful change.

## Install

1. Build the jar (see below) or grab `SOULS-1.1.0.jar` from the [v1.1.0 release](https://github.com/youyouyo006-source/soulssmp/releases/tag/v1.1.0).
2. Drop it into your server's `plugins/` folder.
3. Start the server once. `plugins/SOULS/config.yml` is created from the bundled defaults.
4. Edit the config and run `/souls reload` (or restart).

Built and tested against Paper 1.21.11 and Java 21. Other server versions and forks (Spigot, older Paper) have not been tested.

`PlaceholderAPI` and `Skript` do not need to be installed. If they are present when SOULS enables, the matching hook is registered. If a hook fails to load, the error is logged and SOULS keeps running.

## Commands

| Command | Permission | What it does |
| --- | --- | --- |
| `/souls` | `souls.use` | Show your Souls, rank and ability. |
| `/ability` | `souls.ability` | Activate your assigned weapon ability (the matching weapon must be in your main hand). |
| `/souls ability` | `souls.ability` | Same as `/ability`. |
| `/souls reroll` | `souls.reroll` | Roll a new random ability for Souls. |
| `/souls withdraw <amount>` | `souls.withdraw` | Turn Souls into Soul Shards. |
| `/souls top [page]` | `souls.top` | Open the leaderboard GUI, or a chat page if the GUI is disabled. |
| `/souls top chat [page]` | `souls.top` | Always print the leaderboard in chat. Works from console. |
| `/souls check <player>` | `souls.check` | Show another player's Souls, rank, ability and elimination state. |
| `/souls give <player> <amount>` | `souls.give` | Add Souls, clamped to the maximum. |
| `/souls set <player> <amount>` | `souls.set` | Set Souls to an exact value inside the configured limits. Setting a non-eliminated player to `0` eliminates them. |
| `/souls revive <player>` | `souls.revive` | Clear elimination, restore the saved game mode or pardon the SOULS ban, and grant `souls.revive` Souls. |
| `/souls reload` | `souls.reload` | Reload `config.yml` and restart or re-send the resource pack from the new settings. |
| `/souls help` | `souls.use` | List the commands you can use. |

`/ability`, `/souls ability`, `/souls reroll`, `/souls withdraw` and the `souls.redeem` permission (for right-clicking a Soul Shard) default to true. `souls.admin` is a parent permission for `souls.give`, `souls.set`, `souls.revive` and `souls.reload`. `souls.use`, `souls.top` and `souls.check` default to true; the admin nodes default to op. `/soul` works as an alias for `/souls`.

Player names are matched against stored profiles, so the target has to have joined the server at least once. Offline players can be checked, given Souls, set, and revived from the console.

## Abilities and Soul Shards

**Abilities.** Each entry in `abilities.entries` has an id (the config key), a display `name`, an `icon`, a `weapon`, a `cooldown-seconds`, a `type`, and the tuning values used by that type:

| Type | Weapons it is usually paired with | Tuning values |
| --- | --- | --- |
| `KABOOM` | `MACE` | `damage`, `radius`, `range`, `knockback` |
| `TIDAL_SURGE` | `TRIDENT` | `power` |
| `SOUL_SLASH` | `SWORD` | `damage`, `range`, `knockback` |
| `ARROW_VOLLEY` | `BOW` | `count`, `power`, `damage` |
| `WHIRLWIND` | `AXE` | `damage`, `radius`, `knockback` |

`KABOOM` ray-traces the block or entity you are looking at and blasts that spot with explosion particles, sound, area damage and knockback. `TIDAL_SURGE` launches you forward. `SOUL_SLASH` hits entities in a cone in front of you. `ARROW_VOLLEY` fires a fan of arrows that cannot be picked up. `WHIRLWIND` hits everything around you. Targeting only affects other living entities, never the caster, armor stands or spectators, and the explosion is visual plus area damage only, so abilities never break blocks.

Defining `abilities.entries` replaces the whole bundled list, so you can add your own abilities or remove ones you do not want. A profile whose saved ability was removed is given `abilities.default` on join and on `/souls reload`. A reroll needs at least two abilities to choose from.

**Soul Shards.** `/souls withdraw <amount>` converts whole numbers of Souls into Soul Shards (up to `withdraw.max-amount` per command). The item is an `ECHO_SHARD`, renamed and re-textured through the bundled resource pack's `souls:soul_shard` item model. Every Shard is tagged in its persistent data container; only tagged Shards can be redeemed, and they cannot be used as a crafting ingredient. Right-clicking while holding Shards redeems one Soul per Shard. If the Soul cap only leaves room for some of the stack, the redeemed part is consumed and the rest stays in hand. Shards that do not fit in the inventory when withdrawing are dropped at the player's feet. Set `withdraw.redeem: false` to turn redemption off.

## Resource pack and icons

`SOULS-1.1.0.jar` contains `souls-resourcepack.zip` at its root. It is built from `src/main/resourcepack/` by the Gradle `resourcePackZip` task and contains:

- A `souls:icons` bitmap font with eight pixel-art glyphs: `:mace:`, `:trident:`, `:sword:`, `:bow:`, `:axe:`, `:kaboom:`, `:soul:` and `:shard:`.
- The `souls:soul_shard` item model and its 16×16 crystal texture.

Icon tokens can be used anywhere colours work: messages, the scoreboard, the leaderboard GUI and announcements. They are written as `:name:` in the config and turned into glyphs from the bundled font when the text is rendered. `%icon%` in the ability and redeem messages is filled with the matching token automatically.

By default the plugin serves the zip itself on `resource-pack.bind-address` and `resource-pack.port` (`0.0.0.0:8123`) at `/souls-pack.zip`, and sends that URL with the pack's SHA-1 hash when a player joins and whenever `/souls reload` runs. Only `GET` and `HEAD` are answered; other paths return 404. Players need to be able to reach the port, so open it in your firewall or forward it if the server is behind NAT.

If you would rather host the file elsewhere (for example an HTTPS object store or a reverse proxy), set `resource-pack.public-url` to the full URL of an identical copy of the zip. The plugin still sends the SHA-1 of its bundled zip, so the file at that URL must match byte for byte. The built-in server is not started while `public-url` is set. `public-host` overrides the hostname used in the built-in URL for players who connect through a different address than the one in the server list.

If a player declines the pack while `force: false`, the glyph characters have no texture on their client and show as missing-glyph boxes. Set `resource-pack.force: true` if you want clients to be required to accept it. Setting `resource-pack.enabled: false` stops the built-in server and skips sending the pack; the `:name:` tokens in messages then render as those same boxes, so only disable it if you supply the icons some other way.

## Configuration

The bundled `config.yml` documents every key. A few things worth knowing:

- **Reloads are strict.** Unknown keys are ignored, but a malformed or out-of-range value fails the whole reload and the previous settings and messages stay active. Missing keys fall back to the bundled defaults, so 1.0 configs keep working and pick up the new `abilities`, `withdraw` and `resource-pack` sections automatically. `config-version` is now `2`.
- **Soul limits on reload.** Changing `souls.minimum` or `souls.maximum` clamps existing balances into the new range. The eliminated flag is kept even if a raised minimum brings a stored `0` up to a positive number.
- **Elimination needs `souls.minimum: 0`.** Kills cannot take a player below the minimum, and `/souls set` refuses values outside the limits. The default is `0`.
- **Ban mode and other plugins.** SOULS only pardons profile bans whose source is `SOULS`. A ban issued by an admin or another plugin is left alone. Switching from ban to spectator mode pardons stale SOULS bans for non-eliminated or no-longer-banned profiles on reload and on startup.
- **Ability settings.** `abilities.default` is the fallback ability; `abilities.reroll.cost`, `cooldown-seconds` and `avoid-same` tune rerolls. Reroll cooldowns are kept in memory, so they reset on restart. Ability cooldowns reset when the player leaves.
- **Withdraw settings.** `withdraw.minimum-remaining` is the balance that has to stay after a withdrawal (raised to `souls.minimum` if that is higher). `withdraw.max-amount` caps a single withdrawal. `withdraw.item.material`, `name`, `lore` and `item-model` change the Shard item; leave `item-model` empty to use the material's normal texture.
- **Resource pack settings.** See [Resource pack and icons](#resource-pack-and-icons).
- **Scoreboard lines** are rendered as team prefixes, so each line can be up to 64 characters. Up to 15 lines. Set `scoreboard.enabled: false` to turn the sidebar off.
- **Announcements** are action bar messages, one frame per `interval-ticks`, shown to `SERVER`, `WORLD` or `NEARBY` players. Announcements are queued, so a kill and an elimination triggered together play one after the other instead of overwriting each other.
- **Particles** are resolved on startup and reload. Only particles that take no extra data (for example `SCULK_SOUL`, `SMOKE`, `SOUL`) can be used; anything else is logged and skipped. Sound keys are vanilla namespaced IDs such as `entity.experience_orb.pickup`; `minecraft:` is optional. Unknown names are logged and that sound is skipped.
- **Colours** use `&` codes and `&#RRGGBB` hex. The same format works in messages, the scoreboard, the GUI and announcement frames.

### Message and announcement placeholders

| Where | Placeholders |
| --- | --- |
| Scoreboard lines | `%souls%` `%max%` `%min%` `%rank%` `%damage_bonus%` `%player%` `%ability%` `%ability_name%` `%ability_id%` `%ability_icon%` |
| Kill announcements | `%killer%` `%victim%` `%amount%` `%killer_souls%` `%victim_souls%` |
| Elimination announcements | `%victim%` `%killer%` (only set for an online PvP elimination) |
| Revive announcements | `%player%` `%souls%` |
| Kill / death messages | `%killer%` `%victim%` `%amount%` `%killer_souls%` `%victim_souls%` `%max%` |
| Leaderboard GUI entry | `%rank%` `%player%` `%souls%` `%damage_bonus%` `%status%` `%ability%` |

Ability and redeem messages also fill `%ability%`, `%icon%`, `%weapon%`, `%time%`, `%cost%`, `%required%`, `%amount%`, `%max%` and `%souls%` where they apply. Death messages are set with Paper's `PlayerDeathEvent#deathMessage`. If another plugin also replaces that message at a higher priority, that plugin wins.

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
| `%souls_ability%` | Display name of the player's ability (the default ability's name if the profile has none) |
| `%souls_ability_id%` | Ability id, for example `kaboom` |
| `%souls_ability_icon%` | Icon name used by the ability, for example `mace` |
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

The plugin jar is written to `build/libs/SOULS-1.1.0.jar` (the `-sources` jar next to it is just the source code). Building also runs the `resourcePackZip` task, which packs `src/main/resourcepack/` into `souls-resourcepack.zip` and embeds it in the jar. `test` runs 77 JUnit 5 tests covering config merging and validation (including abilities, withdrawal, resource pack settings and 1.0 config fallback), YAML persistence, anti-farm cooldowns, the Soul transaction rules (kills, rerolls, withdrawals and redemptions), text and icon formatting, and the resource pack HTTP server and embedded zip. Those tests do not need a Minecraft server.

## What has and has not been tested

Tested:

- `gradle clean test build` on Windows with JDK 21.0.5 and Gradle 8.14.3 (the version the wrapper pins): 77 tests, all passing.
- The built jar on a Paper 1.21.11 server (build 133, offline mode), alone and with PlaceholderAPI 2.12.3 and Skript 2.17.2 installed. Both hooks loaded, the `souls` expansion registered and the bundled particles and sounds resolved without warnings.
- Loading a 1.0 `config.yml`: the new sections were filled from the bundled defaults, existing profiles were given the default ability on disk, and `/souls check` showed it.
- Console commands against two seeded profiles: `/souls help`, `/souls top`, `/souls top chat`, `/souls check`, `/souls give`, `/souls set`, `/souls revive` and `/souls reload`. This covered the Soul cap, the positive-amount and range errors, the unknown-player replies, elimination through `/souls set <player> 0`, the still-eliminated note when Souls were added back, revive, leaderboard order and the resulting `players.yml`.
- `/souls reload` with a deliberately invalid `config.yml`: the command reported the error, and a PlaceholderAPI placeholder confirmed the old value was still active. The pack server also kept serving on its old port after a rejected reload.
- Resource pack serving: `GET /souls-pack.zip` returned 200 with `application/zip`, `Cache-Control: no-store` and the same SHA-1 as the embedded zip; `HEAD` returned 200 with the same length; other paths returned 404; `POST` returned 405 with `Allow: GET, HEAD`. Moving the port, disabling `resource-pack.enabled` and restoring the default config through `/souls reload` each started or stopped the server as expected, and stopping the server released the port.
- `/souls ability` and `/ability` (and `/souls reroll`, `/souls withdraw`) from the console, which replied with the players-only message.
- `%souls_max%`, `%souls_min%`, `%souls_damage_bonus%` and `%souls_top_<n>_name%` / `_souls%` through `/papi parse`. `%souls_ability%` is covered by the unit tests only, because `/papi parse` needs an online player.
- `scripts/souls-example.sk` parsed and reloaded in Skript 2.17.2 with no errors, which confirms the registered syntaxes were accepted.

Not tested with live players:

- No Minecraft client connected during the smoke tests. These paths are covered by unit tests and code review only: PvP kills and the damage bonus in a real fight, death messages, action bar announcements, spectator mode and game mode restore after respawn, ban mode at pre-login and in the profile ban list, sidebar scoreboard rendering, leaderboard GUI clicks and drag cancellation, join/quit handling, and Skript expression values at runtime.
- Ability effects in a real fight: damage, knockback, cooldown messages, the main-hand weapon check, disk persistence of the rolled ability and the per-player reroll cooldown were checked through unit tests, not with a connected player.
- `/souls reroll`, `/souls withdraw` and right-click redemption with a real inventory: stack handling, overflow Shards dropping at the player's feet, the crafting guard, the partial redemption path at the Soul cap, and the scoreboard update after redeeming.
- The resource pack in a real client: the pack prompt, loading the `souls:icons` font, icon alignment, the `souls:soul_shard` item model and texture, and the missing-glyph look when the pack is declined.
- There is no database or cross-server sync. Each server keeps its own `players.yml` and `anti-farm.yml`; if you run a network of servers, they will drift apart.

Do a two-player check on a staging server before using it on a live world, especially if you choose ban mode.

## Notes for anyone editing the code

- `SoulService` owns every read and write of Soul data. Mutating methods are synchronized and save once per transaction, so a kill transfer can't persist only the killer's half.
- `ConfigLoader` returns an immutable `Settings` record and a `Messages` snapshot; reloads swap both only after the whole file parses cleanly. `Material` validation is passed in by `ConfigManager` so plain JVM tests do not touch Paper's item registry.
- `EliminationHandler` schedules game mode changes and bans for the next tick because kills, respawns and commands are still mid-flight when they are triggered.
- `AbilityService` runs the weapon abilities and keeps per-player cooldowns; `AbilityMath` holds the shared cone, falloff and angle helpers. `AbilityService` cooldowns are cleared on quit, reload and disable.
- `SoulShardFactory` is the only place that builds or consumes Shards; they carry a `souls:soul_shard` persistent data tag. `ShardListener` handles right-click redemption and blocks Shards in crafting recipes.
- `ResourcePackService` loads `souls-resourcepack.zip` from the plugin classpath, hashes it with SHA-1 and starts `ResourcePackServer` (JDK `com.sun.net.httpserver`) unless `public-url` is set. The zip is regenerated by the `resourcePackZip` Gradle task; run a build after editing anything in `src/main/resourcepack/`.
- Icon tokens `:mace:` through `:shard:` are replaced in `Text.component` with private-use glyphs U+E000 to U+E007 from the `souls:icons` font. The order in `Text.ICON_NAMES` must match `src/main/resourcepack/assets/souls/font/icons.json` and the 64×8 `icons.png` sheet.
- The optional hooks live behind `PluginHook` and are loaded by class name from `SoulsPlugin` only when the other plugin is present. The main code has no compile-time reference to PlaceholderAPI or Skript classes.
- Use `/souls reload` or a full server restart when updating the plugin. Plugin-manager hot reloads create a new class loader and are not supported, particularly for the Skript syntaxes.
