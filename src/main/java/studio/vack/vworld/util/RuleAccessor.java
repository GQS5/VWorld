package studio.vack.vworld.util;

import org.bukkit.GameRule;
import org.bukkit.World;

import java.lang.reflect.Method;
import java.util.Locale;

/**
 * All direct GameRule access used by the commands lives here, including the
 * reflection fallbacks needed to run the same 1.21.1-compiled JAR on newer
 * server lines.
 */
public final class RuleAccessor {

    private RuleAccessor() {
    }

    public static GameRule<?> find(String input) {
        return GameRuleResolver.find(input).map(GameRuleResolver.RuleEntry::rule).orElse(null);
    }

    public static Object parse(GameRule<?> rule, String input) {
        if (rule == null || input == null) {
            return null;
        }
        String value = input.trim();
        if (rule.getType() == Boolean.class) {
            if (value.equalsIgnoreCase("true")) {
                return Boolean.TRUE;
            }
            if (value.equalsIgnoreCase("false")) {
                return Boolean.FALSE;
            }
            return null;
        }
        if (rule.getType() == Integer.class) {
            try {
                return Integer.valueOf(value);
            } catch (NumberFormatException exception) {
                return null;
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    public static Object read(World world, GameRule<?> rule) {
        return world.getGameRuleValue((GameRule<Object>) rule);
    }

    @SuppressWarnings("unchecked")
    public static boolean write(World world, GameRule<?> rule, Object value) {
        return world.setGameRule((GameRule<Object>) rule, value);
    }

    /**
     * Resolves the server default for a rule. Paper 26.x exposes it on
     * {@code GameRule}; older builds expose it through {@code World}. Both are
     * invoked reflectively so the plugin still loads on either API.
     */
    public static Object readDefault(World world, GameRule<?> rule) {
        try {
            Method method = GameRule.class.getMethod("getDefaultValue");
            return method.invoke(rule);
        } catch (ReflectiveOperationException | LinkageError ignored) {
            // Legacy API: ask the world instead.
        }
        try {
            Method method = World.class.getMethod("getGameRuleDefault", GameRule.class);
            return method.invoke(world, rule);
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return null;
        }
    }

    /** The display/key form of a rule, tolerating both legacy and registry naming. */
    public static String key(GameRule<?> rule) {
        return GameRuleResolver.key(rule);
    }

    /** Parses a GameRule value from a config string using the rule's declared type. */
    public static Object parseConfigValue(GameRule<?> rule, Object raw) {
        if (raw == null) {
            return null;
        }
        if (raw instanceof Boolean || raw instanceof Number) {
            if (rule.getType() == Boolean.class && raw instanceof Boolean) {
                return raw;
            }
            if (rule.getType() == Integer.class && raw instanceof Number number) {
                return number.intValue();
            }
        }
        return parse(rule, String.valueOf(raw).toLowerCase(Locale.ROOT));
    }
}
