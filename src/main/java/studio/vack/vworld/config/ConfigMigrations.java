package studio.vack.vworld.config;

import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.regex.Pattern;

/**
 * Comment-preserving upgrades for {@code config.yml}.
 *
 * <p>{@code YamlConfiguration#save} rewrites the whole file and drops the
 * annotated defaults, so new settings are inserted as plain text instead. Only
 * missing keys are added; an operator's existing values are never touched.</p>
 */
public final class ConfigMigrations {

    private static final Pattern SETTINGS = Pattern.compile("^settings\\s*:\\s*(#.*)?$");
    private static final Pattern PLATFORM = Pattern.compile("^\\s*void-platform\\s*:.*$");

    private ConfigMigrations() {
    }

    /** Adds {@code settings.void-platform} to an older config.yml when it is absent. */
    public static void ensureVoidPlatform(JavaPlugin plugin) {
        Path path = new File(plugin.getDataFolder(), "config.yml").toPath();
        try {
            String raw = Files.readString(path, StandardCharsets.UTF_8);
            String updated = apply(raw);
            if (!updated.equals(raw)) {
                writeAtomically(path, updated);
                plugin.getLogger().info("config.yml was migrated to the current defaults.");
            }
        } catch (IOException failure) {
            plugin.getLogger().log(Level.WARNING,
                    "Could not update config.yml with the Void platform defaults.", failure);
        }
    }

    /** Replaces config.yml through a temporary sibling so a crash cannot truncate it. */
    private static void writeAtomically(Path path, String content) throws IOException {
        Path temporary = path.resolveSibling(path.getFileName() + ".tmp");
        try {
            Files.writeString(temporary, content, StandardCharsets.UTF_8);
            try {
                Files.move(temporary, path,
                        StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    /** Pure part of the migration, exposed for tests. */
    public static String apply(String raw) {
        String newline = raw.contains("\r\n") ? "\r\n" : "\n";
        boolean trailingNewline = raw.endsWith("\n");
        List<String> updated = new ArrayList<>(List.of(raw.split("\r?\n", -1)));
        if (trailingNewline && !updated.isEmpty() && updated.get(updated.size() - 1).isEmpty()) {
            updated.remove(updated.size() - 1);
        }

        // The Folia bridge is now a core feature: drop the old toggle and the
        // bundled comment block that documented it. Unrelated comments stay.
        for (int index = 0; index < updated.size(); ) {
            if (updated.get(index).matches("^\\s*experimental-folia-bridge\\s*:.*$")) {
                int start = index;
                while (start > 0 && updated.get(start - 1).trim().startsWith("#")) {
                    start--;
                }
                boolean bridgeBlock = false;
                for (int line = start; line < index; line++) {
                    if (isBridgeComment(updated.get(line))) {
                        bridgeBlock = true;
                        break;
                    }
                }
                updated.subList(bridgeBlock ? start : index, index + 1).clear();
                index = bridgeBlock ? start : index;
            } else {
                index++;
            }
        }

        boolean platformPresent = updated.stream().anyMatch(line -> PLATFORM.matcher(line).matches());
        if (!platformPresent) {
            int insertAt = -1;
            for (int index = 0; index < updated.size(); index++) {
                if (SETTINGS.matcher(updated.get(index)).matches()) {
                    insertAt = index + 1;
                    break;
                }
            }
            if (insertAt < 0) {
                updated.add("settings:");
                insertAt = updated.size();
            }
            updated.addAll(insertAt, List.of(
                    "  # Starter platform placed at 0,<y>,0 in every Void world so players",
                    "  # never fall into the void. radius 1 means 3x3 (radius 3 is 7x7, max 7).",
                    "  # Existing Void worlds get it when they load, but only when that area",
                    "  # is still empty. Set enabled: false for a completely empty world.",
                    "  void-platform:",
                    "    enabled: true",
                    "    block: BEDROCK",
                    "    y: 59",
                    "    radius: 1"));
        }
        String joined = String.join(newline, updated);
        return trailingNewline ? joined + newline : joined;
    }

    /** A comment line that belongs to the removed Folia bridge setting. */
    private static boolean isBridgeComment(String line) {
        String trimmed = line.trim();
        if (!trimmed.startsWith("#")) {
            return false;
        }
        String lower = trimmed.toLowerCase(java.util.Locale.ROOT);
        return lower.contains("experimental-folia-bridge")
                || lower.contains("folia-internal")
                || lower.contains("opt-in")
                || (lower.contains("experimental") && lower.contains("folia"));
    }
}
