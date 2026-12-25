package studio.vack.vworld.messages;

import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Versioned upgrade path for operator-owned {@code messages.yml} files.
 *
 * <p>Existing installations keep their own file across updates. This helper only
 * rewrites entries that are still byte-for-byte (or marker-for-marker) the old
 * bundled text, so a customised message is never silently overwritten. New keys
 * are added separately through YAML defaults.</p>
 */
public final class MessageMigrations {

    public static final String VERSION_KEY = "messages-version";
    /** Bumped whenever the bundled messages change in a way existing files must adopt. */
    public static final int CURRENT_VERSION = 9;

    /** Previous bundled defaults, used to restyle untouched messages only. */
    private static final String PREVIOUS_BUNDLE = "/messages-v5.yml";
    /** Version 6 defaults, used to adopt the wording that changed in version 7. */
    private static final String VERSION_SIX_BUNDLE = "/messages-v6.yml";
    /** Version 7 defaults, used to adopt the wording polished in version 8. */
    private static final String VERSION_SEVEN_BUNDLE = "/messages-v7.yml";
    /** Version 8 defaults, used to adopt the new world types in version 9. */
    private static final String VERSION_EIGHT_BUNDLE = "/messages-v8.yml";

    private static final String LEGACY_WORLD_DELETED =
            "&aWorld &b{world} &awas removed from VWorld and its folder was moved to &fplugins/VWorld/trash/{trash}&a. Delete that folder when you are sure.";

    private static final DateTimeFormatter BACKUP_STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");

    private MessageMigrations() {
    }

    /**
     * Applies targeted replacements from older bundled text and stamps the file
     * with the current version.
     *
     * @return {@code true} when the in-memory configuration was changed.
     */
    public static boolean migrate(YamlConfiguration messages, YamlConfiguration bundled, int targetVersion) {
        boolean changed = false;

        // Version 6 is the VWorld theme. Only values that are still the
        // previous bundled text are replaced, so operator wording survives.
        if (messages.getInt(VERSION_KEY, 0) < 6 && targetVersion >= 6) {
            changed |= restyleUntouchedDefaults(messages, bundled);
        }

        // Version 7 groups per-world commands under /vworld world. Messages whose
        // text is still the version-6 default adopt the new wording (compact trash
        // list, direct delete, platform note); customised lines are kept. The old
        // help block documents a tree that no longer exists, so the bundled help
        // replaces it; the previous file is backed up first.
        if (messages.getInt(VERSION_KEY, 0) < 7 && targetVersion >= 7) {
            changed |= adoptChangedDefaults(messages, bundled, VERSION_SIX_BUNDLE);
            if (messages.isSet("messages.help")) {
                messages.set("messages.help", bundled.getStringList("messages.help"));
                changed = true;
            }
        }

        // Version 8 polishes wording that did not need a structural change
        // (invalid world name, delete fallback). Same rule: only messages that
        // still match the version-7 default are replaced.
        if (messages.getInt(VERSION_KEY, 0) < 8 && targetVersion >= 8) {
            changed |= adoptChangedDefaults(messages, bundled, VERSION_SEVEN_BUNDLE);
        }

        // Version 9 adds world types, seeds and folder import. The help block is
        // replaced only when the operator never edited it.
        if (messages.getInt(VERSION_KEY, 0) < 9 && targetVersion >= 9) {
            changed |= adoptChangedDefaults(messages, bundled, VERSION_EIGHT_BUNDLE);
            YamlConfiguration previous = loadBundle(VERSION_EIGHT_BUNDLE);
            if (previous != null && messages.getStringList("messages.help")
                    .equals(previous.getStringList("messages.help"))) {
                messages.set("messages.help", bundled.getStringList("messages.help"));
                changed = true;
            }
        }

        String newHeader = bundled.getString("messages.worlds-header");
        if (newHeader != null && isLegacyWorldsHeader(messages.getString("messages.worlds-header"))) {
            messages.set("messages.worlds-header", newHeader);
            changed = true;
        }

        String newEntry = bundled.getString("messages.world-entry");
        if (newEntry != null && isLegacyWorldEntry(messages.getString("messages.world-entry"))) {
            messages.set("messages.world-entry", newEntry);
            changed = true;
        }

        String newFolderHint = bundled.getString("messages.world-exists-folder");
        if (newFolderHint != null && isLegacyFolderHint(messages.getString("messages.world-exists-folder"))) {
            messages.set("messages.world-exists-folder", newFolderHint);
            changed = true;
        }

        String newDeleted = bundled.getString("messages.world-deleted");
        if (newDeleted != null && LEGACY_WORLD_DELETED.equals(messages.getString("messages.world-deleted"))) {
            messages.set("messages.world-deleted", newDeleted);
            changed = true;
        }

        if (messages.getInt(VERSION_KEY, 0) < targetVersion) {
            appendNewHelpLines(messages, bundled);
            messages.set(VERSION_KEY, targetVersion);
            changed = true;
        }
        return changed;
    }

    /**
     * Replaces every message whose current value is still identical to the
     * previous bundled text ({@code messages-v5.yml}) with the restyled default.
     * Customised values are left exactly as the operator wrote them.
     */
    static boolean restyleUntouchedDefaults(YamlConfiguration messages, YamlConfiguration bundled) {
        YamlConfiguration previous = loadPreviousBundle();
        if (previous == null) {
            return false;
        }
        boolean changed = false;
        for (String path : bundled.getKeys(true)) {
            if (VERSION_KEY.equals(path) || bundled.isConfigurationSection(path)) {
                continue;
            }
            // The help block is rewritable only by the version-7 migration, so a
            // restyle never swaps command lines behind the operator's back.
            if ("messages.help".equals(path)) {
                continue;
            }
            if (!previous.isSet(path)) {
                continue;
            }
            Object current = messages.get(path);
            if (current == null || !current.equals(previous.get(path))) {
                continue;
            }
            messages.set(path, bundled.get(path));
            changed = true;
        }
        return changed;
    }

    private static YamlConfiguration loadPreviousBundle() {
        return loadBundle(PREVIOUS_BUNDLE);
    }

    private static YamlConfiguration loadBundle(String resource) {
        try (InputStream stream = MessageMigrations.class.getResourceAsStream(resource)) {
            if (stream == null) {
                return null;
            }
            return YamlConfiguration.loadConfiguration(
                    new InputStreamReader(stream, StandardCharsets.UTF_8));
        } catch (IOException failure) {
            return null;
        }
    }

    /**
     * Replaces every message whose current value is still exactly the previous
     * bundled default with the current default. This is how wording changes
     * reach existing installs without touching messages an operator rewrote.
     */
    static boolean adoptChangedDefaults(YamlConfiguration messages, YamlConfiguration bundled,
                                        String previousBundle) {
        YamlConfiguration previous = loadBundle(previousBundle);
        if (previous == null) {
            return false;
        }
        boolean changed = false;
        for (String path : bundled.getKeys(true)) {
            if (VERSION_KEY.equals(path) || bundled.isConfigurationSection(path)) {
                continue;
            }
            // The help block is replaced as a whole by the version-7 migration.
            if ("messages.help".equals(path) || !previous.isSet(path)) {
                continue;
            }
            Object current = messages.get(path);
            if (current == null || !current.equals(previous.get(path))) {
                continue;
            }
            Object replacement = bundled.get(path);
            if (replacement != null && !replacement.equals(current)) {
                messages.set(path, replacement);
                changed = true;
            }
        }
        return changed;
    }

    /**
     * The help block is a list, so the per-key default fallback used for scalar
     * messages cannot add a new command line. When the bundled help grows, the
     * missing lines are inserted into an existing operator list before its
     * trailing separator, and identical lines are never added twice.
     */
    private static void appendNewHelpLines(YamlConfiguration messages, YamlConfiguration bundled) {
        java.util.List<String> current = messages.getStringList("messages.help");
        java.util.List<String> bundledHelp = bundled.getStringList("messages.help");
        if (current.isEmpty() || bundledHelp.isEmpty()) {
            return;
        }
        java.util.List<String> additions = new java.util.ArrayList<>();
        for (String line : bundledHelp) {
            boolean isCommandLine = line.contains("/vworld ");
            if (isCommandLine && current.stream().noneMatch(existing -> sameCommand(existing, line))) {
                additions.add(line);
            }
        }
        if (additions.isEmpty()) {
            return;
        }
        java.util.List<String> updated = new java.util.ArrayList<>(current);
        int insertAt = updated.size();
        if (isSeparator(updated.get(updated.size() - 1))) {
            insertAt = updated.size() - 1;
        }
        updated.addAll(insertAt, additions);
        messages.set("messages.help", updated);
    }

    private static boolean sameCommand(String existing, String bundledLine) {
        String left = commandToken(existing);
        String right = commandToken(bundledLine);
        return !left.isEmpty() && left.equals(right);
    }

    /** Extracts the {@code /vworld <sub>} token so per-subcommand lines are not duplicated. */
    private static String commandToken(String line) {
        String stripped = line.replaceAll("&[0-9a-fA-Fk-oK-O]", "").trim();
        String[] parts = stripped.split("\\s+");
        if (parts.length == 0) {
            return "";
        }
        return parts.length >= 2 ? parts[0] + " " + parts[1] : parts[0];
    }

    private static boolean isSeparator(String line) {
        return line.replaceAll("&[0-9a-fA-Fk-oK-O]", "").matches("\\s*-{5,}\\s*");
    }

    /** The pre-1.0.0 release said "Managed worlds" even though external worlds were listed too. */
    static boolean isLegacyWorldsHeader(String value) {
        return value != null && value.contains("Managed worlds");
    }

    /**
     * The old bundled entry used a bullet character that renders as mojibake in
     * several server consoles. Numeric escapes and the common UTF-8 double
     * interpretation are both detected.
     */
    static boolean isLegacyWorldEntry(String value) {
        return value != null && (value.indexOf('\u2022') >= 0
                || value.contains("\u00E2\u20AC\u00A2")
                || value.contains("\u00C2\u00B7"));
    }

    /** Version 3 tells folder squatters about {@code /vworld import}. */
    static boolean isLegacyFolderHint(String value) {
        return value != null && value.contains("if it is a VWorld-managed world.");
    }

    /** Copies the current file next to itself before an in-place upgrade. */
    public static Path backup(File file) throws IOException {
        Path source = file.toPath();
        String stamp = LocalDateTime.now().format(BACKUP_STAMP);
        Path backup = source.resolveSibling(source.getFileName() + ".bak-" + stamp);
        Files.copy(source, backup, StandardCopyOption.COPY_ATTRIBUTES);
        return backup;
    }
}
