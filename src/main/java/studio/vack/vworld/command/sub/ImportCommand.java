package studio.vack.vworld.command.sub;

import org.bukkit.command.CommandSender;
import studio.vack.vworld.VWorldPlugin;
import studio.vack.vworld.api.WorldKind;
import studio.vack.vworld.command.BaseCommand;
import studio.vack.vworld.messages.MessageService;
import studio.vack.vworld.util.WorldNameValidator;
import studio.vack.vworld.world.WorldManager;
import studio.vack.vworld.world.WorldOperationException;

import java.util.Map;
import java.util.logging.Level;

/** {@code /vworld import <world> <type>} adopts a loaded world or an existing world folder. */
public final class ImportCommand extends BaseCommand {

    public ImportCommand(VWorldPlugin plugin, WorldManager worlds, MessageService messages) {
        super(plugin, worlds, messages);
    }

    @Override
    public String name() {
        return "import";
    }

    @Override
    public String permission() {
        return "vworld.danger";
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (args.length != 3) {
            usage(sender, "/vworld import <world> <void|normal|flat|nether|end>");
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
        // The import touches the live Bukkit world map and writes worlds.yml, so
        // it must run on the platform lifecycle thread, never on the command thread.
        worlds.importWorldAsync(name, kind).whenComplete((record, error) -> {
            if (error == null) {
                send(sender, "world-imported", Map.of(
                        "world", record.name(), "type", record.kind().name()));
                return;
            }
            Throwable root = rootCause(error);
            if (!(root instanceof WorldOperationException operation)) {
                plugin.getLogger().log(Level.SEVERE, "Failed to import world '" + name + "'.", root);
                send(sender, "world-import-failed", Map.of("world", name));
                return;
            }
            switch (operation.code()) {
                case WORLD_BUSY -> send(sender, "world-busy", Map.of("world", name));
                case ALREADY_MANAGED -> send(sender, "world-already-managed", Map.of("world", name));
                case FOLDER_MISSING -> send(sender, "world-import-no-folder", Map.of("world", name));
                case NOT_A_WORLD_FOLDER -> send(sender, "world-import-not-a-world", Map.of("world", name));
                case DUPLICATE_WORLD_ID -> send(sender, "world-import-duplicate-id", Map.of("world", name));
                case TYPE_MISMATCH -> send(sender, "world-import-wrong-type",
                        Map.of("world", name, "type", kind.name()));
                case INVALID_NAME -> send(sender, "invalid-name");
                case UNSUPPORTED -> send(sender, "folia-world-lifecycle-unsupported");
                case REGISTRY_SAVE_FAILED -> {
                    plugin.getLogger().log(Level.SEVERE,
                            "World import was not persisted for '" + name + "'.", operation);
                    send(sender, "world-import-failed", Map.of("world", name));
                }
                default -> {
                    plugin.getLogger().log(Level.SEVERE, "Failed to import world '" + name + "'.", operation);
                    send(sender, "world-import-failed", Map.of("world", name));
                }
            }
        });
    }
}
