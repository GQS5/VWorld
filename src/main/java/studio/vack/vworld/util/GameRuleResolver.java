package studio.vack.vworld.util;

import org.bukkit.GameRule;
import org.bukkit.NamespacedKey;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Version-tolerant GameRule lookup.
 *
 * The plugin is compiled against the 1.21.1 API so it can load on the full
 * 1.21.1+ line. Newer APIs moved GameRules into Registry; older APIs expose
 * GameRule.values(). Reflection allows both paths without linking
 * the 1.21.11+ Registry field into the 1.21.1 binary.
 */
public final class GameRuleResolver {

    // Explicit legacy-to-registry aliases for the rules renamed in the 1.21.11
    // GameRule registry transition. Do not normalize away punctuation: that can
    // turn distinct identifiers into the same candidate.
    private static final java.util.Map<String, String> LEGACY_TO_MODERN = java.util.Map.of(
            "domobspawning", "spawn_mobs",
            "dodaylightcycle", "advance_time",
            "doweathercycle", "advance_weather",
            "keepinventory", "keep_inventory",
            "mobgriefing", "mob_griefing"
    );

    private static final Object CACHE_LOCK = new Object();
    private static final java.util.Map<GameRule<?>, RuleEntry> ENTRY_CACHE =
            java.util.Collections.synchronizedMap(new java.util.IdentityHashMap<>());

    private static volatile List<RuleEntry> cachedEntries;
    private static volatile Object cachedRegistry;
    private static volatile boolean registryResolved;

    private GameRuleResolver() {
    }

    public record RuleEntry(GameRule<?> rule, String key, String legacyName) {
    }

    /** Cached, immutable snapshot. GameRules are server-wide constants and never change at runtime. */
    public static List<RuleEntry> all() {
        List<RuleEntry> cached = cachedEntries;
        if (cached != null) {
            return cached;
        }
        synchronized (CACHE_LOCK) {
            if (cachedEntries == null) {
                cachedEntries = List.copyOf(buildEntries());
            }
            return cachedEntries;
        }
    }

    private static List<RuleEntry> buildEntries() {
        List<RuleEntry> entries = new ArrayList<>();
        Object registry = registry();

        if (registry instanceof Iterable<?> iterable) {
            for (Object value : iterable) {
                if (value instanceof GameRule<?> rule) {
                    entries.add(entry(rule));
                }
            }
        }

        if (entries.isEmpty()) {
            Object values = invokeStatic(GameRule.class, "values");
            if (values != null && values.getClass().isArray()) {
                int length = Array.getLength(values);
                for (int i = 0; i < length; i++) {
                    Object value = Array.get(values, i);
                    if (value instanceof GameRule<?> rule) {
                        entries.add(entry(rule));
                    }
                }
            }
        }

        entries.sort(Comparator.comparing(RuleEntry::key, String.CASE_INSENSITIVE_ORDER));
        return List.copyOf(entries);
    }

    public static String key(GameRule<?> rule) {
        return entry(rule).key();
    }

    public static Optional<RuleEntry> find(String input) {
        if (input == null || input.isBlank()) {
            return Optional.empty();
        }

        String candidate = input.trim();
        GameRule<?> registered = lookupRegistry(candidate);
        if (registered != null) {
            return Optional.of(entry(registered));
        }

        String canonical = GameRuleNameMatcher.canonical(candidate);
        if (candidate.contains(":")) {
            int namespaceSeparator = candidate.indexOf(':');
            String namespace = candidate.substring(0, namespaceSeparator);
            // A namespaced input must be a real Minecraft registry key. On the
            // 1.21.1 legacy API, only known modern keys may fall back to aliases.
            if (!namespace.equalsIgnoreCase("minecraft") || !LEGACY_TO_MODERN.containsValue(canonical)) {
                return Optional.empty();
            }
        }
        String modernAlias = LEGACY_TO_MODERN.get(canonical);
        String reverseLegacy = LEGACY_TO_MODERN.entrySet().stream()
                .filter(entry -> entry.getValue().equals(canonical))
                .map(java.util.Map.Entry::getKey)
                .findFirst().orElse(null);

        List<RuleEntry> matches = all().stream().filter(entry ->
                GameRuleNameMatcher.matches(candidate, entry.key())
                        || GameRuleNameMatcher.matches(candidate, entry.legacyName())
                        || (modernAlias != null && GameRuleNameMatcher.matches(modernAlias, entry.key()))
                        || (reverseLegacy != null && (GameRuleNameMatcher.matches(reverseLegacy, entry.key())
                        || GameRuleNameMatcher.matches(reverseLegacy, entry.legacyName())))
        ).distinct().toList();

        // Ambiguous input is rejected instead of silently selecting the first rule.
        return matches.size() == 1 ? Optional.of(matches.get(0)) : Optional.empty();
    }

    private static RuleEntry entry(GameRule<?> rule) {
        RuleEntry cached = ENTRY_CACHE.get(rule);
        if (cached != null) {
            return cached;
        }
        RuleEntry created = buildEntry(rule);
        ENTRY_CACHE.put(rule, created);
        return created;
    }

    private static RuleEntry buildEntry(GameRule<?> rule) {
        String key = invokeString(rule, "getKey");
        String legacyName = invokeString(rule, "getName");

        if (key == null || key.isBlank()) {
            key = legacyName;
        }
        if (legacyName == null || legacyName.isBlank()) {
            legacyName = suffix(key);
        }
        return new RuleEntry(rule, key == null ? "unknown" : key, legacyName == null ? "unknown" : legacyName);
    }

    private static Object registry() {
        if (registryResolved) {
            return cachedRegistry;
        }
        synchronized (CACHE_LOCK) {
            if (!registryResolved) {
                cachedRegistry = resolveRegistry();
                registryResolved = true;
            }
            return cachedRegistry;
        }
    }

    private static Object resolveRegistry() {
        try {
            Class<?> registryClass = Class.forName("org.bukkit.Registry");
            Field field = registryClass.getField("GAME_RULE");
            return field.get(null);
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return null;
        }
    }

    private static GameRule<?> lookupRegistry(String input) {
        Object registry = registry();
        if (registry == null) {
            return null;
        }

        NamespacedKey key;
        try {
            key = input.contains(":")
                    ? NamespacedKey.fromString(input.toLowerCase(Locale.ROOT))
                    : NamespacedKey.minecraft(input.toLowerCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            return null;
        }
        if (key == null) {
            return null;
        }

        try {
            Class<?> registryClass = Class.forName("org.bukkit.Registry");
            Method get = registryClass.getMethod("get", NamespacedKey.class);
            Object value = get.invoke(registry, key);
            return value instanceof GameRule<?> rule ? rule : null;
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return null;
        }
    }

    private static Object invokeStatic(Class<?> type, String name) {
        return invokeStatic(type, name, new Class<?>[0]);
    }

    private static Object invokeStatic(Class<?> type, String name, Class<?>[] parameterTypes, Object... args) {
        try {
            Method method = type.getMethod(name, parameterTypes);
            return method.invoke(null, args);
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return null;
        }
    }

    private static String invokeString(Object target, String methodName) {
        try {
            Method method = target.getClass().getMethod(methodName);
            Object value = method.invoke(target);
            return value == null ? null : value.toString();
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return null;
        }
    }


    private static String suffix(String input) {
        if (input == null) {
            return null;
        }
        int colon = input.indexOf(':');
        return colon >= 0 ? input.substring(colon + 1) : input;
    }
}
