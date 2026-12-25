package studio.vack.vworld.command.sub;

import org.bukkit.command.CommandSender;
import studio.vack.vworld.VWorldPlugin;
import studio.vack.vworld.command.BaseCommand;
import studio.vack.vworld.messages.MessageService;
import studio.vack.vworld.world.WorldManager;
import studio.vack.vworld.world.WorldOperationException;

import java.util.Map;
import java.util.logging.Level;

/** {@code /vworld world <world> unload} */
public final class UnloadCommand extends BaseCommand {

    public UnloadCommand(VWorldPlugin plugin, WorldManager worlds, MessageService messages) {
        super(plugin, worlds, messages);
    }

    @Override
    public String name() {
        return "unload";
    }

    @Override
    public String permission() {
        return "vworld.manage";
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (args.length != 2) {
            usage(sender, "/vworld world <world> unload");
            return;
        }
        if (worlds.isFolia() && !worlds.isFoliaBridgeSupported()) {
            send(sender, "folia-world-lifecycle-unsupported");
            return;
        }
        String name = args[1];
        worlds.unloadWorldAsync(name).whenComplete((unloaded, error) -> {
            if (error == null) {
                if (Boolean.TRUE.equals(unloaded)) {
                    send(sender, "world-unloaded", Map.of("world", name));
                } else {
                    send(sender, "world-unload-failed", Map.of("world", name));
                }
                return;
            }
            Throwable root = rootCause(error);
            if (root instanceof WorldOperationException operation) {
                switch (operation.code()) {
                    case WORLD_HAS_PLAYERS -> send(sender, "world-has-players", Map.of("world", name));
                    case WORLD_BUSY -> send(sender, "world-busy", Map.of("world", name));
                    case PRIMARY_WORLD_PROTECTED -> send(sender, "primary-world-protected");
                    case NOT_MANAGED -> send(sender, "world-not-managed", Map.of("world", name));
                    case NOT_LOADED -> send(sender, "world-not-found", Map.of("world", name));
                    case UNSUPPORTED -> send(sender, "folia-world-lifecycle-unsupported");
                    default -> {
                        plugin.getLogger().log(Level.WARNING,
                                "Could not unload world '" + name + "'.", root);
                        send(sender, "world-unload-failed", Map.of("world", name));
                    }
                }
                return;
            }
            plugin.getLogger().log(Level.WARNING, "Could not unload world '" + name + "'.", root);
            send(sender, "world-unload-failed", Map.of("world", name));
        });
    }
}
