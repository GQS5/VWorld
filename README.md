# VWorld 1.1.0

[![Build](https://github.com/GQS5/VWorld/actions/workflows/build.yml/badge.svg)](https://github.com/GQS5/VWorld/actions/workflows/build.yml)
[![Minecraft](https://img.shields.io/badge/Minecraft-1.21.1%2B-brightgreen)](https://papermc.io)
[![Java](https://img.shields.io/badge/Java-21%2B-orange)](https://adoptium.net)
[![License](https://img.shields.io/badge/License-proprietary-lightgrey)](LICENSE.txt)

**A lightweight world manager by VackStudio.**

VWorld provides a small, dependency-free world management layer for Paper-based Minecraft servers. It is intentionally not a Multiverse replacement: it focuses on world creation, basic world lifecycle management, GameRules, difficulty, spawn points, and reusable presets.

## Compatibility strategy

- **Minimum target:** Minecraft/Paper 1.21.1.
- **Java bytecode:** Java 21.
- **Platform:** Paper is the fully supported platform for world creation, loading, and unloading.
- **Folia:** VWorld declares Folia compatibility and uses global, region, and entity schedulers for the corresponding execution contexts. By default, Folia's public world lifecycle remains disabled because `CraftServer#createWorld`/`unloadWorld` throw `UnsupportedOperationException`. Servers on **Folia 1.21.4, 1.21.5, 1.21.6, 1.21.8, 1.21.11, 26.1.2, 26.2 or 26.3** may opt in with `settings.experimental-folia-bridge: true`, which rebuilds worlds through Folia-internal APIs via reflection (two adapters: the pre-26 and 26.x families); see the Folia limitation section. Existing loaded worlds can always use supported world settings and GameRule operations.
- **Forward compatibility:** The project compiles against the 1.21.1 API, uses Bukkit/Paper public APIs rather than NMS, and uses a reflective GameRule adapter to support both the legacy `GameRule` methods and newer `Registry.GAME_RULE` APIs. This is designed to maximize compatibility with newer releases, but every new Minecraft/Paper line still needs a real server test before it can be certified.
- **No runtime dependencies:** Multiverse-Core, Worlds, VoidGen, Chunky, and WorldEdit are not required.

### Certified live

Paper 1.21.1 (build 133), 1.21.4 (232), 1.21.8 (60), 1.21.11 (132), 26.1.2 (74), and 26.4 (64), plus Folia 26.1.2 (build 8). Each run covered world create/unload/load, restart auto-load, GameRules, presets, difficulty, spawn, reload, corrupt-registry rollback, and the registered tab completer. The End/Nether portal gate was exercised on Paper 1.21.1, Paper 26.4, and Folia 26.1.2 for entry denial, exit allowance, gateway travel, and permission bypass. Trash list/restore/purge was exercised on Paper 1.21.1, Paper 26.4, and Folia 26.1.2. The tab-completion audit (deep permission gating, Folia lifecycle hiding, unsupported-preset hiding, dynamic GameRule pages and typed values, namespaced suffix matching, and player spawn coordinates) was exercised on Paper 1.21.1, Paper 26.4, and Folia 26.1.2 via the probe completer. The experimental Folia bridge was exercised live for Void and Normal create/load/unload, delete/trash round-trips, restart auto-load, and disabled-by-default refusal on Folia 1.21.4 (build 6), 1.21.5 (build 12), 1.21.6 (build 6), 1.21.8 (build 6), 1.21.11 (build 14), 26.1.2 (build 8), 26.2 (build 7) and 26.3 (build 30). Details are in `BUILD_STATUS.md`.

`plugin.yml` declares `api-version: '1.21.1'`, so Paper servers older than 1.21.1 reject the plugin instead of attempting to run an unsupported build.

## Features in 1.1.0

- Create an empty Void world using a built-in, dependency-free `ChunkGenerator`.
- Create a normal Overworld.
- Persist managed-world metadata in `plugins/VWorld/worlds.yml`.
- Automatically reload managed worlds on Paper startup.
- Load and safely unload registered worlds on Paper.
- Protect the primary world from unloading by default.
- Refuse to unload a world while players are inside it.
- List managed and loaded worlds.
- Teleport yourself or another player to a loaded world's spawn with `/vworld teleport <world> [player]`; the async teleport is safe on both Paper and Folia.
- Inspect world environment, kind, difficulty, and spawn.
- Manage GameRules with typed Boolean/Integer validation.
- Resolve GameRules by exact, case-insensitive legacy names or canonical registry keys; ambiguous and punctuation-mangled names are rejected.
- Protect the registry with strict YAML loading, timestamped corrupt-file backups, atomic replacement, external-change detection, and transactional in-memory updates.
- Roll back a just-created world if initialization or registry persistence fails.
- Reject non-finite spawn coordinates (`NaN`, `Infinity`, and `-Infinity`) and Windows-reserved world folder names.
- Apply editable presets (SMP, Spawn, Creative, Resource).
- Set and inspect world difficulty and spawn location.
- Set, add, and query world time; lock or unlock the daylight cycle per world using the version-aware GameRule resolver.
- Adopt an already loaded world into VWorld without moving or rewriting it (`import`).
- Delete a managed, unloaded world by moving its folder to `plugins/VWorld/trash/` first, so the operation is undoable.
- List, restore, and permanently purge trash entries with `/vworld trash`; restore re-registers the world from stored metadata without loading it.
- Version the registry and presets schema, refusing to silently rewrite files written by a newer VWorld build.
- Close the End and/or Nether to players with `/vworld portal`, without restarting and without touching world files.
- Enforce granular permissions (`vworld.read`, `vworld.manage`, `vworld.danger`, `vworld.admin`, `vworld.portal.bypass`) for commands and tab completion.
- Permission- and platform-aware tab completion at every argument depth, including the `rule` alias, dynamic GameRule pages typed by rule type, namespaced-key suffix matching, a player's current coordinates for `spawn set`, world names for `teleport`, and online players for `teleport <world> <player>`.
- Messages: VWorld ships a branded theme — violet gradient prefix, green success/info, orange warning and red error text — and upgrades untouched defaults with a backup while leaving custom lines alone.
- Opt-in experimental Folia world bridge (`settings.experimental-folia-bridge`; Folia 1.21.4-1.21.11 and 26.1.2-26.3 adapters) for create/load/unload/import/delete and restart auto-load through Folia-internal APIs; disabled by default and inert on Paper.
- Expose a small public Bukkit ServicesManager API for VSM and other plugins, including a `teleportPlayer` call.
- Ship a VWorld-branded message theme: violet gradient prefix, green success, orange warning and red error text, with every line overridable in `messages.yml`.

## Build

Requirements:

- JDK 21 or newer (compile target is Java 21).
- Gradle 8.10+.
- Network access to Maven Central and the PaperMC Maven repository to resolve dependencies.

```bash
gradle clean test build
```

Output:

```text
build/libs/VWorld-1.1.0.jar
```

Paper API is declared as `compileOnly` and is not bundled into the plugin JAR.

## Installation

1. Build VWorld.
2. Put `VWorld-1.1.0.jar` into the server's `plugins/` folder.
3. Start or restart the server.
4. Use an operator account or grant `vworld.admin`.

VWorld creates:

- `plugins/VWorld/config.yml`
- `plugins/VWorld/messages.yml`
- `plugins/VWorld/presets.yml`
- `plugins/VWorld/worlds.yml` (created when the first managed world is registered)

`messages.yml` carries a `messages-version` stamp. When an older file is detected, VWorld copies it to `messages.yml.bak-<timestamp>`, replaces only values that still match the bundled legacy text, and adds any keys it is missing. Your own edited strings are never overwritten, so upgrades can introduce new keys without losing your wording. Help is a list rather than a single value, so missing command lines (for example `/vworld portal` or `/vworld teleport`) are inserted before the closing separator instead of being left out. The version 5 upgrade replaced the old world-deleted text that told operators to delete the trash folder manually. The version 6 upgrade applies the VWorld theme (violet gradient prefix plus hex success/warning/error colours) to untouched defaults only, and adds the teleport messages; customised lines stay exactly as written. Delete the version line only if you intend to force a migration again. Missing keys also resolve from the bundled defaults at runtime, so a new message renders even before the file is saved.

`worlds.yml` carries `registry-version: 1` and `presets.yml` carries `presets-version: 1`. A file that declares a newer version than this build supports is never rewritten: registry loading fails closed with a timestamped backup, and preset commands are disabled with a severe console message until the file is restored or VWorld is upgraded. Files without a stamp are treated as version 1 and upgraded on the next write.

## Commands

| Command | Description |
|---|---|
| `/vworld help` | Show help |
| `/vworld create <name> <void\|normal>` | Create a Void or normal Overworld |
| `/vworld import <world> <void\|normal>` | Adopt an already loaded world; the type is stored for future loads |
| `/vworld list` | List loaded and VWorld-managed worlds |
| `/vworld info <world>` | Show world information |
| `/vworld load <world>` | Load a registered VWorld world |
| `/vworld unload <world>` | Safely unload an empty, non-primary world |
| `/vworld teleport <world> [player]` | Teleport yourself (or another player) to a loaded world's spawn |
| `/vworld delete <world> confirm` | Move an unloaded managed world's folder to `plugins/VWorld/trash/` and unregister it |
| `/vworld trash list` | List deleted worlds still in trash |
| `/vworld trash restore <entry>` | Restore a trash entry and register it again (without loading it) |
| `/vworld trash purge <entry> confirm` | Permanently delete one trash entry and its metadata |
| `/vworld difficulty <world> <peaceful\|easy\|normal\|hard>` | Change difficulty |
| `/vworld spawn set <world>` | Set spawn at your current position (you must be in that world) |
| `/vworld spawn set <world> <x> <y> <z>` | Set spawn at coordinates |
| `/vworld spawn get <world>` | Show world spawn |
| `/vworld gamerule list <world> [page]` | List GameRules |
| `/vworld gamerule get <world> <rule>` | Read a GameRule |
| `/vworld gamerule set <world> <rule> <value>` | Set a GameRule |
| `/vworld gamerule reset <world> <rule>` | Restore the platform default for a GameRule |
| `/vworld preset list` | List configured presets |
| `/vworld preset apply <world> <preset>` | Validate and apply a preset |
| `/vworld portal <end\|nether\|both\|status> [open\|close]` | Close or reopen portal travel immediately |
| `/vworld reload` | Reload configuration, messages, and world registry |

Alias: `/vw`

## Permissions

| Node | Default | Grants |
|---|---|---|
| `vworld.read` | op | `help`, `list`, `info`, `time query`, `spawn get`, `gamerule list/get`, `preset list` |
| `vworld.manage` | op | All read permissions plus `load`, `unload`, `difficulty`, time and spawn changes, GameRule changes, and `preset apply` |
| `vworld.danger` | false | All manage permissions plus `create`, `import`, `delete`, `trash`, `portal`, and `reload` |
| `vworld.portal.bypass` | false | Enter the End or Nether while that dimension is closed |
| `vworld.teleport` | op | Teleport yourself to a loaded world's spawn |
| `vworld.teleport.others` | op | Teleport other players to a loaded world's spawn |
| `vworld.admin` | op | Every VWorld permission (child of `danger`, `portal.bypass` and `teleport`) |

Help is public. Tab completion hides subcommands and actions the sender cannot run. Read-only senders still see the mixed read/write roots (`time`, `spawn`, `gamerule`/`rule`, `preset`) with only their read actions, and write arguments stay hidden at every depth (for example `time set`, `gamerule set`, and `preset apply` offer nothing without `vworld.manage`). On Folia the lifecycle roots are hidden, and an unsupported `presets.yml` hides the `preset` root and its arguments. GameRule list pages are generated from the live rule count, `gamerule set` values are typed by the selected rule, namespaced keys also match by suffix (`max` finds `minecraft:max_entity_cramming`), and a player completing `spawn set` coordinates is offered their current X/Y/Z.

## Create a Void Spawn world

```text
/vworld create spawn void
/vworld gamerule list spawn
/vworld preset apply spawn spawn
```

### World time controls

```text
/vworld time set spawn day
/vworld time set spawn 6000
/vworld time add spawn 1200
/vworld time query spawn
/vworld time lock spawn
/vworld time unlock spawn
```

Named time presets are `day` (1000), `noon` (6000), `sunset` (12000), `night` (13000), and `midnight` (18000). Numeric values must be between 0 and 23999. `lock` disables the daylight-cycle GameRule for that world; `unlock` enables it again. The setting is stored by Minecraft as part of the world's data.

A Void world has **no platform**. VWorld places the world's spawn at the configured Y coordinate (`settings.void-spawn-y`, default `80`) but does not create blocks. Paste or build the spawn platform before allowing players to use the world.

## GameRule presets

Presets are editable in `plugins/VWorld/presets.yml` and are loaded once at startup and on `/vworld reload`; commands and tab completion do not re-read the file. VWorld validates the complete preset before changing the world. If a rule or value is invalid, the preset is rejected without applying partial changes. If the server rejects a change part-way through, VWorld restores the previous GameRule values and difficulty instead of leaving the world half-configured.

Presets use canonical namespaced registry keys such as `minecraft:keep_inventory`, `minecraft:spawn_mobs`, and `minecraft:mob_griefing`. The GameRule adapter maps the known renamed rules to their legacy names on older 1.21.x servers. It compares identifiers exactly (case-insensitively) and does not remove punctuation to manufacture matches.

Boolean and Integer GameRules are supported. Other GameRule value types, if introduced by a future API, are intentionally rejected until typed support is added.

## Portal access control

VWorld can close the End and the Nether to players without deleting a world, unloading it, or restarting the server.

```yaml
settings:
  block-end-portals: false
  block-nether-portals: false
```

```text
/vworld portal status
/vworld portal end close
/vworld portal end open
/vworld portal nether close
/vworld portal both open
```

Rules that make this safe in practice:

- **Entry only.** Travel *out* of a closed dimension is always allowed, so closing the End or Nether can never trap a player inside.
- **Instant.** Every portal event reads the live configuration, so `open` takes effect on the very next portal, with no restart and no world file change.
- **The portal may stay lit.** A complete End portal with all twelve eyes simply refuses to teleport while closed. When the operator reopens the End, the same portal works immediately; players do not rebuild it.
- **Frames are untouched.** Inserting an eye into an End portal frame while the End is closed is allowed but warns the player, so nobody wastes eyes on a portal that appears broken.
- **End gateways are not entry.** They only exist inside the End and remain usable, so the return trip always works.
- **Bypass permission.** Players with `vworld.portal.bypass` ignore the gate; `vworld.admin` grants it.
- `allow-nether=false` in `server.properties` remains a valid alternative for the Nether. It is supported by the platform itself and needs a restart.

The state is persisted to `config.yml` before the command reports success; if the file cannot be written, the previous state is restored and an error is shown.

## Trash and restore

Deleting a world does not erase it immediately. VWorld moves the folder to `plugins/VWorld/trash/<name>-<timestamp>-<nano>/` and writes a sibling metadata file (`<entry-id>.vworld-trash.yml`) recording the world name, kind, environment, auto-load flag, creation time, deletion time, and original container-relative folder.

```text
/vworld trash list
/vworld trash restore <entry>
/vworld trash purge <entry> confirm
```

- `<entry>` may be the full entry id shown by `list`, an exact world name, or a unique entry-id prefix. Ambiguous selectors are rejected; use the full id.
- **Restore** moves the folder back to its recorded original location on both storage layouts, re-registers the world with its stored metadata, removes the trash metadata, and leaves the world unloaded. Use `/vworld load <world>` afterwards on Paper.
- Restore refuses a loaded world, an already registered world, an existing target folder, and an invalid recorded path. If registration fails after the folder was moved back, VWorld moves it to trash again.
- **Purge** requires `confirm` and permanently removes only the verified trash entry and its metadata. It cannot target a live world folder.
- Entries created before trash metadata existed are listed with `UNKNOWN` type/environment. Restoring one moves the folder back but does not guess a registration; load it with your world loader, then run `/vworld import <world> <void|normal>`.

Trash list/restore/purge are filesystem and registry operations; they never create, load, or unload a world, so they are also available on Folia. With the experimental bridge enabled, `delete` also works there for bridge-managed worlds.

## World persistence

VWorld stores metadata for worlds it creates in `worlds.yml`. On Paper, managed worlds with `auto-load: true` are loaded by VWorld during startup. For Void worlds, VWorld supplies its empty generator again so newly generated chunks remain empty after a restart.

The registry is loaded strictly. If YAML parsing or entry validation fails, VWorld creates a timestamped `worlds.yml.corrupt-*.bak` copy and disables itself rather than interpreting the file as empty. Registry updates are written to a temporary file and replace the active file only through an atomic move; if the file system does not support atomic replacement, VWorld refuses the write rather than falling back to a potentially destructive overwrite. If the on-disk registry changes unexpectedly while VWorld is running, writes are refused until an explicit reload. If a previously loaded registry file disappears, reload refuses to replace the in-memory data with an empty registry; restore the file or its backup first. The in-memory record map is updated only after the disk commit succeeds.

World folders and already-generated chunks are not deleted if VWorld is disabled or removed. However, a managed Void world needs VWorld present when it is loaded if future chunks must continue to be generated as Void. Removing the plugin does not erase region files, but another loader may not know which generator was used.

## Folia limitation

Folia uses a region-threaded model and currently does not provide a safe compatible runtime world create/load/unload path through its public API. Therefore VWorld disables those operations and managed-world auto-loading on Folia by default rather than risking world corruption. On already-loaded worlds, time, GameRules, difficulty, and presets run on the global region scheduler because Folia treats them as server-wide state; spawn reads and writes run on the target world's region scheduler. On Paper the same calls execute on the ordinary main thread.

The portal gate is fully supported on Folia. It only cancels a player teleport on that player's region thread and reads a configuration value; it never loads, unloads, or edits a world, so it carries none of the lifecycle risk described above.

Trash list/restore/purge are likewise supported on Folia because they only move an unloaded folder between validated roots, update the registry, and never load a world. A restored world stays unloaded on Folia until a supported lifecycle API exists ÃƒÆ’Ã‚Â¢ÃƒÂ¢Ã¢â‚¬Å¡Ã‚Â¬ÃƒÂ¢Ã¢â€šÂ¬Ã‚Â or until the experimental bridge below is enabled and it is loaded.

#### Experimental Folia bridge (opt-in; 1.21.4Ã¢â‚¬â€œ1.21.11 and 26.1.2Ã¢â‚¬â€œ26.3)

```yaml
settings:
  experimental-folia-bridge: true
```

With that setting enabled **and** Folia reporting Minecraft 1.21.4, 1.21.5, 1.21.6, 1.21.8, 1.21.11, 26.1.2, 26.2 or 26.3, VWorld enables its reflective bridge: it rebuilds a `ServerLevel` through the same internal startup path the server itself uses on the global region thread, and unloads by saving per-region, closing the chunk source/entity manager, and removing the level from both server registries. The 1.21.11 adapter follows that line's older per-world `PrimaryLevelData`/storage-access architecture; the 26.1.2 adapter follows the newer loader architecture. Create/load/unload/import/delete and restart auto-load then work for Void and Normal worlds in the built-in environments.

This path is experimental by design: it depends on Folia-internal classes that change between releases, so it refuses every other Folia version, refuses `CUSTOM` environments (their dimension key cannot be reconstructed from a VWorld record), and lowercases dimension path names. Test it on a server copy with backups before production use. The setting has no effect on Paper.

## Public API for other plugins

VWorld registers `studio.vack.vworld.api.VWorldApi` with Bukkit's `ServicesManager`.

```java
RegisteredServiceProvider<VWorldApi> registration =
        Bukkit.getServicesManager().getRegistration(VWorldApi.class);

if (registration != null) {
    VWorldApi vworld = registration.getProvider();
    vworld.createVoidWorld("spawn").whenComplete((world, error) -> {
        if (error != null) {
            plugin.getLogger().severe("VWorld could not create the world: " + error.getMessage());
            return;
        }
        plugin.getLogger().info("Created world: " + world.getName());
    });
}
```

API methods:

- Identity and lookup: `getVersion()`, `getManagedWorldNames()`, `getLoadedWorldNames()`, `isManaged(String)`, `isLoaded(String)`, `getWorldInfo(String)` (kind/environment/loaded/managed/auto-load/spawn/difficulty snapshot)
- Platform flags: `isFolia()`, `isFoliaBridgeEnabled()`, `isLifecycleSupported()`
- Lifecycle (asynchronous, command-identical semantics): `createWorld(String, WorldKind)`, `createVoidWorld(String)`, `createNormalWorld(String)`, `loadWorld(String)`, `unloadWorld(String)`, `importWorld(String, WorldKind)`, `deleteWorld(String)`
- Portal gate: `isEndBlocked()`, `isNetherBlocked()`, `setEndBlocked(boolean)`, `setNetherBlocked(boolean)` (persisted to `config.yml` with the same comment-preserving writer as the command)
- Trash: `getTrashEntries()`, `restoreTrashEntry(String)`, `purgeTrashEntry(String)`
- Teleport: `teleportPlayer(Player, String)` (completes with `false` when the world is not loaded)
- Maintenance: `reload()`

All post-1.0.0 additions are default interface methods, so plugins compiled against the earlier API keep linking. World creation and lifecycle calls complete exceptionally on Folia when the experimental bridge is not enabled for the exact Folia build, matching command behavior.

## Safety

- World names are restricted to safe file-name characters; path traversal and Windows-reserved device names are rejected.
- Existing world folders and existing managed registrations are never overwritten by `create`.
- The primary world cannot be unloaded by default.
- A world cannot be unloaded while players are inside it.
- `delete` requires `confirm`, refuses loaded worlds and the primary world, moves the folder into `plugins/VWorld/trash/` (same-volume move), writes restore metadata beside it, and restores it if registry persistence or metadata writing fails.
- `trash restore` refuses loaded/already-registered worlds and existing or invalid targets, rolls the folder back to trash if re-registration fails, and never loads the restored world.
- `trash purge` requires `confirm` and only deletes a verified direct child of the trash root plus its metadata file.
- Tab completion enforces the same read/manage/danger gates at every argument depth and hides Folia-unsupported lifecycle roots and unsupported-preset roots instead of offering commands that can only fail.
- The experimental Folia bridge is off by default, version-locked to Folia 1.21.4, 1.21.5, 1.21.6, 1.21.8, 1.21.11, 26.1.2, 26.2 and 26.3 (two adapters), runs only on the global region thread, and refuses custom environments it cannot reconstruct safely.
- `import` never creates or moves files; the world must already be loaded so its environment comes from the live server.
- Presets are fully validated before changes are applied; if the server rejects a change part-way through, previous GameRules and difficulty are restored.
- Newly created worlds are unloaded and their newly created folders are removed if initialization or registry persistence fails; if rollback itself fails, VWorld emits a critical message and does not hide the remaining folder.
- `NaN` and infinite spawn coordinates are rejected.
- Closing a dimension never traps a player: only entry is cancelled, and travel back out is always allowed.
- The plugin does not download or execute external files or commands.

## Release verification status

This source project builds with the included Gradle wrapper and passes 100 JUnit tests. It has been live-tested on Paper 1.21.1 build 133, 1.21.4 build 232, 1.21.8 build 60, 1.21.11 build 132, 26.1.2 build 74, 26.4 build 64, and Folia 26.1.2 build 8. Import, delete, trash list/restore/purge, trash rollback paths, permission denial, permission-aware tab completion at every depth, the presets schema gate, the Paper 26.x dimension storage layout, and the End/Nether portal gate were exercised on live servers. With `settings.experimental-folia-bridge: true`, Void and Normal create/load/unload, delete/trash round-trips, and restart auto-load were exercised live on Folia 1.21.4, 1.21.5, 1.21.6, 1.21.8, 1.21.11, 26.1.2, 26.2 and 26.3; with the setting off (the default), Folia lifecycle commands and tab roots remain refused/hidden.
