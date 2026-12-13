package studio.vack.vworld.command.sub;

import org.bukkit.command.CommandSender;
import studio.vack.vworld.VWorldPlugin;
import studio.vack.vworld.command.BaseCommand;
import studio.vack.vworld.messages.MessageService;
import studio.vack.vworld.world.TrashEntry;
import studio.vack.vworld.world.WorldManager;
import studio.vack.vworld.world.WorldOperationException;

import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;

/** {@code /vworld trash <list|restore|purge> ...} inspects and manages deleted worlds. */
public final class TrashCommand extends BaseCommand {

    private static final DateTimeFormatter DELETED_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());

    public TrashCommand(VWorldPlugin plugin, WorldManager worlds, MessageService messages) {
        super(plugin, worlds, messages);
    }

    @Override
    public String name() {
        return "trash";
    }

    @Override
    public String permission() {
        return "vworld.danger";
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (args.length < 2) {
            usage(sender, "/vworld trash <list|restore <entry>|purge <entry> confirm>");
            return;
        }
        String action = args[1].toLowerCase(java.util.Locale.ROOT);
        switch (action) {
            case "list" -> {
                if (args.length != 2) {
                    usage(sender, "/vworld trash list");
                    return;
                }
                scheduleGlobal(sender, () -> sendTrashList(sender));
            }
            case "restore" -> {
                if (args.length != 3) {
                    usage(sender, "/vworld trash restore <entry>");
                    return;
                }
                String selector = args[2];
                scheduleGlobal(sender, () -> restore(sender, selector));
            }
            case "purge" -> {
                if (args.length != 4 || !args[3].equalsIgnoreCase("confirm")) {
                    usage(sender, "/vworld trash purge <entry> confirm");
                    return;
                }
                String selector = args[2];
                scheduleGlobal(sender, () -> purge(sender, selector));
            }
            default -> usage(sender, "/vworld trash <list|restore <entry>|purge <entry> confirm>");
        }
    }

    private void sendTrashList(CommandSender sender) {
        List<TrashEntry> entries;
        try {
            entries = worlds.listTrashEntries();
        } catch (IOException exception) {
            plugin.getLogger().log(Level.SEVERE, "Could not list the VWorld trash directory.", exception);
            send(sender, "trash-list-failed");
            return;
        }
        send(sender, "trash-header", Map.of("count", entries.size()));
        if (entries.isEmpty()) {
            send(sender, "trash-empty");
            return;
        }
        for (TrashEntry entry : entries) {
            send(sender, "trash-entry", Map.of(
                    "id", entry.id(),
                    "world", entry.worldName() == null ? "?" : entry.worldName(),
                    "type", entry.kind() == null ? "UNKNOWN" : entry.kind().name(),
                    "environment", entry.environment() == null ? "UNKNOWN" : entry.environment().name(),
                    "deleted", formatDeletedAt(entry.deletedAt()),
                    "registered", entry.canRegister() ? "&aYes" : "&eNo metadata"));
        }
    }

    private void restore(CommandSender sender, String selector) {
        try {
            TrashEntry restored = worlds.restoreTrashEntry(selector);
            if (restored.canRegister()) {
                send(sender, "trash-restored", Map.of(
                        "world", restored.worldName(),
                        "id", restored.id(),
                        "target", displayTarget(restored)));
            } else {
                send(sender, "trash-restored-unregistered", Map.of(
                        "world", restored.worldName(),
                        "id", restored.id()));
            }
        } catch (WorldOperationException operation) {
            handleFailure(sender, selector, "restore", operation);
        }
    }

    private void purge(CommandSender sender, String selector) {
        try {
            TrashEntry purged = worlds.purgeTrashEntry(selector);
            send(sender, "trash-purged", Map.of(
                    "id", purged.id(),
                    "world", purged.worldName() == null ? "?" : purged.worldName()));
        } catch (WorldOperationException operation) {
            handleFailure(sender, selector, "purge", operation);
        }
    }

    private void handleFailure(CommandSender sender, String selector, String action,
                               WorldOperationException operation) {
        switch (operation.code()) {
            case TRASH_ENTRY_NOT_FOUND -> send(sender, "trash-not-found", Map.of("entry", selector));
            case TRASH_ENTRY_AMBIGUOUS -> send(sender, "trash-ambiguous", Map.of("entry", selector));
            case TRASH_WORLD_LOADED -> send(sender, "trash-world-loaded", Map.of("entry", selector));
            case TRASH_WORLD_MANAGED -> send(sender, "trash-world-managed", Map.of("entry", selector));
            case TRASH_TARGET_EXISTS -> send(sender, "trash-target-exists", Map.of("entry", selector));
            case TRASH_TARGET_INVALID -> send(sender, "trash-target-invalid", Map.of("entry", selector));
            case UNSUPPORTED -> send(sender, "folia-world-lifecycle-unsupported");
            case ROLLBACK_FAILED -> {
                plugin.getLogger().log(Level.SEVERE,
                        "Trash " + action + " failed and the folder could not be moved back for '" + selector + "'.",
                        operation);
                send(sender, "trash-rollback-failed", Map.of("entry", selector));
            }
            case REGISTRY_SAVE_FAILED -> {
                plugin.getLogger().log(Level.SEVERE,
                        "Trash restore of '" + selector + "' could not be registered.", operation);
                send(sender, "trash-restore-failed", Map.of("entry", selector));
            }
            case TRASH_PURGE_FAILED -> {
                plugin.getLogger().log(Level.SEVERE,
                        "Trash purge of '" + selector + "' failed.", operation);
                send(sender, "trash-purge-failed", Map.of("entry", selector));
            }
            case TRASH_RESTORE_FAILED -> {
                plugin.getLogger().log(Level.SEVERE,
                        "Trash restore of '" + selector + "' failed.", operation);
                send(sender, "trash-restore-failed", Map.of("entry", selector));
            }
            default -> {
                plugin.getLogger().log(Level.SEVERE,
                        "Trash " + action + " failed for '" + selector + "'.", operation);
                send(sender, action.equals("purge") ? "trash-purge-failed" : "trash-restore-failed",
                        Map.of("entry", selector));
            }
        }
    }

    private static String displayTarget(TrashEntry restored) {
        if (restored.originalPath() != null && !restored.originalPath().isBlank()) {
            return restored.originalPath();
        }
        return restored.folder().getFileName().toString();
    }

    private static String formatDeletedAt(long deletedAt) {
        return deletedAt <= 0L ? "unknown" : DELETED_FORMAT.format(Instant.ofEpochMilli(deletedAt));
    }
}
