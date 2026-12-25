package studio.vack.vworld.command.sub;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import studio.vack.vworld.VWorldPlugin;
import studio.vack.vworld.command.BaseCommand;
import studio.vack.vworld.messages.MessageService;
import studio.vack.vworld.world.TrashEntry;
import studio.vack.vworld.world.WorldManager;
import studio.vack.vworld.world.WorldOperationException;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.logging.Level;

/**
 * {@code /vworld trash <list|restore|purge> ...} inspects and manages deleted
 * worlds. The list is deliberately short: a number and the world name. The
 * number is accepted by {@code restore} and {@code purge}, and the full entry
 * id or world name still work for scripts.
 *
 * <p>A number always means the entry that carried it in the sender's last
 * list. Positions move when an entry is restored or purged, so repeating
 * {@code purge 1 confirm} must not reach the next world.</p>
 */
public final class TrashCommand extends BaseCommand {

    private final TrashNumbers numbers = new TrashNumbers();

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
            usage(sender, "/vworld trash <list|restore <number>|purge <number> confirm>");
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
                    usage(sender, "/vworld trash restore <number>");
                    return;
                }
                String selector = args[2];
                scheduleGlobal(sender, () -> withEntry(sender, selector, id -> restore(sender, id)));
            }
            case "purge" -> {
                if (args.length != 4 || !args[3].equalsIgnoreCase("confirm")) {
                    usage(sender, "/vworld trash purge <number> confirm");
                    return;
                }
                String selector = args[2];
                scheduleGlobal(sender, () -> withEntry(sender, selector, id -> purge(sender, id)));
            }
            default -> usage(sender, "/vworld trash <list|restore <number>|purge <number> confirm>");
        }
    }

    /** Turns a list number into the id it stood for; any other selector passes through. */
    private void withEntry(CommandSender sender, String selector, Consumer<String> action) {
        if (!TrashNumbers.isNumber(selector)) {
            action.accept(selector);
            return;
        }
        List<String> current;
        try {
            current = worlds.listTrashEntries().stream().map(TrashEntry::id).toList();
        } catch (IOException exception) {
            plugin.getLogger().log(Level.SEVERE, "Could not list the VWorld trash directory.", exception);
            send(sender, "trash-list-failed");
            return;
        }
        String id = numbers.resolve(senderKey(sender), selector, current);
        if (id == null) {
            send(sender, "trash-number-gone", Map.of("entry", selector));
            return;
        }
        action.accept(id);
    }

    private static String senderKey(CommandSender sender) {
        return sender instanceof Player player ? player.getUniqueId().toString() : sender.getName();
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
        numbers.remember(senderKey(sender), entries.stream().map(TrashEntry::id).toList());
        send(sender, "trash-header", Map.of("count", entries.size()));
        if (entries.isEmpty()) {
            send(sender, "trash-empty");
            return;
        }
        for (int index = 0; index < entries.size(); index++) {
            TrashEntry entry = entries.get(index);
            send(sender, "trash-entry", Map.of(
                    "index", index + 1,
                    "world", entry.worldName() == null ? messages.get("status-unknown") : entry.worldName()));
        }
    }

    private void restore(CommandSender sender, String selector) {
        worlds.restoreTrashEntryAsync(selector).whenComplete((restored, error) -> {
            if (error != null) {
                Throwable root = rootCause(error);
                if (root instanceof WorldOperationException operation) {
                    handleFailure(sender, selector, "restore", operation);
                } else {
                    plugin.getLogger().log(Level.SEVERE, "Trash restore of '" + selector + "' failed.", root);
                    send(sender, "trash-restore-failed", Map.of("entry", selector));
                }
                return;
            }
            if (restored.canRegister()) {
                send(sender, "trash-restored", Map.of(
                        "world", restored.worldName() == null ? messages.get("status-unknown") : restored.worldName(),
                        "id", restored.id(),
                        "target", displayTarget(restored)));
            } else {
                send(sender, "trash-restored-unregistered", Map.of(
                        "world", restored.worldName() == null ? messages.get("status-unknown") : restored.worldName(),
                        "id", restored.id()));
            }
        });
    }

    private void purge(CommandSender sender, String selector) {
        // The recursive delete of a large world runs on the async scheduler;
        // restore and purge are serialised inside WorldManager.
        CompletableFuture<TrashEntry> deletion;
        try {
            deletion = worlds.purgeTrashEntryAsync(selector);
        } catch (RuntimeException schedulingFailure) {
            plugin.getLogger().log(Level.SEVERE,
                    "Could not schedule the trash purge of '" + selector + "'.", schedulingFailure);
            send(sender, "trash-purge-failed", Map.of("entry", selector));
            return;
        }
        deletion.whenComplete((purged, error) -> {
            if (error == null) {
                send(sender, "trash-purged", Map.of(
                        "id", purged.id(),
                        "world", purged.worldName() == null ? messages.get("status-unknown") : purged.worldName()));
                return;
            }
            Throwable root = rootCause(error);
            if (root instanceof WorldOperationException operation) {
                handleFailure(sender, selector, "purge", operation);
            } else {
                plugin.getLogger().log(Level.SEVERE, "Trash purge of '" + selector + "' failed.", root);
                send(sender, "trash-purge-failed", Map.of("entry", selector));
            }
        });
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
}
