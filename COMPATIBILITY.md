# VWorld compatibility policy

## Minimum supported line

VWorld 1.2.5 is built against Paper API `1.21.1-R0.1-SNAPSHOT` and declares `api-version: '1.21.1'`. It is intended for Paper 1.21.1 and later. Java source and bytecode target 21.

## Why compile against 1.21.1?

Compiling against the oldest supported API avoids linking the plugin against methods that do not exist on 1.21.1. Newer server implementations generally retain older Bukkit/Paper API methods, but this is not a guarantee against every future breaking change.

## Compatibility practices

- Use Bukkit/Paper public APIs only; no CraftBukkit or NMS references.
- Avoid direct references to API classes/fields introduced after 1.21.1.
- Resolve GameRules reflectively through the newer registry when available and fall back to the legacy `GameRule.values()` API. Match legacy names and canonical keys exactly; never use fuzzy punctuation-stripping lookup.
- Read GameRule defaults from the newer `GameRule.getDefaultValue()` method when present, with a reflective fallback to the older `World.getGameRuleDefault(GameRule)` method.
- Detect Folia using Paper build-brand metadata when present, with conservative fallbacks for older builds.
- Use the global scheduler for server-wide operations (including world time, GameRules, difficulty, and presets), the target world's region scheduler for region-scoped operations such as spawn location changes, and entity schedulers for player messages. Portal events already execute on the owning thread, so their messages are sent directly instead of being rescheduled.
- Keep portal gating free of any world-lifecycle call, so the same implementation is safe on Paper and Folia.
- Keep trash restore/purge behind validated filesystem roots: original paths must resolve inside the world container, purge targets must be direct trash children, and neither operation loads a world.
- Gate tab completion by the same permission and platform rules as execution at every argument depth; read-capable mixed commands still complete their read actions, lifecycle roots are hidden where unsupported, and GameRule pages/values come from the live registry snapshot.
- Keep the Folia bridge reflective and version-locked: it compiles only against the Bukkit API, activates solely on the verified Folia builds (1.21.4, 1.21.5, 1.21.6, 1.21.8, 1.21.11, 26.1.2, 26.2, 26.3; two adapters) as a built-in feature that cannot be disabled from configuration, refuses custom environments, and must be revalidated after every Folia update.
- Grow the public API only through default methods so existing consumers keep linking; lifecycle futures must mirror command scheduling and failure codes.
- Keep the plugin's API floor at 1.21.1 unless a deliberate breaking minimum-version change is approved.

## Certification matrix

Before calling a server version officially tested, perform a clean startup and exercise all applicable commands on that exact server build.

| Server | Intended support | Certification status |
|---|---|---|
| Paper 1.21.1 | Full | Live-tested (build 133, JDK 21) |
| Paper 1.21.4 | Full | Live-tested (build 232, JDK 21) |
| Paper 1.21.8 | Full | Live-tested (build 60, JDK 21) |
| Paper 1.21.11 | Full | Live-tested (build 132, JDK 21) |
| Paper 26.1.2 | Full | Live-tested (build 74, JDK 25) |
| Paper 26.4 | Full | Live-tested (build 64, JDK 25) |
| Folia 26.1.2 | Limited settings support; built-in bridge active for world lifecycle | Live-tested (build 8, JDK 25) |
| Folia 1.21.11 | Limited settings support; built-in bridge active for world lifecycle | Live-tested (build 14, JDK 21) |
| Folia 1.21.8 | Limited settings support; built-in bridge active for world lifecycle | Live-tested (build 6, JDK 21) |
| Folia 1.21.6 | Limited settings support; built-in bridge active for world lifecycle | Live-tested (build 6, JDK 21) |
| Folia 1.21.5 | Limited settings support; built-in bridge active for world lifecycle | Live-tested (build 12, JDK 21) |
| Folia 1.21.4 | Limited settings support; built-in bridge active for world lifecycle | Live-tested (build 6, JDK 21) |
| Folia 26.2 | Limited settings support; built-in bridge active for world lifecycle | Live-tested (build 7, JDK 25) |
| Folia 26.3 | Limited settings support; built-in bridge active for world lifecycle | Live-tested (build 30, JDK 25) |

A version is not certified solely because the plugin loader accepts the JAR. Test world creation, restart auto-load, Void generation, GameRule enumeration, preset application, difficulty, spawn changes, import, delete, trash restore/purge, permissions, deep tab completion, portal gating, and safe unload on a disposable test server. The built-in bridge additionally requires a create/load/unload/restart cycle on the exact Folia build before production use.

The matrix above records the last certified Folia runs. VWorld 1.2.4 changed the Folia unload scheduling (no blocking joins) and platform task handling, so those Folia entries must be re-run before 1.2.4 is considered Folia-certified.

## World storage layout

The 1.21.x line stores each world in its own folder directly below the server container (`<container>/<name>`). Starting with the 26.x line Paper stores worlds as dimensions below the primary world (`world/dimensions/minecraft/<name>`), and `getWorldFolder()` reports that nested path for the overworld too.

VWorld does not hardcode either layout. A loaded world always reports its real folder, and for unloaded worlds VWorld checks the container path first and then walks up from the primary world until it finds the directory that owns `dimensions/`. This is used by load-candidate checks, `load`, duplicate-folder rejection, `delete`, trash restore targets, and create rollback. New trash entries also record their container-relative original path, so restore returns a world to the layout it came from. Both layouts are live-tested on the versions in the matrix above.
