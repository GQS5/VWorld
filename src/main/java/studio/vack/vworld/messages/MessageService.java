package studio.vack.vworld.messages;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import studio.vack.vworld.util.BackupFiles;
import studio.vack.vworld.util.LegacyColors;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;

public final class MessageService {

    private final JavaPlugin plugin;
    /** Replaced by reload() and read from region threads on Folia, hence volatile. */
    private volatile YamlConfiguration messages;

    public MessageService(JavaPlugin plugin) {
        this.plugin = plugin;
        reload();
    }

    public void reload() {
        File file = new File(plugin.getDataFolder(), "messages.yml");
        if (!file.exists()) {
            plugin.saveResource("messages.yml", false);
        }

        YamlConfiguration bundled = loadBundled();
        YamlConfiguration loaded = YamlConfiguration.loadConfiguration(file);
        if (file.exists() && file.length() > 0 && loaded.getKeys(false).isEmpty()) {
            // A completely unparsable file must not be replaced by defaults:
            // the operator's text may just have a syntax error. Keep the file,
            // serve the bundled defaults in memory, and let them fix it.
            plugin.getLogger().severe("messages.yml could not be parsed and was left untouched. "
                    + "Fix its YAML (or restore a backup) to customise messages; bundled defaults are used meanwhile.");
            if (bundled != null) {
                loaded.setDefaults(bundled);
                loaded.options().copyDefaults(true);
            }
            messages = loaded;
            return;
        }
        boolean dirty = false;
        boolean postponed = false;

        if (bundled != null) {
            int targetVersion = bundled.getInt(MessageMigrations.VERSION_KEY, MessageMigrations.CURRENT_VERSION);
            int currentVersion = loaded.getInt(MessageMigrations.VERSION_KEY, 0);
            if (currentVersion < targetVersion) {
                boolean backedUp = false;
                try {
                    File backup = MessageMigrations.backup(file).toFile();
                    plugin.getLogger().info("Upgrading messages.yml to version " + targetVersion
                            + "; the previous file was copied to " + backup.getName() + ".");
                    BackupFiles.prune(file.getParentFile().toPath(), "messages.yml.bak-", 1);
                    backedUp = true;
                } catch (IOException exception) {
                    postponed = true;
                    plugin.getLogger().warning("Could not back up messages.yml before upgrading it; "
                            + "the upgrade is postponed to the next start: " + exception.getMessage());
                }
                if (backedUp && MessageMigrations.migrate(loaded, bundled, targetVersion)) {
                    dirty = true;
                }
            }

            // Keys added in later releases resolve even if the operator never
            // edits the file. Values already present are never replaced here.
            // When the upgrade was postponed, the file is left untouched too.
            dirty |= !postponed && hasMissingKeys(loaded, bundled);
            loaded.setDefaults(bundled);
            loaded.options().copyDefaults(true);
        }

        if (dirty) {
            try {
                saveAtomically(loaded, file);
            } catch (IOException exception) {
                plugin.getLogger().warning("Could not write the upgraded messages.yml: " + exception.getMessage());
            }
        }
        messages = loaded;
    }

    /**
     * Writes through a temporary sibling and an atomic replacement, so a crash
     * during the upgrade cannot leave a truncated messages.yml behind.
     */
    private static void saveAtomically(YamlConfiguration configuration, File file) throws IOException {
        Path target = file.toPath();
        Path parent = target.toAbsolutePath().getParent();
        Path temporary = Files.createTempFile(parent, "messages-", ".yml.tmp");
        try {
            configuration.save(temporary.toFile());
            try {
                Files.move(temporary, target,
                        StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private YamlConfiguration loadBundled() {
        try (InputStream bundled = plugin.getResource("messages.yml")) {
            if (bundled == null) {
                return null;
            }
            return YamlConfiguration.loadConfiguration(
                    new InputStreamReader(bundled, StandardCharsets.UTF_8));
        } catch (IOException exception) {
            plugin.getLogger().warning("Could not read bundled messages.yml defaults: " + exception.getMessage());
            return null;
        }
    }

    /** True when the operator's file lacks a leaf key that the bundled file defines. */
    private static boolean hasMissingKeys(YamlConfiguration loaded, YamlConfiguration bundled) {
        for (String path : bundled.getKeys(true)) {
            if (bundled.isConfigurationSection(path)) {
                continue;
            }
            if (!loaded.isSet(path)) {
                return true;
            }
        }
        return false;
    }

    public void send(CommandSender sender, String key) {
        send(sender, key, Map.of());
    }

    public void send(CommandSender sender, String key, Map<String, ?> placeholders) {
        sendPrepared(sender, prepare(key, placeholders));
    }

    /**
     * Sends immediately on the calling thread. Only use this when the caller is
     * already running on the thread that owns the receiver, as in a player
     * portal event on Paper or Folia. The normal {@link #send} path schedules
     * player messages on the entity scheduler for every other context.
     */
    public void sendDirect(CommandSender sender, String key) {
        sendDirect(sender, key, Map.of());
    }

    public void sendDirect(CommandSender sender, String key, Map<String, ?> placeholders) {
        sender.sendMessage(component(key, placeholders));
    }

    /** The finished message, for places that take a component instead of a receiver. */
    public Component component(String key, Map<String, ?> placeholders) {
        return LegacyComponentSerializer.legacySection().deserialize(prepare(key, placeholders));
    }

    private String prepare(String key, Map<String, ?> placeholders) {
        String prefix = messages.getString("prefix");
        if (prefix == null) {
            prefix = "&8[&5V&dWorld&8] &7";
        }
        // Single-argument lookups consult the bundled defaults, so a key added
        // after the operator's file was created still renders before the next
        // save. A two-argument lookup would silently bypass those defaults.
        String body = messages.getString("messages." + key);
        if (body == null) {
            body = "&cMissing message: " + key;
        }
        // Substitute first, then translate colour codes. This lets status
        // placeholders such as "&aYes" render correctly while section signs
        // coming from user-supplied values are still stripped by replace().
        return render(prefix + body, placeholders);
    }

    public void sendText(CommandSender sender, String text) {
        sendPrepared(sender, LegacyColors.translate(text));
    }

    public void sendLines(CommandSender sender, String key, List<String> lines, Map<String, ?> placeholders) {
        String prefix = messages.getString("prefix");
        if (prefix == null) {
            prefix = "&8[&5V&dWorld&8] &7";
        }
        for (String line : lines) {
            sendPrepared(sender, render(prefix + line, placeholders));
        }
    }

    public List<String> getStringList(String key) {
        return messages.getStringList("messages." + key);
    }

    /** Raw configured text for one message key, falling back to the bundled default. */
    public String get(String key) {
        String value = messages.getString("messages." + key);
        return value == null ? "" : value;
    }

    /** Package-private so the substitution/colour ordering can be unit-tested without a server. */
    static String render(String text, Map<String, ?> placeholders) {
        return LegacyColors.translate(replace(text, placeholders));
    }

    private static String replace(String input, Map<String, ?> placeholders) {
        String result = input;
        for (Map.Entry<String, ?> entry : placeholders.entrySet()) {
            String value = String.valueOf(entry.getValue())
                    .replaceAll("\u00A7[0-9A-FK-ORa-fk-or]", "")
                    .replace("\u00A7", "");
            result = result.replace("{" + entry.getKey() + "}", value);
        }
        return result;
    }

    private void sendPrepared(CommandSender sender, String preparedText) {
        Component component = LegacyComponentSerializer.legacySection().deserialize(preparedText);
        if (sender instanceof Player player) {
            player.getScheduler().run(plugin, task -> player.sendMessage(component), () -> { });
        } else {
            sender.sendMessage(component);
        }
    }
}
