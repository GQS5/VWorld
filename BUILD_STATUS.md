# VWorld 1.3.0 - Build and verification status

Results for older versions are in the git history of this file.

## Unit tests

`./gradlew clean test build --rerun-tasks --no-build-cache` (Gradle 8.14.3, JDK 21): 151 tests, 0 failures. One of them needs symbolic links and is skipped on Windows; it runs on Linux.

Two builds of the same source gave the same jar.

## Live tests

[`livetest/live-test.mjs`](livetest) started a real server for each version, with the same release jar, and restarted it once. "Player" means a real client joined it.

| Server | Build | Java | Player | Checks passed |
| --- | --- | --- | --- | --- |
| Paper 1.21.1 | 133 | 21 | yes | 71 of 71 |
| Paper 1.21.11 | 132 | 21 | yes | 71 of 71 |
| Paper 26.3 | 278 | 25 | no | 30 of 30 |
| Folia 1.21.4 | 6 | 21 | yes | 70 of 70 |
| Folia 1.21.5 | 12 | 21 | yes | 70 of 70 |
| Folia 1.21.6 | 6 | 21 | yes | 70 of 70 |
| Folia 1.21.8 | 6 | 21 | yes | 70 of 70 |
| Folia 1.21.11 | 14 | 21 | yes | 71 of 71 |
| Folia 26.1.2 | 8 | 25 | yes | 69 of 69 |
| Folia 26.2 | 7 | 25 | no | 30 of 30 |
| Folia 26.3 | 31 | 25 | no | 30 of 30 |

The number differs because some checks do not apply everywhere: `/ride` does not exist on Folia before 1.21.11, and 26.x stores world ids differently.

Every run covers:

- creating all five world types, the seed, and unload, load and automatic loading after a restart
- importing a folder, and refusing a missing folder (on 1.21.x also a copy with the same id and a wrong dimension)
- delete, trash list, restore, purge, and repeating a purge number
- no errors in the log, and a clean stop

Runs with a player add:

- a safe spawn in new Nether, End, flat and Void worlds
- unloading or deleting a world while a player teleports into it (VWorld and vanilla teleports, both orders)
- unloading a world while a player logs in to it, and while a second login replaces the first
- closed and open Nether and End portals, on foot, riding (where `/ride` exists) and with an ender pearl
- a delete that is refused does not move the players

Separate runs covered:

- delete, restore and purge with the trash on another disk (Paper 1.21.11)
- importing a 1.21.11 world folder on Paper 26.3, Folia 26.1.2 and Folia 26.3
- updating from 1.2.5 with an existing world and a closed portal (Paper 1.21.1)

## Not tested

- Players on 26.2 and newer: the test client does not support those versions yet.
- Paper 1.21.4, 1.21.8, 26.1.2 and 26.4 with 1.3.0. They were last tested with 1.2.
- The message for a login while a world has been saving for more than 15 seconds.
- A crash of the server in the middle of a delete to another disk.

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

- Folia has no public API to create or unload worlds. The bridge uses internal APIs, works only on the versions listed above, and has to be tested again after every Folia update. It refuses `CUSTOM` environments.
- If another plugin teleports a player into a world in the last moment of its unload, after VWorld's final check, that player can still freeze on Folia. VWorld's own teleports, logins and every teleport that started earlier are covered.
- Trash entries without readable metadata restore their folder only; import the world afterwards.
- Registry writes stay synchronous on purpose: undoing a failed world creation needs to know that the write failed.
- Void worlds get the starter platform (3x3 bedrock at y=59 by default); `enabled: false` gives a fully empty world.
