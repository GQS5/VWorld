package studio.vack.vworld.command.sub;

import org.bukkit.command.CommandSender;
import studio.vack.vworld.VWorldPlugin;
import studio.vack.vworld.command.BaseCommand;
import studio.vack.vworld.messages.MessageService;
import studio.vack.vworld.world.WorldManager;
import studio.vack.vworld.world.WorldOperationException;

import java.nio.file.Path;
import java.util.Map;
import java.util.logging.Level;

/** {@code /vworld delete <world> confirm} moves a managed, unloaded world to trash. */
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
        if (args.length != 3 || !args[2].equalsIgnoreCase("confirm")) {
            usage(sender, "/vworld delete <world> confirm");
            return;
        }
        if (worlds.isFolia() && !worlds.isFoliaBridgeSupported()) {
            send(sender, "folia-world-lifecycle-unsupported");
            return;
        }
        String name = args[1];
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
}
