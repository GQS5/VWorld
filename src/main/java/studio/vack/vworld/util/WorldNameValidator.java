package studio.vack.vworld.util;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

public final class WorldNameValidator {

    private static final Pattern SAFE_NAME = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9_-]{0,31}$");
    private static final Set<String> WINDOWS_RESERVED = Set.of(
            "con", "prn", "aux", "nul",
            "com1", "com2", "com3", "com4", "com5", "com6", "com7", "com8", "com9",
            "lpt1", "lpt2", "lpt3", "lpt4", "lpt5", "lpt6", "lpt7", "lpt8", "lpt9"
    );

    private WorldNameValidator() {
    }

    /** Returns null when valid, otherwise a human-readable reason. */
    public static String validate(String name) {
        if (name == null || !SAFE_NAME.matcher(name).matches()) {
            return "Use 1-32 letters, numbers, underscores or hyphens; the first character must be a letter or number.";
        }
        if (WINDOWS_RESERVED.contains(name.toLowerCase(Locale.ROOT))) {
            return "This name is reserved by Windows and cannot be used as a world folder name.";
        }
        return null;
    }
}
