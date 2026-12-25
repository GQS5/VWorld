# Live test

Starts a real Paper or Folia server, joins it with a real player (mineflayer) and checks what unit tests cannot: world creation, import, unloading while a player teleports or logs in, portals, trash, and a restart.

Use a throwaway server. The test creates and deletes worlds named `vt_*`.

1. Make a server folder with `server.jar`, `eula.txt` (`eula=true`), a `server.properties` with `server-port` and `online-mode=false`, and the VWorld jar in `plugins/`.
2. Run:

```bash
npm install
node live-test.mjs <server folder>
```

| Option | Use |
|---|---|
| `--no-bot` | Skip the player tests, for Minecraft versions mineflayer does not support yet |
| `--mc <version>` | Client version for the player; found automatically by default |
| `--java <path>` | Java to start the server with (26.x needs Java 25) |

Start from a folder without `vt_*` worlds. The exit code is 0 when every check passed.
