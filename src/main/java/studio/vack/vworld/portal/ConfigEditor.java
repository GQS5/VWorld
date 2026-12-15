package studio.vack.vworld.portal;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Minimal, comment-preserving editor for the single boolean keys the portal
 * command owns.
 *
 * <p>{@code YamlConfiguration#save} rewrites the whole file and drops every
 * comment, which would silently destroy the annotated default {@code config.yml}
 * the first time an operator closes a portal. This class only touches the
 * matching value so indentation, ordering, inline comments and the surrounding
 * documentation survive.</p>
 */
public final class ConfigEditor {

    private ConfigEditor() {
    }

    /**
     * Sets {@code settings.<key>} to {@code value}, replacing an existing scalar
     * in place or inserting the key under {@code settings:} when it is absent.
     *
     * @param raw     the current file contents
     * @param key     a plain YAML key, for example {@code block-end-portals}
     * @param value   the new boolean value
     * @return the new file contents, using the same line-ending style as {@code raw}
     */
    public static String setBoolean(String raw, String key, boolean value) {
        String newline = raw.contains("\r\n") ? "\r\n" : "\n";
        boolean trailingNewline = raw.endsWith("\n");
        String[] lines = raw.split("\r?\n", -1);
        if (trailingNewline && lines.length > 0 && lines[lines.length - 1].isEmpty()) {
            // split with -1 keeps the empty element produced by the final newline
            lines = java.util.Arrays.copyOf(lines, lines.length - 1);
        }

        Pattern existing = Pattern.compile(
                "^(\\s*" + Pattern.quote(key) + "\\s*:\\s*)([^#\\r\\n]*?)((?:\\s+#.*)?)$");
        Pattern topLevel = Pattern.compile("^[^\\s#][^:]*:.*$");
        int settingsStart = -1;
        int settingsEnd = lines.length;
        for (int index = 0; index < lines.length; index++) {
            if (settingsStart < 0) {
                if (lines[index].matches("^settings\\s*:\\s*(#.*)?$")) {
                    settingsStart = index;
                }
            } else if (topLevel.matcher(lines[index]).matches()) {
                settingsEnd = index;
                break;
            }
        }
        boolean replaced = false;
        if (settingsStart >= 0) {
            // Only the settings section is edited: a same-named key elsewhere
            // in config.yml must never be touched.
            for (int index = settingsStart + 1; index < settingsEnd; index++) {
                Matcher matcher = existing.matcher(lines[index]);
                if (!matcher.matches()) {
                    continue;
                }
                String comment = matcher.group(3);
                if (comment.isEmpty()) {
                    lines[index] = matcher.group(1) + value;
                } else {
                    String trimmed = comment.stripLeading();
                    lines[index] = matcher.group(1) + value + " " + trimmed;
                }
                replaced = true;
            }
        }
        if (replaced) {
            return join(lines, newline, trailingNewline);
        }

        String indent = "  ";
        int settingsIndex = settingsStart;
        String addition = indent + key + ": " + value;
        if (settingsIndex >= 0) {
            String[] expanded = new String[lines.length + 1];
            System.arraycopy(lines, 0, expanded, 0, settingsIndex + 1);
            expanded[settingsIndex + 1] = addition;
            System.arraycopy(lines, settingsIndex + 1, expanded, settingsIndex + 2,
                    lines.length - settingsIndex - 1);
            return join(expanded, newline, trailingNewline);
        }

        String[] expanded = new String[lines.length + 2];
        System.arraycopy(lines, 0, expanded, 0, lines.length);
        expanded[lines.length] = "settings:";
        expanded[lines.length + 1] = addition;
        return join(expanded, newline, trailingNewline);
    }

    private static String join(String[] lines, String newline, boolean trailingNewline) {
        String joined = String.join(newline, lines);
        return trailingNewline ? joined + newline : joined;
    }
}
