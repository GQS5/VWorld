package studio.vack.vworld.api;

import java.util.Locale;

/** The two world generation modes supported by VWorld 1.0. */
public enum WorldKind {
    VOID,
    NORMAL;

    public static WorldKind parse(String input) {
        if (input == null) {
            throw new IllegalArgumentException("World type is required.");
        }
        return WorldKind.valueOf(input.trim().toUpperCase(Locale.ROOT));
    }
}
