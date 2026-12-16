# VWorld 1.2.5 - Build and verification status

## 1.2.5 status

1.2.5 is a resource-only patch: `src/main/resources/plugin.yml` started with a UTF-8 byte-order mark (BOM). Paper's main loader tolerated it, but parsers that read the file through a Reader saw the first key as `\uFEFFname`, which produced `Invalid plugin.yml` / `No name field found in plugin.yml` (for example from PlugManX). The BOM was removed; nothing else changed.

- `./gradlew clean test build` passes with 127 JUnit test methods and no warnings under `-Xlint:all -Werror`.
- The built jar's `plugin.yml` was inspected and starts with `name`, not a BOM.
- No live server was started for this patch in this environment.

## 1.2.4 status

The 1.2.4 source changes are the fixes from the post-1.2.3 review: asynchronous Folia unloads (no `join` on a tick thread), consistent global-region handling of world-level data, entity-scheduler teleports, tracked and cancelled region tasks, case-insensitive world folder fallback, and status values moved to `messages.yml`.

Verified for 1.2.4 so far:

- `./gradlew clean test build` passes with 127 JUnit test methods and no warnings under `-Xlint:all`.
- Paper 1.21.1 live startup, auto-load, portal toggles and the real tab completer.
- Folia has **not** been re-run for 1.2.4; the matrix below is the last certified 1.2.3-and-earlier run and must be repeated because unload scheduling changed.

The sections below describe the last fully certified build and are kept as the historical record.

## Current status

Built, unit-tested, and live-tested. The source in this package compiles without manual edits and produces:

```text
build/libs/VWorld-1.2.3.jar
```

## Verification performed

### Unit tests

- `./gradlew clean test build` (Gradle 8.14.3, JDK 21) completed successfully.
- 123 JUnit test methods passed with 0 failures, 0 errors, and 0 skipped tests, confirmed with `--rerun-tasks` so no result came from the build cache.
- 1.2.3 hardens the Folia bridge as a core feature (no config toggle), the import command's threading, tab-completion snapshots, portal config threading, trash serialisation, async API restore/purge, and atomic message/config handling.
- 1.2.1 fixes the audit findings: Folia region coordinates for the platform, floating spawn on upgraded Void worlds, one shared threaded delete for command and API, case-insensitive world-name snapshots, async trash purge, whole-component Folia version matching, atomic config/message writes, and messages v8.

Suite coverage highlights:

| Area | Test class |
| --- | --- |
| Registry parsing, atomic writes, external change detection, schema versions | `WorldRegistryTest` (14) |
| Legacy/hex colour translation | `LegacyColorsTest` (5) |
| `messages.yml` version 1 to 8 migrations, selective restyle, and help replacement | `MessageMigrationsTest` (16) |
| Message rendering and placeholder handling | `MessageServiceTest` (5) |
| Bundled defaults resolve newly added keys | `MessageDefaultsTest` (1) |
| Preset schema gate | `PresetSchemaTest` (4) |
| Preset apply + applied-only reverse rollback | `PresetApplierTest` (5) |
| Permission-aware tab completion matrix | `TabSuggestionsTest` (17) |
| Portal entry/exit rules, gateway handling, bypass | `PortalGateTest` (6) |
| Comment-preserving `config.yml` edits | `ConfigEditorTest` (10) |
| Comment-preserving `void-platform` config upgrade | `ConfigMigrationsTest` (5) |
| `world <world> <action>` argument rewriting | `WorldCommandTest` (3) |
| Trash metadata, legacy entries, selector resolution, path safety | `TrashStoreTest` (9) |
| Folia bridge fail-closed detection and dimension names | `FoliaWorldBridgeTest` (3) |
| Folia 1.21.11 bridge fail-closed detection | `Folia12111WorldBridgeTest` (2) |
| Public API defaults for legacy implementations | `VWorldApiDefaultsTest` (5) |
| Time parsing, world names, GameRule matching, coordinates | remaining classes (13) |

### Live servers

Every version below was started from a clean server directory with the release JAR and the same command script, then the console log was audited for stack traces, unknown commands, and linkage errors.

| Server | Build | JDK | Result |
| --- | --- | --- | --- |
| Paper 1.21.1 | 133 | 21 | Pass |
| Paper 1.21.4 | 232 | 21 | Pass |
| Paper 1.21.8 | 60 | 21 | Pass |
| Paper 1.21.11 | 132 | 21 | Pass |
| Paper 26.1.2 | 74 | 25 | Pass |
| Paper 26.4 | 64 | 25 | Pass |
| Folia 26.1.2 | 8 | 25 | Pass |

Exercised on Paper: startup auto-load, `list`, `info`, `time set/lock/unlock`, `gamerule set/get/reset` (legacy and namespaced names), `preset apply`, `difficulty`, `spawn set/get`, `create`, `unload`, `load`, `reload`, `import`, `delete`, `trash list/restore/purge`, corrupt-registry rollback of a newly created world, permission denial for read/manage senders, the presets schema gate, `portal status/end/nether/both`, and the real `TabCompleter` through a separate probe plugin.

Exercised on Folia: detection warning, the built-in bridge on the verified builds, `portal status/end/nether/both` with live state changes, trash list/restore/purge, and `info`, `time`, `gamerule`, `preset`, `difficulty`, `spawn`, `reload`, `list` on the correct schedulers, plus the probe plugin against the live tab completer. On Folia 1.21.4 (build 6), 1.21.5 (build 12), 1.21.6 (build 6), 1.21.8 (build 6), 1.21.11 (build 14), 26.1.2 (build 8), 26.2 (build 7) and 26.3 (build 30): Void and Normal create/load/unload, delete/trash round-trips, and restart auto-load through the reflective bridges.

### Specific proofs

- **`messages.yml` upgrade:** a v1 file with the old `Managed worlds` header, a mojibake bullet, and an operator-customised `no-permission` value was upgraded in place. The header and bullet were replaced, `no-permission` was left untouched, `messages-version: 5` was written, and a timestamped `.bak` copy of the original was created. New keys render from bundled defaults even before the file is saved.
- **Help-list upgrade:** a v3 `messages.yml` with the portal line removed was upgraded at startup. `/vworld portal ...` appeared in `/vworld help` in the bundled position before the closing separator, the file was stamped `messages-version: 5`, a `.bak` copy was written, and running the upgrade again added no duplicate line. A v4 file on the live Paper servers was likewise upgraded to version 5 with the three trash help lines and the restore-aware deleted-world message.
- **Portal completion:** a sender holding only `vworld.read` received no portal suggestions; `vworld.danger` received `end`, `nether`, `both`, `status`, and `open`/`close` after a target name. `status` offered no third argument.
- **Import/delete:** on Paper 1.21.1 and 26.4, an unmanaged loaded world was imported, appeared in `list`, was unloaded, and was deleted. The folder moved to `plugins/VWorld/trash/`, the registry entry disappeared, and the world folder was gone from its original location (including `world/dimensions/minecraft/<name>` on 26.x). Importing an unloaded or already-managed world was rejected with the matching message.
- **Trash restore/purge:** on Paper 1.21.1 and 26.4, a created and unloaded world was deleted, listed with its kind/environment/deletion time, restored by world name to its recorded original folder (including `world/dimensions/minecraft/<name>` on 26.x), appeared in `list` as unloaded, and loaded successfully. Deleting it again and running `trash purge <entry> confirm` removed the folder and metadata. Unknown selectors and a purge without `confirm` were rejected with the matching message/usage.
- **Trash completion:** a sender holding only `vworld.read` received no trash suggestions; `vworld.danger` received `list/restore/purge`, entry ids after `restore`/`purge`, and `confirm` after a purge entry.
- **Tab-completion audit:** on Paper 1.21.1 a read-only sender's root was `[help, list, info, time, spawn, gamerule, rule, preset]`, write actions offered nothing at world/rule/value/preset depth, GameRule list offered pages `1`-`5`, boolean rules offered only `true/false`, integer rules offered only integers, and unknown actions (`time foo`, `portal foo`) offered nothing deeper. On Paper 26.4 and Folia 26.1.2, typing `max` matched namespaced keys such as `minecraft:max_entity_cramming`, typed values followed the rule type, and a player sender completing `spawn set` was offered their current coordinates (`10`, `64`, `-6` for the probe location). With `presets-version: 99`, the `preset` root and all preset arguments disappeared from completion. On Folia the root hid `create/import/load/unload/delete` while keeping `trash`, settings, `reload`, and `portal`.
- **Permissions:** a synthetic sender holding only `vworld.read` could run `list` but was denied `import`, `delete`, time changes, and `preset apply`; a `vworld.manage` sender was denied `danger` commands. Tab completion offered `help/list/info` to read-only senders and hid `create/import/delete/reload` from manage-only senders.
- **Schema gates:** a `presets.yml` with `presets-version: 99` produced a severe log, disabled all preset commands, hid preset completions, and left the file byte-identical. Registry schema rejection (including backup and disabled writes) is covered by `WorldRegistryTest`.
- **Preset rollback:** a preset whose third write is rejected restores only the rules that were actually applied, newest first, and reports the rollback failure as a suppressed exception on the original cause. Covered by `PresetApplierTest` and by live `preset apply` on every server.
- **World-create rollback:** with `worlds.yml` corrupted while the server was running, `create` refused to persist, unloaded the new world, removed its folder, and reported a critical error. Verified on Paper 1.21.1, Paper 26.4, and Folia.
- **Paper 26.x storage layout:** on the 26.x line worlds live under `world/dimensions/minecraft/<name>` instead of `<container>/<name>`. `WorldManager` now resolves both layouts for load-candidate checks, `load`, and create-rollback, so `create -> unload -> load` works on 26.1.2 and 26.4.
- **No deprecated chat API:** `org.bukkit.ChatColor` is no longer referenced; messages are translated by `LegacyColors` and sent as Adventure `Component`s.
- **Portal gate:** with both dimensions closed on Paper 1.21.1, Paper 26.4, and Folia 26.1.2, a real `PlayerPortalEvent` from a normal world into the End and Nether was cancelled and the player received the matching message; travel from `THE_END`/`NETHER` outward and End gateway travel were allowed; a sender holding `vworld.portal.bypass` was allowed through. `/vworld portal end open` took effect on the next event with no restart, and the resulting `config.yml` was persisted.
- **Comment-preserving config edit:** toggling a portal replaced only the `block-end-portals` / `block-nether-portals` value lines. Every comment, blank line, and the original ordering in `config.yml` survived the write, and an unwritable file produced `portal-save-failed` with the previous state restored.
- **Folia trash operations:** synthetic trash entries with metadata were listed, restored (folder moved back and world registered as unloaded), and purged on Folia 26.1.2 without loading any world.
- **Folia bridge:** on Folia 26.1.2, a Void world and a Normal world were created as real `minecraft:<name>` dimensions, listed/info as loaded, unloaded (chunk system halted and saved), loaded again, deleted to trash, restored, and purged. A bridge-created world left loaded across a restart was auto-loaded after the overworld, then unloaded/deleted/purged cleanly. Tab completion showed the lifecycle roots. The same cycle (Void create/load/unload/delete/trash/restore/purge, Normal create/load/unload/delete/purge, and restart auto-load) was repeated live on Folia 1.21.11 build 14 through the separate 1.21.11 adapter.
- **Empty registry:** unregistering the only managed world persisted `registry-version: 1` with `worlds: {}`, and that stamped empty registry (including the older stamp-only shape) loads as empty on the next start instead of failing closed. Unstamped empty/partial files are still rejected and backed up.
- **Public API:** a probe plugin consuming only the ServicesManager registration exercised info/flags, portal close/open (verified against `/vworld portal status`), unload/load, delete, trash list/restore/purge, and reload on Paper, plus Folia/bridge/lifecycle flags on Folia 26.1.2. Legacy implementations that only implement the original methods keep working through the new default methods.
- **1.1.0 message theme:** upgrading a live v5 `messages.yml` on Paper 1.21.1 logged the version 6 upgrade, copied the previous file to a timestamped backup, pruned the five older backups down to one, restyled every untouched default (violet gradient prefix, hex success/warning/error colours), added the teleport lines, and left a customised `no-permission` value intact. `/vworld help` at runtime printed the new theme and the teleport line; no `Missing message` or linkage errors appeared.
- **1.1.0 teleport wiring:** `/vworld teleport` from the console returned `player-only`, `/vworld teleport <unknown>` returned the not-found path with the themed error, and `teleport <world> <player>` requires `vworld.teleport.others`. A full movement test requires a connected player and is repeated on demand.
- **1.2.1 audit fixes (Paper 1.21.1):** `messages.yml` upgraded v7 to v8 with exactly one backup kept. A Void world with spawn raised to y=90 was lowered to y=60 on load; a stone block at y=70 in that column kept the spawn at y=90. `/vworld world <world> delete` moved a connected player to the primary world, unloaded the world and trashed it; the numbered entry was restored by index, loaded again (platform present), deleted and purged asynchronously. Through the public API, `deleteWorld` did the same with a player inside, `importWorld` adopted a loaded external world, and `purgeTrashEntry("1")` accepted the list number. Legacy tab completion returned loaded worlds for `unload`/`teleport`/`difficulty` and all managed worlds except the primary for `delete`. The server log contained no warning or exception.

## Production hardening included

- Folia scheduling uses the global region scheduler for server-wide state and the target world's region scheduler for spawn operations.
- Preset application restores only the GameRules and difficulty that it actually changed, newest first.
- World creation rolls back the world and its folder if initialization or registry persistence fails; a failed rollback is reported, never swallowed.
- Registry writes use a temporary file plus atomic replacement and a committed-byte snapshot to skip redundant parses without losing external-change detection.
- Corrupt or emptied `worlds.yml` is backed up and written to only after an explicit recovery.
- Messages are versioned; upgrades are targeted, backed up, and never overwrite operator-customised text.
- Placeholder substitution runs before colour translation.
- Commands are split into `SubCommand` implementations behind a thin `VWorldCommand` dispatcher.
- Permissions are enforced per subcommand and per action (for example `time query` is read-only, `time set` needs manage), and tab completion is filtered by the same split at every argument depth, including platform-gated lifecycle roots on Folia and unsupported-preset hiding.
- Registry and preset schemas are versioned; files from a newer build are backed up and rejected rather than silently rewritten.
- Tab completion is a pure, unit-tested matrix over a per-invocation world snapshot.
- Trash deletion writes sibling restore metadata; restore rolls back to trash if re-registration fails, and purge only removes verified direct children of the trash root.
- The Folia bridge is reflective, version-locked to the verified Folia builds, always active there (it is not configurable), and refuses custom environments it cannot reconstruct; Paper never enters it.
- Expected user errors no longer emit stack traces.

## Remaining limitations

- Folia still exposes no safe public world-lifecycle API. The built-in Folia 1.21.4-1.21.11 and 26.1.2-26.3 bridges use internal APIs, are always active on those builds, and must be revalidated after every Folia update; they refuse `CUSTOM` environments and other Folia versions. Trash list/restore/purge are filesystem-only and do not load a restored world.
- Legacy trash entries without readable metadata restore their folder only; their kind/environment are not guessed, so they must be loaded by another loader and imported manually.
- Registry writes stay synchronous. This is deliberate: a world-create rollback must know that persistence failed before it reports success.
- Minecraft 26.x is exercised against Paper's current alpha/stable builds; the 26.x storage layout is handled, but future layout changes would need another certification run.
- Void worlds receive the configurable starter platform (3x3 bedrock at y=59 by default) and the spawn sits on top of it; `enabled: false` restores a fully empty world.
