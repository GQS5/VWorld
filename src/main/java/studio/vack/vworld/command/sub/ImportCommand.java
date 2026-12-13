package studio.vack.vworld.command.sub;

import org.bukkit.command.CommandSender;
import studio.vack.vworld.VWorldPlugin;
import studio.vack.vworld.api.WorldKind;
import studio.vack.vworld.command.BaseCommand;
import studio.vack.vworld.messages.MessageService;
import studio.vack.vworld.util.WorldNameValidator;
import studio.vack.vworld.world.WorldManager;
import studio.vack.vworld.world.WorldOperationException;
import studio.vack.vworld.world.WorldRecord;

import java.util.Map;
import java.util.logging.Level;

/** {@code /vworld import <name> <normal|void>} adopts an already loaded world. */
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
            usage(sender, "/vworld import <world> <void|normal>");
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
        try {
            WorldRecord record = worlds.importWorld(name, kind);
            send(sender, "world-imported", Map.of(
                    "world", record.name(), "type", record.kind().name()));
        } catch (WorldOperationException operation) {
            switch (operation.code()) {
                case NOT_LOADED -> send(sender, "world-import-not-loaded", Map.of("world", name));
                case ALREADY_MANAGED -> send(sender, "world-already-managed", Map.of("world", name));
                case FOLDER_MISSING -> send(sender, "world-folder-missing", Map.of("world", name));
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
        }
    }
}
