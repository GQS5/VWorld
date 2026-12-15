package studio.vack.vworld.command.sub;

import org.bukkit.command.CommandSender;
import studio.vack.vworld.VWorldPlugin;
import studio.vack.vworld.command.BaseCommand;
import studio.vack.vworld.messages.MessageService;
import studio.vack.vworld.portal.ConfigEditor;
import studio.vack.vworld.portal.PortalGate;
import studio.vack.vworld.world.WorldManager;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;

/** {@code /vworld portal <end|nether|both|status> [open|close]} */
public final class PortalCommand extends BaseCommand {

    public PortalCommand(VWorldPlugin plugin, WorldManager worlds, MessageService messages) {
        super(plugin, worlds, messages);
    }

    @Override
    public String name() {
        return "portal";
    }

    @Override
    public String permission() {
        return "vworld.danger";
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (args.length == 2 && args[1].equalsIgnoreCase("status")) {
            scheduleGlobal(sender, () -> sendStatus(sender));
            return;
        }
        if (args.length != 3) {
            usage(sender, "/vworld portal <end|nether|both|status> [open|close]");
            return;
        }
        String target = args[1].toLowerCase(Locale.ROOT);
        if (!target.equals("end") && !target.equals("nether") && !target.equals("both")) {
            usage(sender, "/vworld portal <end|nether|both|status> [open|close]");
            return;
        }
        String action = args[2].toLowerCase(Locale.ROOT);
        if (!action.equals("open") && !action.equals("close")) {
            usage(sender, "/vworld portal <end|nether|both|status> [open|close]");
            return;
        }
        // config.yml is global state: mutate it only on the global region thread.
        scheduleGlobal(sender, () -> apply(sender, target, action.equals("open")));
    }

    private void apply(CommandSender sender, String target, boolean open) {
        Map<String, Boolean> previous = new LinkedHashMap<>();
        if (!target.equals("nether")) {
            previous.put(PortalGate.BLOCK_END_KEY,
                    plugin.getConfig().getBoolean(PortalGate.BLOCK_END_KEY, false));
        }
        if (!target.equals("end")) {
            previous.put(PortalGate.BLOCK_NETHER_KEY,
                    plugin.getConfig().getBoolean(PortalGate.BLOCK_NETHER_KEY, false));
        }
        for (String path : previous.keySet()) {
            plugin.getConfig().set(path, !open);
        }
        try {
            persist();
        } catch (IOException failure) {
            for (Map.Entry<String, Boolean> entry : previous.entrySet()) {
                plugin.getConfig().set(entry.getKey(), entry.getValue());
            }
            plugin.getLogger().log(Level.SEVERE,
                    "Could not save config.yml after changing portal access.", failure);
            send(sender, "portal-save-failed");
            return;
        }
        plugin.refreshPortalSettings();
        send(sender, "portal-updated", Map.of(
                "portal", display(target),
                "state", open ? "open" : "closed"));
    }

    private void persist() throws IOException {
        persistPortalSettings(plugin);
    }

    /**
     * Writes the live in-memory values of both portal keys with a targeted,
     * comment-preserving edit and an atomic replacement. Shared with the public
     * API so programmatic portal toggles persist exactly like the command.
     */
    public static void persistPortalSettings(org.bukkit.plugin.java.JavaPlugin plugin) throws IOException {
        Path configPath = new File(plugin.getDataFolder(), "config.yml").toPath();
        String raw = Files.readString(configPath, StandardCharsets.UTF_8);
        raw = ConfigEditor.setBoolean(raw, leaf(PortalGate.BLOCK_END_KEY),
                plugin.getConfig().getBoolean(PortalGate.BLOCK_END_KEY, false));
        raw = ConfigEditor.setBoolean(raw, leaf(PortalGate.BLOCK_NETHER_KEY),
                plugin.getConfig().getBoolean(PortalGate.BLOCK_NETHER_KEY, false));
        Path temporary = configPath.resolveSibling(configPath.getFileName() + ".tmp");
        Files.writeString(temporary, raw, StandardCharsets.UTF_8);
        try {
            try {
                Files.move(temporary, configPath,
                        StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, configPath, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            // A failed move must not leave a stale .tmp beside the real file.
            Files.deleteIfExists(temporary);
        }
    }

    private static String leaf(String path) {
        int dot = path.lastIndexOf('.');
        return dot < 0 ? path : path.substring(dot + 1);
    }

    private void sendStatus(CommandSender sender) {
        send(sender, "portal-status", Map.of(
                "end", status(PortalGate.BLOCK_END_KEY),
                "nether", status(PortalGate.BLOCK_NETHER_KEY)));
    }

    private String status(String path) {
        return plugin.getConfig().getBoolean(path, false) ? "closed" : "open";
    }

    private static String display(String target) {
        return switch (target) {
            case "end" -> "End";
            case "nether" -> "Nether";
            default -> "End and Nether";
        };
    }
}
