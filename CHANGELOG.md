# Changelog

## 1.3.0 - 2026-12-25

### Fixed

- **Folia: a player could freeze until the server restarted** when they were teleported into a world while it was being unloaded. VWorld now refuses to teleport into a world that is unloading, and checks for players, including those still on the way in, again right before closing the world.
- **A player could hang on the loading screen** when they logged in to a world while it was being unloaded (Paper and Folia). The world now stays open until the login is done. If a big world is still saving after 15 seconds, the player is asked to try again instead of being let in.
- **Folia: `/vworld portal ... close` had no effect.** Folia never fires the event VWorld relied on. The gate now works on the portal block itself, and it also stops players who ride through a portal or throw an ender pearl into it.
- **Folia 1.21.4 to 1.21.8: a new Void world could get a spawn far away from its platform**, so players fell into the void. If you have such a world, run `/vworld world <world> spawn set 0 60 0`.
- `/vworld world <world> delete` moved players out of worlds VWorld does not manage before it refused. It now refuses first.
- `/vworld trash purge 1 confirm` run twice deleted two different worlds. A number now always means the entry from your last list.
- Deleting a world failed when `plugins/` is on another disk than the worlds. The folder is now copied, and the original is only deleted once the copy is complete and recorded.
- On 26.x, deleting a world could move a different folder of the same name to the trash.
- A world whose unload was cancelled by another plugin disappeared from the list of loaded worlds.
- A small memory leak: finished starter-platform tasks were kept until shutdown.

### Added

- World types `flat`, `nether` and `end`, with a safe spawn in new Nether and End worlds.
- Optional seed: `/vworld create <name> <type> [seed]`.
- `/vworld import` accepts a world folder that is not loaded, and loads it.
- Folia 26.x: a 1.21 world folder is converted when you import it, as on Paper.
- API: `createWorld(String, WorldKind, long)`, and the new `WorldKind` values.
- `livetest/`: a test that starts a real server and joins it with a real player.

### Changed

- `messages.yml` version 9. Only lines you never edited are updated.
- `worlds.yml` uses `registry-version: 2` once it holds a flat, nether or end world. VWorld 1.2.5 and older refuse such a file, so delete those worlds before you downgrade.
- Deleting and restoring worlds no longer touches files on a server thread, so a large world causes no lag.
- The jar is now reproducible: the same source gives the same SHA-256.
- `WorldManager` was split up: folder lookup, trash, spawns and import checks have their own classes.

## 1.2.5 - 2026-12-16

### Fixed

- `plugin.yml` contained a UTF-8 byte-order mark. Paper's main loader tolerated it, but tools that parse the plugin description through a Reader saw the first key as `\uFEFFname`, producing `Invalid plugin.yml` and `No name field found in plugin.yml` (for example from PlugManX). The BOM was removed; no code changed.

## 1.2.4 - 2026-12-15

### Fixed

- Folia world unloading no longer blocks a tick thread: region saves, the Moonrise flush and level-data persistence run asynchronously, and only the final close/remove step returns to the global region. Saving unloads use the asynchronous path on every supported Folia line (the previous asynchronous path only covered 1.21.4-1.21.8).
- Teleport commands and the public API hand player teleports to the target player's entity scheduler instead of a world region.
- Region-scheduled starter-platform work is tracked and cancelled when the plugin is disabled.
- World folders are resolved case-insensitively as a fallback, so a Folia 26.x world created as `MyWorld` (stored as `myworld`) can still be deleted or restored on case-sensitive file systems.
- Status values embedded in messages (Loaded/Unloaded/Yes/No/Unavailable/EXTERNAL/?) come from `messages.yml` instead of hardcoded English.

### Changed

- World spawn, difficulty, GameRules and time are handled consistently as global-region data, while block-level work stays on the region that owns the blocks. Lowering a floating Void spawn now checks the blocks on the region thread and applies the spawn change on the global region thread.
- Documentation that still described the Folia bridge as experimental or configurable was updated.

### Notes

- Paper 1.21.1 was re-tested live for this release. The Folia unload changes have not been re-run on Folia yet; Folia certification must repeat the bridge cycle before 1.2.4 is considered Folia-certified.

## 1.2.3 - Folia bridge is a core feature, threading and API hardening

- The Folia world bridge is now a core part of VWorld on the Folia builds it supports (1.21.4-1.21.11 and 26.1.2-26.3). It is always active and cannot be disabled from `config.yml`; the `settings.experimental-folia-bridge` key was removed from the bundled configuration and is ignored if an older file still contains it. It remains inert on Paper and refused on every other Folia version.
- `/vworld import` now uses the scheduled asynchronous import path instead of touching the live world map and `worlds.yml` on the command thread.
- Tab completion no longer reads the world map, the trash directory or the player list on every keystroke: those snapshots are built on the server thread and refreshed on the global region thread with a short TTL.
- Portal access changes now mutate `config.yml` only on the global region thread, and the portal events read volatile cached flags instead of the shared configuration object from region threads.
- Delete joins the same trash guard as restore and purge, so a concurrent purge can no longer delete a world between its folder move and its metadata write.
- Public API: added `restoreTrashEntryAsync` and `purgeTrashEntryAsync` default methods; VWorld schedules restore on the lifecycle thread and runs purge on the async scheduler.
- `ConfigEditor` only edits the requested key inside `settings:`, never a same-named key in another section.
- A completely unparsable `messages.yml` is now left untouched (bundled defaults are served in memory) instead of being rewritten from defaults.
- A preset rollback that cannot restore an unreadable previous value now reports an incomplete rollback instead of claiming success.
- Pending global and async tasks are cancelled when the plugin is disabled.
- The VWorld API service is only registered when no other plugin already provides it.

## 1.2.2 - Folia bridge enabled by default

- The experimental Folia world bridge is now enabled by default on the Folia builds it supports (1.21.4-1.21.11 and 26.1.2-26.3). Create/load/unload/import/delete and restart auto-load work out of the box there, with no configuration change. `settings.experimental-folia-bridge: false` keeps the previous opt-out behavior, and the bridge remains inert on Paper and refused on every other Folia version.
- Updated the startup messages, `config.yml` comments and README to describe the new default and how to disable it.

## 1.2.1 - audit fixes

- Void platform: the region task is now scheduled for the chunk it actually touches (Paper's `RegionScheduler` takes chunk coordinates, not block coordinates). On Folia this prevents writing platform blocks from a region that does not own them.
- Existing Void worlds: a spawn floating above the new platform is lowered onto it when the column between them is still completely air, so entering an upgraded world no longer drops a player from y=90. Builds are never bypassed.
- `delete` is now one shared operation for the command and the public API: occupants are moved to the primary world, the world is unloaded with retries, and the folder goes to the trash. `VWorldApi.deleteWorld` therefore behaves exactly like `/vworld world <world> delete` instead of refusing loaded worlds.
- `VWorldApi.importWorld` and `create/load/unload/teleport` now always run their world access on the platform lifecycle thread instead of the ForkJoin common pool (`CraftServer`'s world map is not thread-safe on Paper).
- `VWorldApi.teleportPlayer` resolves the world and reads its spawn on the owning thread before the async teleport, so it is safe from any caller thread.
- Trash: `purge` deletes the world tree on the async scheduler instead of blocking a server tick; restore and purge are serialised by an internal guard. The numeric list selector now lives in `TrashStore`, so the API accepts it too. Metadata from a newer trash schema is treated as a legacy entry instead of being guessed, and an invalid recorded path reports a proper invalid-target error instead of a generic one.
- `messages.yml` version 8: polished world-name hint and delete fallback, adopted only when the line still matches the version-7 default. The upgrade is now postponed when the backup cannot be written, and the file is saved through an atomic replacement.
- `config.yml` platform migration is written through a temporary file and atomic replacement.
- Folia bridge: version matching is now whole-component (`26.20` no longer matches `26.2`, `1.21.40` no longer matches `1.21.4`), and the 1.21.x spawn-ticket loop resolves its constructor and method once instead of 16,641 times.
- `WorldManager` world-name snapshots keep their case-insensitive comparison (`Set.copyOf` was losing it), auto-load skips registered worlds whose folder is missing instead of logging a stack trace, and platform scheduling can no longer turn a successful create/load into a reported failure.
- Tab completion for the hidden flat commands now offers the right worlds (`unload`, `teleport` and `difficulty` use loaded worlds; `delete` includes loaded worlds because delete unloads them).
- Documentation: corrected the End-gateway and Folia-bridge comments, the world-name hint, the stale delete bullet and the compatibility version line.

## 1.2.0 - starter platform and grouped commands

- Added a **3×3 bedrock starter platform** at `0, 59, 0` to every Void world, with the spawn point at `0, 60, 0`. It is drawn by the Void generator while a chunk generates and re-ensured when a Void world loads, but only where the slice is still entirely air, so existing builds are never overwritten. Block, radius and Y are configurable under `settings.void-platform`; `enabled: false` restores the old behaviour (empty world, spawn at `settings.void-spawn-y`).
- Old `config.yml` files receive the `settings.void-platform` block automatically without losing comments.
- Regrouped the command tree: every per-world action now lives under `/vworld world <world> <action>` (`info`, `load`, `unload`, `teleport`, `difficulty`, `time`, `gamerule`, `spawn`, `preset`, `delete`). `/vworld world <world>` alone shows the world, and read actions default to a query (`time` → `query`, `gamerule` → `list`, `preset` → `list`, `spawn` → get). The 1.1.0 flat commands remain registered as hidden aliases so existing scripts keep working; help and tab completion only show the new tree.
- Tab completion now walks the tree: world names for every world command, actions for the selected world, then nested arguments (time actions, GameRule names and typed values, preset names, teleport targets, trash list numbers). The hidden flat aliases (`/vworld info <world>`, `/vworld time set <world> day`, and so on) still complete the same arguments as their grouped form: world names after `info`/`load`/`unload`/`delete`/`teleport`/`difficulty`, sub-actions after `time`/`gamerule`/`spawn`, and world names after those sub-actions.
- Delete became a single, explicit command, `/vworld world <world> delete`, with no `confirm` step: occupants are moved to the primary world, the world is unloaded with retries, and the folder is moved to the trash. Restore from the trash and purge remain available.
- `/vworld trash list` is now a compact numbered list (`Trash (2)` then ` - 1. spawn`), and the shown number works as the restore/purge selector alongside the entry id, world name and unique prefix.
- `messages.yml` goes to version 7: the help block always adopts the grouped tree (the previous file is backed up first, and only the newest backup is kept), while other messages are restyled only when they still match the version-6 default. Added the platform note and rewrote the delete message.
- Internal: `VoidPlatform` value type shared by the generator, the world manager and both Folia bridges; comment-preserving `ConfigMigrations`.

## 1.1.0 - teleport and VWorld message theme

- Added `/vworld teleport <world> [player]` (alias `/vworld tp`): teleports to a loaded world's spawn through `Player#teleportAsync`, so the destination chunk loads asynchronously and the command is safe on Paper and Folia. Teleporting yourself needs `vworld.teleport`; passing another player needs `vworld.teleport.others`. Tab completion offers loaded worlds and online player names.
- Added `teleportPlayer(Player, String)` to the public API as a default method (completes with `false` when the world is not loaded), so existing API consumers keep linking.
- Restyled `messages.yml` (version 6) with a VWorld-owned theme: violet gradient prefix plus hex severity colours (green success/info, orange warning, red error). The upgrade replaces only values that still match the 1.0.0 bundled text, keeps customised lines, writes a timestamped backup, restores one newest backup only, and adds the teleport messages and help line.
- Corrupt `worlds.yml` backups are now pruned automatically to the newest copy; combined with the messages-backup pruning, the plugin folder no longer fills up with timestamped files.
- Suite expanded to 113 tests, including theme rendering, the selective v6 restyle, teleport tab completion, the void-platform config migration, and the grouped command tree.

## 1.0.0 - experimental Folia bridge and empty-registry fix

- Added an opt-in experimental Folia bridge (`settings.experimental-folia-bridge`, default `false`) for Folia 1.21.4, 1.21.5, 1.21.6, 1.21.8, 1.21.11, 26.1.2, 26.2 and 26.3 (two reflective adapters, one per architecture family). Each rebuilds worlds through that line's internal startup path on the global region thread and unloads by saving per-region, closing the chunk source and entity manager, and removing the level from both registries. Custom environments are refused, and every other Folia version stays on the safe refusal path.
- Expanded the public `VWorldApi` (all additions are default methods, so existing consumers keep linking): loaded-world lookup and `WorldInfo` snapshots, Folia/bridge/lifecycle flags, asynchronous load/unload/import/delete, portal-gate getters/setters persisted through the comment-preserving config writer, trash list/restore/purge, and reload.
- With the bridge enabled, create/load/unload/import/delete/trash and restart auto-load work on Folia 26.1.2. Auto-load is scheduled at enable because the overworld load event fires before plugins enable.
- Fixed registry persistence for the empty case: unregistering the last world now writes an explicit stamped `worlds: {}` section, and stamped empty files written by older builds load as a valid empty registry instead of failing startup closed. Unstamped or partial files are still rejected and backed up.
- Expanded the suite to 97 tests. Live-tested on every supported Folia build (1.21.4, 1.21.5, 1.21.6, 1.21.8, 1.21.11, 26.1.2, 26.2, 26.3): Void and Normal create/load/unload, delete/trash restore/purge, restart auto-load, refusal with the bridge disabled, and a Paper create/load/unload/delete regression pass.

## 1.0.0 - tab completion audit

- Root completion now offers read-capable mixed commands (`time`, `spawn`, `gamerule`, `preset`) to read-only senders, with only their read actions, and includes the `rule` alias for `gamerule`.
- Write completion is gated at every depth: without `vworld.manage`, `time set/add/lock/unlock`, `spawn set`, `gamerule set/reset`, `preset apply`, and `difficulty` offer no world, rule, value, or preset suggestions. Unknown actions no longer leak deeper suggestions.
- On Folia, lifecycle roots and candidates (`create`, `import`, `load`, `unload`, `delete`) are hidden; supported settings and trash operations remain. An unsupported `presets.yml` hides the `preset` root, its actions, and preset names.
- `gamerule list` page completion is generated from the live rule count instead of a fixed `1`-`3`; `gamerule set` values are typed by the selected rule (booleans only for boolean rules, integers only for integer rules).
- Completion matching now also matches the suffix after `:` in namespaced GameRule keys, so `max` finds `minecraft:max_entity_cramming` on registry-based servers.
- `time add` offers signed tick examples, `time set` also offers numeric tick values, and `spawn set` coordinates offer `0` from the console or the player's current X/Y/Z in game.
- `delete` completion now includes every registered unloaded world, including stale entries whose folder is missing (delete unregisters those).
- Expanded the suite to 88 tests. Live-tested through the probe completer on Paper 1.21.1, Paper 26.4, and Folia 26.1.2, including deep read-only denial, Folia root hiding, unsupported-preset hiding, dynamic pages, typed values, and player spawn coordinates.

## 1.0.0 - trash management and restore

- Added `/vworld trash list`, `/vworld trash restore <entry>`, and `/vworld trash purge <entry> confirm`. Selectors accept a full entry id, an exact world name, or a unique entry-id prefix; ambiguous selectors are rejected.
- `delete` now writes a sibling `<entry-id>.vworld-trash.yml` recording kind, environment, auto-load, creation/deletion times, and the original container-relative folder. Restore moves the folder back on both storage layouts, re-registers it, deletes the metadata, and does not load the world.
- Restore rolls the folder back to trash if re-registration fails. Legacy trash entries without metadata restore the folder only; VWorld does not guess their kind or environment.
- Purge requires `confirm` and only removes a verified direct child of the trash root and its metadata.
- Trash list/restore/purge run as validated filesystem/registry operations and are available on Folia; runtime world lifecycle (including `delete`) remains disabled there.
- Bumped `messages.yml` to version 5. The upgrade adds trash help lines and replaces the old deleted-world message with restore/purge instructions.
- Expanded the suite to 85 tests (`TrashStoreTest`, wider tab-completion and migration coverage). Live-tested create/unload/delete/list/restore/load/unload/delete/purge on Paper 1.21.1 and 26.4, plus trash list/restore/purge on Folia.

## 1.0.0 - portal access gate

- Added `/vworld portal <end|nether|both|status> [open|close]` with `block-end-portals` and `block-nether-portals` in `config.yml`. Closing a dimension cancels entry through its portals and takes effect on the next portal event, with no restart.
- Travel out of a closed dimension and End gateway travel are never blocked, so closing a world cannot trap a player.
- A complete End portal stays lit and frames stay filled while the End is closed; reopening the End makes the same portal work immediately. Inserting an eye while closed is allowed but warns the player.
- Added `vworld.portal.bypass` and made `vworld.admin` inherit it. Portal commands require `vworld.danger`, and tab completion hides them from lower permissions.
- Portal state is saved to `config.yml` before success is reported; a failed save restores the previous value and reports the error.
- Added `sendDirect` to `MessageService` for events that already run on the owning thread, which keeps Folia region-tick message delivery correct.
- Bumped `messages.yml` to version 4 with portal status, blocked-entry, frame-warning, and save-failure messages.
- Upgrading an existing `messages.yml` now also adds help lines for commands the file does not mention yet (for example `/vworld portal`), inserting them before the closing separator without duplicating an existing entry.
- Expanded the suite to 76 tests. Live-tested entry denial, exit allowance, gateway behaviour, bypass permission, and instant toggling on Paper 1.21.1, Paper 26.4, and Folia 26.1.2.

## 1.0.0 - functional completion pass

- Added `/vworld import <world> <void|normal>` to adopt an already loaded world without creating or moving files; the chosen kind is stored so a later `load` uses the right generator.
- Added `/vworld delete <world> confirm` for managed, unloaded worlds. The folder is moved into `plugins/VWorld/trash/<name>-<timestamp>` before the registry entry is removed; a failed registry write restores the folder, and an incomplete restore is reported as critical.
- Added `registry-version: 1` to `worlds.yml`. Files without a stamp are treated as version 1; a newer version is backed up and rejected, never rewritten.
- Added `presets-version: 1` to `presets.yml`. An unsupported or invalid stamp disables preset commands with a severe log and leaves the file untouched.
- Split permissions into `vworld.read`, `vworld.manage`, `vworld.danger`, and `vworld.admin`; enforced per subcommand and per action, and removed the command-level permission from `plugin.yml`.
- Tab completion now filters subcommands and actions by the sender's permissions.
- Bumped `messages.yml` to version 3 and added import/delete/delete-failure/preset-disabled messages plus help lines.
- Runtime message lookups now consult bundled defaults, so a key added in a new release renders even before the file is rewritten.
- Expanded the suite to 58 tests and exercised import, delete, trash rollback paths, permission denial, permission-aware completion, and the preset schema gate on live Paper and Folia servers.

## 1.0.0 - final production pass

- Added `messages.yml` versioning (`messages-version: 2`) with a backed-up, targeted upgrade: legacy headers and mojibake list bullets are replaced, missing keys are merged from the bundled defaults, and operator-customised text is left untouched.
- Replaced `org.bukkit.ChatColor` with `LegacyColors` (standard codes plus `&#RRGGBB`) and send messages as Adventure `Component`s, removing the deprecated `CommandSender#sendMessage(String)` path.
- Extracted preset application into `PresetApplier`; rollback now reverses only the rules that were actually applied, newest first, and keeps rollback failures attached to the original cause.
- Split `VWorldCommand` into a thin dispatcher plus one `SubCommand` class per command under `command/sub/`, with shared messaging, scheduling, and error handling in `BaseCommand`.
- Replaced inline tab completion with a pure `TabSuggestions` matrix over a `TabSuggestions.Source` snapshot, so the completion rules are unit-tested rather than only observed in game.
- Fixed world folder resolution for the 26.x storage layout (`world/dimensions/minecraft/<name>`) across load candidates, `load`, duplicate detection, and create rollback.
- Expanded the suite to 46 tests and added `LegacyColorsTest`, `MessageMigrationsTest`, `PresetApplierTest`, and `TabSuggestionsTest`.
- Certified live on Paper 1.21.1, 1.21.4, 1.21.8, 1.21.11, 26.1.2, and 26.4, plus Folia 26.1.2, including a probe plugin that calls the real registered tab completer.

## 1.0.0 - production hardening (continuation)

- Fixed Folia time, GameRule, difficulty, and preset changes by running them on the global region scheduler; spawn changes remain region-scoped.
- Restored previous GameRules and difficulty when a preset fails part-way through.
- Fixed placeholder/colour ordering and removed corrupted list bullets from bundled messages.
- Cached `presets.yml` and GameRule lookup; removed disk reads from preset tab completion.
- Avoided redundant registry YAML parses by comparing the last committed file snapshot.
- Rejected empty `worlds: {}` registries and kept strict backup/external-change protection.
- Stopped logging stack traces for expected user errors; registry reload failures now log concisely.
- Merged bundled message defaults for existing installations.
- Added a Gradle wrapper and expanded the suite to 27 tests.

## 1.0.0 - audit hardening

- Replaced lenient `YamlConfiguration.loadConfiguration` registry loading with strict parsing.
- Back up malformed or invalid `worlds.yml` files before refusing startup or writes.
- Write registry changes through a temporary file and atomic replacement; swap in-memory records only after a successful disk commit.
- Detect external registry corruption, deletion, and valid external changes before overwriting; retain in-memory records if a previously loaded registry file disappears.
- Roll back newly created worlds when initialization or registry persistence fails; report incomplete rollback as critical.
- Reject `NaN` and infinite spawn coordinates.
- Replace English-message substring error classification with typed world-operation error codes.
- Match GameRule identifiers exactly, reject ambiguous matches, and align presets with canonical registry keys plus explicit legacy aliases.
- Improve `load` and `unload` tab suggestions so they reflect managed/loaded state.
- Reject Windows-reserved world device names.
- Remove unused generator metadata fields from `worlds.yml` output.
- Prevent placeholder values from being reinterpreted as legacy chat colour codes.
- Add registry, coordinate, name, GameRule identifier, and bundled preset tests.

## Initial feature set

- Dependency-free Void generator and Normal world creation.
- Managed-world registry and Paper startup auto-load.
- Safe Paper world load/unload, GameRule management, presets, difficulty, and spawn commands.
- Public `VWorldApi` service for integration from VSM.
- Java 21 bytecode and Paper API 1.21.1 build baseline; no NMS.


## 1.0.0 - continuation work

- Added per-world time commands: set, add, query, lock, and unlock.
- Added named time presets and strict 0Ã¢â‚¬â€œ23999 tick validation.
- Daylight-cycle lock uses the version-aware GameRule resolver to handle the renamed `advance_time` rule.
- Existing empty or incomplete `worlds.yml` files are now treated as invalid and backed up instead of being interpreted as an empty registry.
- Corrupt registry backup names now include sub-second uniqueness to avoid same-second collisions.
- Added tests for empty registry rejection and time parsing.
