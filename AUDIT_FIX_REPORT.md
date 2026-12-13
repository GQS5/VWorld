# VWorld 1.0.0 ÃƒÆ’Ã‚Â¢ÃƒÂ¢Ã¢â‚¬Å¡Ã‚Â¬ÃƒÂ¢Ã¢â€šÂ¬Ã‚Â Audit Fix Report

## High severity

1. **Corrupt registry data loss** ÃƒÆ’Ã‚Â¢ÃƒÂ¢Ã¢â‚¬Å¡Ã‚Â¬ÃƒÂ¢Ã¢â€šÂ¬Ã‚Â fixed. `worlds.yml` is parsed with strict loading and entry validation. Invalid files are copied to a timestamped `.bak` file, and VWorld refuses to start or write the registry. If backup creation fails, it still fails closed.
2. **In-memory/disk state divergence** ÃƒÆ’Ã‚Â¢ÃƒÂ¢Ã¢â‚¬Å¡Ã‚Â¬ÃƒÂ¢Ã¢â€šÂ¬Ã‚Â fixed. Registry changes are written to a same-directory temporary file and committed with an atomic move. The in-memory immutable snapshot changes only after the move succeeds. If atomic replacement is unsupported, VWorld refuses the write.
3. **World creation rollback** ÃƒÆ’Ã‚Â¢ÃƒÂ¢Ã¢â‚¬Å¡Ã‚Â¬ÃƒÂ¢Ã¢â€šÂ¬Ã‚Â fixed in the managed create path. If initialization or registry persistence fails after a world is created, VWorld attempts to unload it and remove only the folder created by that operation. If rollback cannot be completed, the operation returns a critical error and does not silently claim success.
4. **Non-finite spawn coordinates** ÃƒÆ’Ã‚Â¢ÃƒÂ¢Ã¢â‚¬Å¡Ã‚Â¬ÃƒÂ¢Ã¢â€šÂ¬Ã‚Â fixed. `NaN` and positive/negative infinity are rejected before constructing a Location.

## Medium severity

- Replaced error-message substring matching with typed `WorldOperationException` codes.
- Added an explicit warning after Void-world creation: the world has no floor and is unsafe for players until a platform is built.
- Updated bundled presets to canonical namespaced GameRule keys and retained explicit aliases for the renamed legacy rules.
- Removed punctuation-stripping GameRule matching; identifiers are exact (case-insensitive), and ambiguous results are rejected.
- Corrected `load` and `unload` tab-completion candidates.
- Rejected Windows reserved device names for world folders.
- Improved Folia detection by preferring Paper build-brand metadata, with conservative fallbacks.

## Low severity

- Removed unused `generator` and `generator-version` fields from the persisted registry.
- Placeholder substitution now runs before colour translation so status values such as `&aYes` render correctly; section signs from placeholder values are stripped.
- Expanded the test suite from the original two tests to 27 JUnit test methods.
- Added a guard for a registry file removed after it had already been loaded: in-memory records are retained and writes are disabled until recovery.

## Verification

Passed in this environment:

- `./gradlew clean test build` completed successfully with Gradle 8.14.3 and JDK 21.
- 97 JUnit tests passed with 0 failures, 0 errors, and 0 skipped tests (forced with `--rerun-tasks`).
- Live Paper tests: 1.21.1 build 133, 1.21.4 build 232, 1.21.8 build 60, 1.21.11 build 132, 26.1.2 build 74, and 26.4 build 64. Each run covered startup/auto-load, world creation, list/info/time/gamerule/difficulty/spawn/preset/load/unload/reload, invalid input, primary-world protection, corrupt-registry backup/reload, registry rollback, and the real tab completer via probe. The functional completion pass additionally live-tested `import`, `delete`, permission denial, and the presets schema gate on 1.21.1 and 26.4. The trash pass live-tested delete/list/restore/load/purge on 1.21.1 and 26.4.
- Live Folia 26.1.2 build 8 test: Folia detection, lifecycle rejection, time/gamerule/preset/difficulty/spawn operations on the correct schedulers, `portal` open/close with live events, filesystem-only `trash list/restore/purge`, and the tab-completer probe. `import` and `delete` are rejected as unsupported.

**Status:** built and live-tested on the versions above.


## Follow-up hardening and feature work

- Added world time controls: set/add/query and daylight-cycle lock/unlock.
- Added a strict time parser for named presets and tick values in the 0ÃƒÆ’Ã‚Â¢ÃƒÂ¢Ã¢â‚¬Å¡Ã‚Â¬ÃƒÂ¢Ã¢â€šÂ¬Ã…â€œ23999 range.
- Existing empty registry documents or documents without a `worlds` section are now rejected and backed up; they are no longer silently interpreted as an empty world list.
- Corrupt backup names include a high-resolution suffix to avoid collisions when multiple backups occur within one second.
- Added regression tests for these cases.

## Production hardening (continuation)

- Fixed Folia time, GameRule, difficulty, and preset operations by using the global region scheduler; spawn operations stay on the target world's region scheduler.
- Added full preset rollback, including difficulty restoration, when a write fails part-way through.
- Fixed placeholder/colour ordering and added message rendering tests.
- Cached `presets.yml` and GameRule resolution.
- Added byte-snapshot comparison to avoid redundant registry YAML parses.
- Rejected an empty `worlds: {}` section.
- Removed stack traces from expected user errors and made registry reload logging concise.
- Added a Gradle wrapper and updated the test suite to 27 tests.

## Final production pass

- `messages.yml` is now versioned. Upgrades create a timestamped backup, replace only legacy-format values, merge newly added keys from the bundled file, and leave operator-customised strings untouched.
- Removed the deprecated `ChatColor` dependency (and the deprecated `sendMessage(String)` call) in favour of `LegacyColors` plus Adventure components.
- Preset rollback moved into `PresetApplier` with an injectable access layer; the incomplete-rollback path is now proven by unit test instead of being reviewed by eye.
- `VWorldCommand` is a thin dispatcher; each command lives in its own class under `command/sub/`.
- Tab completion is a pure function over an immutable world snapshot and is unit-tested.
- Fixed Paper 26.x world folder resolution, which had made `load` report "folder is missing" after `create`/`unload`.
- Unit suite: 46 tests, all green. Live matrix: Paper 1.21.1/1.21.4/1.21.8/1.21.11/26.1.2/26.4 and Folia 26.1.2.

## Functional completion pass

- Added `import` for already loaded worlds. It never creates or moves files; the live environment is stored and the operator supplies the kind so a later load uses the correct generator.
- Added `delete <world> confirm` for managed, unloaded worlds. The folder is moved to `plugins/VWorld/trash/` before the registry write; a failed write moves it back, and a failed restore is reported as a critical, actionable error.
- Added schema gates: `registry-version: 1` in `worlds.yml` and `presets-version: 1` in `presets.yml`. A newer version is backed up and rejected (registry fails closed; presets are disabled with a severe log), and the operator's file is never silently rewritten.
- Added granular permissions `vworld.read`, `vworld.manage`, `vworld.danger`, and `vworld.admin`, enforced per subcommand and per action. `help` stays public and tab completion hides what the sender cannot run.
- Bumped `messages.yml` to version 3 and added the import/delete/preset-disabled messages and help lines. Runtime lookups now consult bundled defaults, fixing a real `Missing message` case observed in live testing when a new key had not yet been written to the operator's file.
- Added `PresetSchemaTest`, `MessageDefaultsTest`, and registry version/unregister tests. Suite: 58 tests, all green.
- Live-verified import and delete on Paper 1.21.1 and 26.4 (including the 26.x dimension folder), permission denial and permission-aware completion, the preset schema gate, and Folia's safe rejection of lifecycle commands.

## Portal access gate

- Added `/vworld portal <end|nether|both|status> [open|close]`, backed by `settings.block-end-portals` and `settings.block-nether-portals`. The change applies to the next portal event, with no restart and no world-lifecycle call, so it works on Folia as well as Paper.
- Entry is blocked; exit is always allowed. A player already inside a closed dimension can always leave, and End gateways remain usable.
- End portals may stay lit with all eyes inserted. The frame is never modified, so reopening the End makes the portal work immediately. Inserting an eye while closed produces a warning instead of failing silently.
- Added `vworld.portal.bypass`, inherited by `vworld.admin`; the command itself requires `vworld.danger`, and completion hides it from lower permissions.
- Persisted state is written to `config.yml` before success is reported; a failed write restores the previous value and returns a clear error.
- `MessageService.sendDirect` was added for events already running on the owning thread, avoiding an unnecessary reschedule on Folia.
- `messages.yml` bumped to version 4. Suite expanded to 76 tests, including `PortalGateTest` and `ConfigEditorTest`.
- Portal state is written by a targeted, comment-preserving `config.yml` editor with an atomic replace, instead of `YamlConfiguration#save`, which would delete every comment in the operator's file.
- Live-verified on Paper 1.21.1, Paper 26.4, and Folia 26.1.2: entry denial with the player message, exit allowance from `THE_END`/`NETHER`, gateway pass-through, bypass permission, and instant reopen.

## Experimental Folia bridge and empty-registry fix

- Folia's public `CraftServer#createWorld`/`unloadWorld` throw `UnsupportedOperationException` (verified in the Folia 26.1.2 server bytecode), so the default Folia path stays refusal-only. An opt-in reflective bridge (`settings.experimental-folia-bridge`, default off) rebuilds worlds through Folia's internal startup path on the global region thread: `PaperWorldLoader` data, `WorldGenSettings` (existing saved data or a fresh bake), a new `ServerLevel`, `addLevel`, `initWorld`, `FeatureHooks.tickEntityManager`, and `prepareLevel`. Unload saves per-region, flushes Moonrise storage, saves level data, marks region handles non-schedulable, closes the chunk source and entity manager, removes the CraftServer map entry, and calls `removeLevel`.
- The bridge is version-locked to Folia 1.21.4, 1.21.5, 1.21.6, 1.21.8, 1.21.11, 26.1.2, 26.2 and 26.3 (two adapters), compiled only against the Bukkit API (all server types are reached reflectively), refuses `CUSTOM` environments, and never activates on Paper. Restart auto-load is scheduled at enable (with the overworld-load event as fallback) because the overworld load event fires before plugins enable.
- Fixed a pre-existing registry bug found by the bridge test: unregistering the last world persisted only `registry-version: 1`, which the strict loader then rejected on the next startup. Empty candidates now persist an explicit stamped `worlds: {}` section, and the exact stamped-empty shapes written by older builds load as empty; unstamped or partial files are still backed up and rejected.
- Added `FoliaWorldBridgeTest` and `Folia12111WorldBridgeTest` (fail-closed detection outside their Folia versions, dimension path names). Suite: 97 tests, all green.
- Live-verified on Folia 26.1.2 with the bridge enabled: Void and Normal create/list/info/load/unload, delete ÃƒÂ¢Ã¢â‚¬Â Ã¢â‚¬â„¢ trash ÃƒÂ¢Ã¢â‚¬Â Ã¢â‚¬â„¢ restore ÃƒÂ¢Ã¢â‚¬Â Ã¢â‚¬â„¢ delete ÃƒÂ¢Ã¢â‚¬Â Ã¢â‚¬â„¢ purge, restart auto-load of a bridge-created world, and tab roots showing lifecycle again. With the bridge disabled: lifecycle roots hidden, create/load refused, and no folder created. Paper 1.21.1 create/load/unload/delete/purge regression pass stayed green.
- Added a second, independent adapter for Folia 1.21.11, whose internal architecture differs (per-world `PrimaryLevelData` and storage access, fourteen-argument `ServerLevel`, no `PaperWorldLoader.loadWorldData`). It follows Paper 1.21.11's own runtime creation sequence reflectively, then the same Folia entity-manager/prepare and save/close/remove unload sequencing. Live-verified on Folia 1.21.11 build 14: Void create/load/unload/delete/trash/restore/purge, Normal create/load/unload/delete/purge, restart auto-load, and disabled refusal with hidden tab roots.
- Generalized both adapters to every Folia build published between 1.21.1 and 26.4 (1.21.4, 1.21.5, 1.21.6, 1.21.8, 1.21.11, 26.1.2, 26.2, 26.3; PaperMC publishes no Folia 1.21.1/1.21.2/1.21.3/1.21.7/1.21.9/1.21.10 or 26.4 build). The pre-26 adapter handles the older lines' `ResourceLocation`, legacy `GameRules`, chunk-progress-listener constructor, deferred `initWorld` (mirroring Folia's own startup sequence: spawn tickets, boss events, `prepareLevels`, region registration), and asynchronous unload that never blocks the global thread joining region saves. The 26.x adapter handles the 26.3 `datapackWorldRegistries` rename and the moved dimension-key conversion. Each version passed the same live cycle: Void and Normal create/load/unload, delete/trash purge, and restart auto-load.
- Expanded the public API before freezing 1.0.0: loaded-world lookup, `WorldInfo` snapshots, Folia/bridge/lifecycle flags, asynchronous load/unload/import/delete, portal-gate accessors (persisted through the shared comment-preserving writer), trash operations, and reload. All additions are default interface methods, so plugins compiled against the original API keep linking; legacy implementations fail closed with `UnsupportedOperationException` on the new operations. Live-verified through a reflection-only probe plugin on Paper (info/flags, portal toggle against command status, unload/load, delete/trash restore/purge, reload) and Folia 26.1.2 (flags).

## Trash management and restore

- Added `/vworld trash list`, `/vworld trash restore <entry>`, and `/vworld trash purge <entry> confirm`, all gated by `vworld.danger`. Selectors resolve an exact entry id first, then an exact world name, then a unique entry-id prefix; ambiguity is an explicit error, never a guess.
- `delete` now writes a sibling metadata file beside the trashed folder (kind, environment, auto-load, created/deleted times, original container-relative path). Metadata is never written inside the world folder. A failed metadata write rolls the folder back out of trash; a failed registry write does the same and removes the metadata.
- Restore validates the world name, refuses loaded/already-registered worlds, resolves the recorded original path strictly inside the server container (rejecting absolute paths, traversals, and filename mismatches), refuses an existing target, moves the folder back, re-registers it, and deletes the metadata. If registration fails, the folder is moved back to trash; if that rollback fails, the error is critical.
- Legacy entries without readable metadata are listed with unknown type/environment. Restoring one moves the folder only; VWorld does not invent a kind/environment registration.
- Purge requires `confirm` and deletes only a verified direct child of the trash root plus its metadata sibling, so it cannot be pointed at a live world folder.
- Trash operations never create/load/unload a world, so list/restore/purge are supported on Folia while `delete` and the rest of the lifecycle remain refused there. A world restored on Folia stays unloaded.
- `messages.yml` bumped to version 5: trash help lines are migrated into existing files, and the legacy deleted-world message is replaced with restore/purge instructions. Suite expanded to 85 tests, including `TrashStoreTest`.
- Live-verified on Paper 1.21.1 and 26.4 (create/unload/delete/list/restore/load/unload/delete/purge, including the 26.x `dimensions/minecraft/<name>` target), Folia 26.1.2 (list/restore/purge of synthetic metadata entries with `delete` still refused), permission-aware trash completion, and unknown-selector/usage handling.

## Tab completion audit

- Fixed read-only root completion: mixed read/write commands (`time`, `spawn`, `gamerule`, `preset`) are now offered to read senders with only read actions, and the `rule` alias appears beside `gamerule`.
- Closed deep-completion permission leaks. A read-only sender could previously complete worlds after typing `time set`, rule keys after `gamerule set`, values after a rule, and preset names after `preset apply`; all write positions are now gated by `vworld.manage` (danger-gated subcommands by `vworld.danger`), and unknown actions complete nothing at deeper positions.
- Platform gating was added to completion: on Folia the lifecycle roots/candidates are hidden because those commands can only refuse, while settings, portal, reload, and trash remain. When `presets.yml` declares an unsupported version, the `preset` root, actions, and preset names are hidden as well.
- GameRule completion is now live-data driven: list pages come from the actual rule count (instead of a fixed 1-3), set values are typed by the selected rule, and candidate matching also accepts the suffix after `:` so `max` finds `minecraft:max_entity_cramming` on registry-based servers.
- Numeric positions gained useful examples: `time add` signed deltas, `time set` tick values beside named times, and spawn coordinates (`0` from console; the player's current X/Y/Z in game).
- `delete` completion now includes registered unloaded worlds whose folder is missing, because delete validly unregisters those entries.
- Suite expanded to 88 tests. Live-verified through the probe completer on Paper 1.21.1, Paper 26.4, and Folia 26.1.2, including deep read-only denial, Folia root hiding, unsupported-preset hiding, dynamic pages, typed values, suffix matching, and player coordinates.
