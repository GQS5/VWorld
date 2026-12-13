package studio.vack.vworld.util;

/**
 * Translates legacy {@code &} colour codes without the deprecated
 * Bukkit {@code ChatColor} API.
 *
 * <p>Supported codes are the classic {@code &0-9a-fk-or} set plus the
 * {@code &#RRGGBB} hex form. An ampersand that is not followed by a valid code
 * is left untouched, so text such as {@code R&X} stays intact.</p>
 */
public final class LegacyColors {

    private static final String CODES = "0123456789abcdefklmnor";

    private LegacyColors() {
    }

    public static String translate(String input) {
        if (input == null || input.isEmpty()) {
            return input;
        }
        StringBuilder output = new StringBuilder(input.length() + 8);
        for (int index = 0; index < input.length(); index++) {
            char current = input.charAt(index);
            if (current != '&' || index + 1 >= input.length()) {
                output.append(current);
                continue;
            }
            char next = input.charAt(index + 1);
            if (next == '#' && index + 7 < input.length() && isHex(input, index + 2, index + 8)) {
                output.append('\u00A7').append('x');
                for (int digit = index + 2; digit < index + 8; digit++) {
                    output.append('\u00A7').append(Character.toLowerCase(input.charAt(digit)));
                }
                index += 7;
                continue;
            }
            char code = Character.toLowerCase(next);
            if (CODES.indexOf(code) >= 0) {
                output.append('\u00A7').append(code);
                index++;
                continue;
            }
            output.append(current);
        }
        return output.toString();
    }

    private static boolean isHex(String input, int from, int to) {
        for (int index = from; index < to; index++) {
            if (Character.digit(input.charAt(index), 16) < 0) {
                return false;
            }
        }
        return true;
    }
}
