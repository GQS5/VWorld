package studio.vack.vworld.util;

/** Reads a world seed the way the vanilla world screen does. */
public final class SeedParser {

    private SeedParser() {
    }

    /** A whole number is used as it is; any other text is hashed. */
    public static long parse(String input) {
        String trimmed = input.trim();
        try {
            return Long.parseLong(trimmed);
        } catch (NumberFormatException text) {
            return trimmed.hashCode();
        }
    }
}
