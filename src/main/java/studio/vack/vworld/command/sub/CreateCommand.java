package studio.vack.vworld.command.sub;

import org.bukkit.command.CommandSender;
import studio.vack.vworld.VWorldPlugin;
import studio.vack.vworld.api.WorldKind;
import studio.vack.vworld.command.BaseCommand;
import studio.vack.vworld.messages.MessageService;
import studio.vack.vworld.util.SeedParser;
import studio.vack.vworld.util.WorldNameValidator;
import studio.vack.vworld.world.WorldManager;
import studio.vack.vworld.world.WorldOperationException;
import studio.vack.vworld.world.VoidPlatform;

import java.util.Map;
import java.util.logging.Level;

/** {@code /vworld create <name> <type> [seed]} */
public final class CreateCommand extends BaseCommand {

    public CreateCommand(VWorldPlugin plugin, WorldManager worlds, MessageService messages) {
        super(plugin, worlds, messages);
    }

    @Override
    public String name() {
        return "create";
    }

    @Override
    public String permission() {
        return "vworld.danger";
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (args.length < 3 || args.length > 4) {
            usage(sender, "/vworld create <name> <void|normal|flat|nether|end> [seed]");
            return;
        }
        if (worlds.isFolia() && !worlds.isFoliaBridgeSupported()) {
            send(sender, "folia-world-lifecycle-unsupported");
            return;
        }
        WorldKind kind;
        try {
            kind = WorldKind.parse(args[2]);
        } catch (IllegalArgumentException exception) {
            send(sender, "invalid-type");
            return;
        }
        String invalid = WorldNameValidator.validate(args[1]);
        if (invalid != null) {
            send(sender, "invalid-name");
            return;
        }

        String name = args[1];
        Long seed = args.length == 4 ? SeedParser.parse(args[3]) : null;
        worlds.createWorldAsync(name, kind, seed).whenComplete((world, error) -> {
            if (error == null) {
                send(sender, "world-created", Map.of("world", world.getName(), "type", kind.name()));
                if (kind == WorldKind.VOID) {
                    VoidPlatform platform = VoidPlatform.from(plugin.getConfig());
                    if (platform.enabled()) {
                        int size = platform.radius() * 2 + 1;
                        send(sender, "void-platform-created", Map.of(
                                "size", size,
                                "block", platform.material().name(),
                                "location", "0, " + platform.y() + ", 0"));
                    } else {
                        send(sender, "void-warning");
                    }
                }
                return;
            }
            Throwable root = rootCause(error);
            if (root instanceof WorldOperationException operation) {
                switch (operation.code()) {
                    case WORLD_BUSY -> send(sender, "world-busy", Map.of("world", name));
                    case ALREADY_LOADED -> send(sender, "world-exists-loaded", Map.of("world", name));
                    case FOLDER_EXISTS -> send(sender, "world-exists-folder", Map.of("world", name));
                    case ALREADY_MANAGED -> send(sender, "world-already-managed", Map.of("world", name));
                    case INVALID_NAME -> send(sender, "invalid-name");
                    case REGISTRY_SAVE_FAILED -> {
                        plugin.getLogger().log(Level.SEVERE,
                                "World creation was rolled back because registry persistence failed.", root);
                        send(sender, "world-create-rolled-back", Map.of("world", name));
                    }
                    case ROLLBACK_FAILED -> {
                        plugin.getLogger().log(Level.SEVERE,
                                "World registry save failed and rollback was incomplete.", root);
                        send(sender, "world-create-rollback-failed", Map.of("world", name));
                    }
                    default -> {
                        plugin.getLogger().log(Level.SEVERE,
                                "Failed to create world '" + name + "'.", root);
                        send(sender, "world-create-failed", Map.of("world", name));
                    }
                }
                return;
            }
            plugin.getLogger().log(Level.SEVERE, "Failed to create world '" + name + "'.", root);
            send(sender, "world-create-failed", Map.of("world", name));
        });
    }
}
