package studio.vack.vworld.command.sub;

import org.bukkit.command.CommandSender;
import studio.vack.vworld.VWorldPlugin;
import studio.vack.vworld.command.BaseCommand;
import studio.vack.vworld.messages.MessageService;
import studio.vack.vworld.world.WorldManager;
import studio.vack.vworld.world.WorldOperationException;

import java.util.Map;
import java.util.logging.Level;

/**
 * {@code /vworld world <world> delete} moves a managed world to the trash.
 *
 * <p>No confirmation step: the folder is not destroyed, it is moved to
 * {@code plugins/VWorld/trash/} and can be restored or purged from there. When
 * the world is loaded, players are moved to the primary world first and the
 * world is unloaded, so the usual "unload first" dance is not needed. The
 * sequence lives in {@link WorldManager#deleteManagedWorldAsync(String)} so the
 * public API behaves exactly like this command.</p>
 */
public final class DeleteCommand extends BaseCommand {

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
        worlds.deleteManagedWorldAsync(name).whenComplete((outcome, error) -> {
            if (error == null) {
                if (outcome.evictedPlayers() > 0) {
                    send(sender, "world-delete-evicted",
                            Map.of("count", outcome.evictedPlayers(), "world", name));
                }
                if (outcome.trashFolder() == null) {
                    send(sender, "world-deleted-missing-folder", Map.of("world", name));
                } else {
                    send(sender, "world-deleted", Map.of(
                            "world", name, "trash", outcome.trashFolder().getFileName().toString()));
                }
                return;
            }
            reportFailure(sender, name, rootCause(error));
        });
    }

    private void reportFailure(CommandSender sender, String name, Throwable root) {
        if (root instanceof WorldOperationException operation) {
            switch (operation.code()) {
                case PRIMARY_WORLD_PROTECTED -> send(sender, "primary-world-protected");
                case NOT_MANAGED -> send(sender, "world-not-managed", Map.of("world", name));
                case UNSUPPORTED -> send(sender, "folia-world-lifecycle-unsupported");
                case WORLD_BUSY -> send(sender, "world-busy", Map.of("world", name));
                case WORLD_HAS_PLAYERS, WORLD_STILL_LOADED ->
                        send(sender, "world-delete-not-unloaded", Map.of("world", name));
                case ROLLBACK_FAILED -> {
                    plugin.getLogger().log(Level.SEVERE,
                            "World '" + name + "' could not be fully deleted or restored.", operation);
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
            return;
        }
        if (root != null) {
            plugin.getLogger().log(Level.SEVERE, "Failed to delete world '" + name + "'.", root);
        }
        send(sender, "world-delete-failed", Map.of("world", name));
    }
}
