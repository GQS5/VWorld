package studio.vack.vworld.command.sub;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import studio.vack.vworld.VWorldPlugin;
import studio.vack.vworld.command.BaseCommand;
import studio.vack.vworld.messages.MessageService;
import studio.vack.vworld.world.WorldManager;
import studio.vack.vworld.world.WorldOperationException;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;

/**
 * {@code /vworld world <world> delete} moves a managed world to the trash.
 *
 * <p>No confirmation step: the folder is not destroyed, it is moved to
 * {@code plugins/VWorld/trash/} and can be restored or purged from there. When
 * the world is loaded, players are moved to the primary world first and the
 * world is unloaded, so the usual "unload first" dance is not needed.</p>
 */
public final class DeleteCommand extends BaseCommand {

    private static final int UNLOAD_RETRIES = 3;

    public DeleteCommand(VWorldPlugin plugin, WorldManager worlds, MessageService messages) {
        super(plugin, worlds, messages);
    }

    @Override
    public String name() {
        return "delete";
    }

    @Override
    public String permission() {
        return "vworld.danger";
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (args.length < 2 || args.length > 3
                || (args.length == 3 && !args[2].equalsIgnoreCase("confirm"))) {
            usage(sender, "/vworld world <world> delete");
            return;
        }
        if (worlds.isFolia() && !worlds.isFoliaBridgeSupported()) {
            send(sender, "folia-world-lifecycle-unsupported");
            return;
        }
        String name = args[1];
        scheduleGlobal(sender, () -> prepare(sender, name));
    }

    private void prepare(CommandSender sender, String name) {
        World world = worlds.getLoadedWorld(name);
        if (world == null) {
            delete(sender, name);
            return;
        }
        if (isProtectedPrimary(world)) {
            send(sender, "primary-world-protected");
            return;
        }
        List<Player> players = new ArrayList<>(world.getPlayers());
        if (players.isEmpty()) {
            unloadThenDelete(sender, name, 0);
            return;
        }

        World primary = Bukkit.getWorlds().get(0);
        Location destination = primary.getSpawnLocation();
        List<CompletableFuture<?>> moves = new ArrayList<>();
        for (Player player : players) {
            moves.add(player.teleportAsync(destination));
        }
        CompletableFuture.allOf(moves.toArray(CompletableFuture[]::new))
                .whenComplete((ignored, error) -> scheduleGlobal(sender, () -> {
                    if (error != null) {
                        plugin.getLogger().log(Level.WARNING,
                                "Could not move players out of '" + name + "' before deleting it.", error);
                        send(sender, "world-delete-failed", Map.of("world", name));
                        return;
                    }
                    send(sender, "world-delete-evicted",
                            Map.of("count", players.size(), "world", name));
                    unloadThenDelete(sender, name, 0);
                }));
    }

    private void unloadThenDelete(CommandSender sender, String name, int attempt) {
        worlds.unloadWorldAsync(name).whenComplete((unloaded, error) -> {
            if (error == null && Boolean.TRUE.equals(unloaded)) {
                scheduleGlobal(sender, () -> delete(sender, name));
                return;
            }
            Throwable root = rootCause(error);
            if (root instanceof WorldOperationException operation
                    && operation.code() == WorldOperationException.Code.WORLD_HAS_PLAYERS
                    && attempt < UNLOAD_RETRIES) {
                // A just-finished async teleport can still be reflected in the
                // world's player list for a tick; retry briefly instead of
                // failing the delete.
                Bukkit.getGlobalRegionScheduler().runDelayed(plugin,
                        task -> unloadThenDelete(sender, name, attempt + 1), 2L);
                return;
            }
            scheduleGlobal(sender, () -> reportUnloadFailure(sender, name, root));
        });
    }

    private void reportUnloadFailure(CommandSender sender, String name, Throwable root) {
        if (root instanceof WorldOperationException operation) {
            switch (operation.code()) {
                case WORLD_HAS_PLAYERS -> send(sender, "world-delete-not-unloaded", Map.of("world", name));
                case PRIMARY_WORLD_PROTECTED -> send(sender, "primary-world-protected");
                case NOT_MANAGED -> send(sender, "world-not-managed", Map.of("world", name));
                case NOT_LOADED -> delete(sender, name);
                case UNSUPPORTED -> send(sender, "folia-world-lifecycle-unsupported");
                default -> {
                    plugin.getLogger().log(Level.WARNING,
                            "Could not unload '" + name + "' before deleting it.", operation);
                    send(sender, "world-unload-failed", Map.of("world", name));
                }
            }
            return;
        }
        if (root != null) {
            plugin.getLogger().log(Level.WARNING,
                    "Could not unload '" + name + "' before deleting it.", root);
        }
        send(sender, "world-delete-failed", Map.of("world", name));
    }

    private void delete(CommandSender sender, String name) {
        try {
            Path trash = worlds.deleteWorld(name);
            if (trash == null) {
                send(sender, "world-deleted-missing-folder", Map.of("world", name));
            } else {
                send(sender, "world-deleted", Map.of(
                        "world", name, "trash", trash.getFileName().toString()));
            }
        } catch (WorldOperationException operation) {
            switch (operation.code()) {
                case NOT_MANAGED -> send(sender, "world-not-managed", Map.of("world", name));
                case WORLD_STILL_LOADED -> send(sender, "world-delete-not-unloaded", Map.of("world", name));
                case PRIMARY_WORLD_PROTECTED -> send(sender, "primary-world-protected");
                case UNSUPPORTED -> send(sender, "folia-world-lifecycle-unsupported");
                case ROLLBACK_FAILED -> {
                    plugin.getLogger().log(Level.SEVERE,
                            "Registry save failed and world '" + name + "' could not be restored from trash.",
                            operation);
                    send(sender, "world-delete-rollback-failed", Map.of("world", name));
                }
                case REGISTRY_SAVE_FAILED -> {
                    plugin.getLogger().log(Level.SEVERE,
                            "World '" + name + "' could not be removed from the registry.", operation);
                    send(sender, "world-delete-failed", Map.of("world", name));
                }
                default -> {
                    plugin.getLogger().log(Level.SEVERE, "Failed to delete world '" + name + "'.", operation);
                    send(sender, "world-delete-failed", Map.of("world", name));
                }
            }
        }
    }

    private boolean isProtectedPrimary(World world) {
        if (!plugin.getConfig().getBoolean("settings.protect-primary-world", true)) {
            return false;
        }
        return !Bukkit.getWorlds().isEmpty()
                && Bukkit.getWorlds().get(0).getUID().equals(world.getUID());
    }
}
