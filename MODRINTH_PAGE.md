# VWorld — Modrinth listing draft (freeze checklist)

## Listing fields

- **Title:** VWorld
- **Summary (short):** Lightweight world management for Paper and Folia — create, load, unload, teleport, presets, portal gates, trash/restore, and a public API.
- **Loaders:** Paper, Folia
- **Game versions (Paper):** 1.21.1, 1.21.4, 1.21.8, 1.21.11, 26.1.2, 26.4
- **Game versions (experimental Folia bridge):** 1.21.4, 1.21.5, 1.21.6, 1.21.8, 1.21.11, 26.1.2, 26.2, 26.3
- **Dependencies:** none required
- **License:** TODO — matches `LICENSE.txt` (proprietary, all rights reserved) unless the project license is changed before upload. Decide first; changing later is messy.

## Description (paste-ready)

**VWorld** is a lightweight, dependency-free world manager for Paper-based servers, with Folia support for world settings, portal gating, and an opt-in experimental world-lifecycle bridge.

### Highlights

- Create Void and Normal worlds; load/unload safely (players inside block unloading; the primary world is protected by default).
- Import worlds that are already loaded; delete managed worlds into a restorable trash with metadata, then restore or purge them.
- Per-world time (`set`/`add`/`query`/`lock`/`unlock`), difficulty, spawn, typed GameRules, and validated presets with rollback.
- Teleport yourself or another player to a loaded world's spawn (`/vworld world <world> teleport [player]`), with a Folia-safe asynchronous teleport.
- Every Void world gets a 3×3 starter platform at `0, 59, 0` (block, radius and Y configurable, disable with `enabled: false`).
- One tidy command tree: all per-world actions live under `/vworld world <world> <action>`; the old flat commands remain hidden aliases. The trash list is a short numbered list.
- A VWorld-branded message theme: violet gradient prefix, green success, orange warning and red error text, fully editable in `messages.yml`.
- Close the End and/or Nether to players instantly (`/vworld portal end close`) — entry is blocked, exit always works, and reopening is immediate with no restart.
- Granular permissions (`vworld.read`, `vworld.manage`, `vworld.danger`, `vworld.teleport`, `vworld.teleport.others`, `vworld.admin`, `vworld.portal.bypass`) enforced at every command and tab-completion depth.
- Strict registry persistence: versioned schema gates, atomic writes, corrupt-file backups, and rollback on failed writes.
- Public ServicesManager API for other plugins: create/load/unload/import/delete, teleport, world info snapshots, trash, portal toggles, and lifecycle/bridge flags.

### Folia note (please read before enabling the bridge)

Folia's public world lifecycle API currently throws `UnsupportedOperationException`. VWorld therefore disables create/load/unload on Folia by default. On the exact builds listed above you may opt in with:

```yaml
settings:
  experimental-folia-bridge: true
```

The bridge rebuilds worlds through Folia-internal APIs by reflection. It is **experimental**, version-locked, and must be retested after every Folia update. Paper remains the fully supported lifecycle platform.

### Commands

`/vworld help`, `create`, `import`, `list`, `info`, `load`, `unload`, `teleport`, `delete`, `trash list/restore/purge`, `difficulty`, `time`, `spawn`, `gamerule` (alias `rule`), `preset`, `portal`, `reload`. Alias: `/vw`.

Full documentation ships in the jar's source README (`README.md` in the source archive).

## Assets checklist (manual, before upload)

- [ ] Square icon (Modrinth project icon)
- [ ] Banner image
- [ ] Gallery screenshots: creating a Void world; `/vworld portal status` closed; trash list/restore; (optional) Folia bridge auto-load log
- [ ] Confirm license selection matches `LICENSE.txt`
- [ ] Confirm versions/loaders above match the uploaded jar (`plugin.yml`: api-version 1.21.1, `folia-supported: true`)

## Freeze rules for 1.1.0 (frozen; 1.2.0 follows)

- This jar is frozen: no feature changes. Critical fixes only, released as 1.1.1+ with a fresh live test cycle.
- Any Folia bridge change requires re-running the full create/load/unload/delete/restart cycle on every affected Folia build.
- Keep the published SHA-256 with the release notes so users can verify their download.
