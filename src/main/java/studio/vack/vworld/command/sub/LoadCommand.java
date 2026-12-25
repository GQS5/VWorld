package studio.vack.vworld.command.sub;

import org.bukkit.command.CommandSender;
import studio.vack.vworld.VWorldPlugin;
import studio.vack.vworld.command.BaseCommand;
import studio.vack.vworld.messages.MessageService;
import studio.vack.vworld.world.WorldManager;
import studio.vack.vworld.world.WorldOperationException;

import java.util.Map;
import java.util.logging.Level;

/** {@code /vworld world <world> load} */
public final class LoadCommand extends BaseCommand {

    public LoadCommand(VWorldPlugin plugin, WorldManager worlds, MessageService messages) {
        super(plugin, worlds, messages);
    }

    @Override
    public String name() {
        return "load";
    }

    @Override
    public String permission() {
        return "vworld.manage";
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (args.length != 2) {
            usage(sender, "/vworld world <world> load");
            return;
        }
        if (worlds.isFolia() && !worlds.isFoliaBridgeSupported()) {
            send(sender, "folia-world-lifecycle-unsupported");
            return;
        }
        String name = args[1];
        worlds.loadWorldAsync(name).whenComplete((world, error) -> {
            if (error == null) {
                send(sender, "world-loaded", Map.of("world", world.getName()));
                return;
            }
            Throwable root = rootCause(error);
            if (root instanceof WorldOperationException operation) {
                switch (operation.code()) {
                    case NOT_MANAGED -> send(sender, "world-not-managed", Map.of("world", name));
                    case WORLD_BUSY -> send(sender, "world-busy", Map.of("world", name));
                    case ALREADY_LOADED -> send(sender, "world-exists-loaded", Map.of("world", name));
                    case FOLDER_MISSING -> send(sender, "world-folder-missing", Map.of("world", name));
                    case INVALID_NAME -> send(sender, "invalid-name");
                    case UNSUPPORTED -> send(sender, "folia-world-lifecycle-unsupported");
                    default -> {
                        plugin.getLogger().log(Level.WARNING,
                                "Could not load world '" + name + "'.", root);
                        send(sender, "world-load-failed", Map.of("world", name));
                    }
                }
                return;
            }
            plugin.getLogger().log(Level.WARNING, "Could not load world '" + name + "'.", root);
            send(sender, "world-load-failed", Map.of("world", name));
        });
    }
}
