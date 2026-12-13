package studio.vack.vworld.util;

import java.util.Locale;

/** Exact, case-insensitive GameRule name comparison with optional minecraft namespace. */
public final class GameRuleNameMatcher {

    private GameRuleNameMatcher() {
    }

    public static String canonical(String input) {
        if (input == null) return "";
        String value = input.trim().toLowerCase(Locale.ROOT);
        if (value.startsWith("minecraft:")) {
            value = value.substring("minecraft:".length());
        }
        return value;
    }

    public static boolean matches(String input, String candidate) {
        return !canonical(input).isEmpty() && canonical(input).equals(canonical(candidate));
    }
}
