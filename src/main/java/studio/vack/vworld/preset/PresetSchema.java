package studio.vack.vworld.preset;

import org.bukkit.configuration.file.YamlConfiguration;

/**
 * Version gate for the operator-owned {@code presets.yml}.
 *
 * <p>The plugin never rewrites this file, so the stamp is informational: it lets
 * a future release introduce a changed preset schema and refuse an older file
 * instead of misreading it. Files without a stamp are treated as version 1.</p>
 */
public final class PresetSchema {

    public static final int CURRENT_VERSION = 1;
    public static final String VERSION_KEY = "presets-version";

    private PresetSchema() {
    }

    /**
     * @throws IllegalArgumentException when the stamp is not a positive integer.
     */
    public static int readVersion(YamlConfiguration presets) {
        Object raw = presets.get(VERSION_KEY);
        if (raw == null) {
            return CURRENT_VERSION;
        }
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(VERSION_KEY + " must be a number.");
        }
        int version = number.intValue();
        if (version < 1) {
            throw new IllegalArgumentException(VERSION_KEY + " must be at least 1.");
        }
        return version;
    }

    public static boolean isSupported(int version) {
        return version >= 1 && version <= CURRENT_VERSION;
    }

    /**
     * Validates the file and reports whether this build can use it.
     *
     * @throws IllegalArgumentException when the version stamp itself is invalid.
     */
    public static boolean supports(YamlConfiguration presets) {
        return isSupported(readVersion(presets));
    }
}
