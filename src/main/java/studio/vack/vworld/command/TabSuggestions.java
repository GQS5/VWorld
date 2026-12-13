package studio.vack.vworld.command;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Pure tab-completion logic. It only reads flat, immutable name lists, which
 * keeps the whole command tree testable without a running server and avoids
 * repeated world lookups during a completion request.
 */
public final class TabSuggestions {

    /** Snapshot of the names a completion may offer. */
    public interface Source {
        /** All known worlds: managed plus currently loaded. */
        List<String> worldNames();

        List<String> loadedWorldNames();

        List<String> loadedManagedWorldNames();

        List<String> loadableManagedWorldNames();

        /** Loaded worlds that are not managed yet, i.e. import candidates. */
        List<String> unmanagedLoadedWorldNames();

        /** Managed, unloaded worlds, including missing-folder entries delete can unregister. */
        List<String> deletableManagedWorldNames();

        /** Trash entry ids that can be restored or purged. */
        List<String> trashEntryIds();

        /** Online player names, for commands that accept a player argument. */
        default List<String> onlinePlayerNames() {
            return List.of();
        }

        List<String> gameRuleKeys();

        List<String> presetNames();

        /** Whether runtime world lifecycle commands are usable on this platform. */
        default boolean lifecycleSupported() {
            return true;
        }

        /** Whether preset commands are usable with the currently loaded presets.yml. */
        default boolean presetsSupported() {
            return true;
        }

        /** Valid page numbers for {@code gamerule list}. */
        default List<String> gameRulePages() {
            return List.of("1", "2", "3");
        }

        /** Value examples appropriate for the selected rule's type. */
        default List<String> gameRuleValueSuggestions(String rule) {
            return List.of("true", "false", "0", "1", "100", "1000");
        }

        /** Example for a spawn coordinate axis (0=x, 1=y, 2=z). */
        default List<String> coordinateSuggestions(int axis) {
            return List.of("0");
        }
    }

    /** Which suggestions the sender is allowed to see. */
    public record Access(boolean canManage, boolean canDanger) {

        public static final Access FULL = new Access(true, true);
        public static final Access READ_ONLY = new Access(false, false);
    }

    private static final List<String> KINDS = List.of("void", "normal");
    private static final List<String> DIFFICULTIES = List.of("peaceful", "easy", "normal", "hard");
    private static final List<String> TIME_ACTIONS = List.of("set", "add", "query", "lock", "unlock");
    private static final List<String> TIME_READ_ACTIONS = List.of("query");
    private static final List<String> SPAWN_ACTIONS = List.of("set", "get");
    private static final List<String> SPAWN_READ_ACTIONS = List.of("get");
    private static final List<String> RULE_ACTIONS = List.of("list", "get", "set", "reset");
    private static final List<String> RULE_READ_ACTIONS = List.of("list", "get");
    private static final List<String> PRESET_ACTIONS = List.of("list", "apply");
    private static final List<String> PRESET_READ_ACTIONS = List.of("list");
    private static final List<String> PORTAL_TARGETS = List.of("end", "nether", "both", "status");
    private static final List<String> PORTAL_STATES = List.of("open", "close");
    private static final List<String> TRASH_ACTIONS = List.of("list", "restore", "purge");
    private static final List<String> TIME_VALUES = List.of(
            "day", "noon", "sunset", "night", "midnight",
            "0", "1000", "6000", "12000", "13000", "18000", "23000");
    private static final List<String> TIME_ADD_VALUES = List.of(
            "0", "100", "1000", "-1000", "6000", "-6000", "12000", "-12000");
    private static final List<String> CONFIRM = List.of("confirm");

    private TabSuggestions() {
    }

    public static List<String> complete(Source source, String[] args) {
        return complete(source, args, Access.FULL);
    }

    public static List<String> complete(Source source, String[] args, Access access) {
        List<String> root = roots(access, source);
        if (args.length == 0) {
            return root;
        }
        if (args.length == 1) {
            return filter(args[0], root);
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        boolean canManage = access.canManage();
        boolean canDanger = access.canDanger();
        boolean lifecycle = source.lifecycleSupported();

        if (args.length == 2) {
            return switch (sub) {
                case "create" -> List.of();
                case "import" -> canDanger && lifecycle
                        ? filter(args[1], source.unmanagedLoadedWorldNames()) : List.of();
                case "delete" -> canDanger && lifecycle
                        ? filter(args[1], source.deletableManagedWorldNames()) : List.of();
                case "info" -> filter(args[1], source.worldNames());
                case "load" -> canManage && lifecycle
                        ? filter(args[1], source.loadableManagedWorldNames()) : List.of();
                case "unload" -> canManage && lifecycle
                        ? filter(args[1], source.loadedManagedWorldNames()) : List.of();
                case "teleport", "tp" -> canManage
                        ? filter(args[1], source.loadedWorldNames()) : List.of();
                case "difficulty" -> canManage
                        ? filter(args[1], source.loadedWorldNames()) : List.of();
                case "time" -> filter(args[1], canManage ? TIME_ACTIONS : TIME_READ_ACTIONS);
                case "spawn" -> filter(args[1], canManage ? SPAWN_ACTIONS : SPAWN_READ_ACTIONS);
                case "gamerule", "rule" -> filter(args[1], canManage ? RULE_ACTIONS : RULE_READ_ACTIONS);
                case "preset" -> !source.presetsSupported() ? List.of()
                        : filter(args[1], canManage ? PRESET_ACTIONS : PRESET_READ_ACTIONS);
                case "portal" -> canDanger
                        ? filter(args[1], PORTAL_TARGETS) : List.of();
                case "trash" -> canDanger
                        ? filter(args[1], TRASH_ACTIONS) : List.of();
                default -> List.of();
            };
        }

        if (args.length == 3) {
            return switch (sub) {
                case "create", "import" -> canDanger && lifecycle ? filter(args[2], KINDS) : List.of();
                case "delete" -> canDanger && lifecycle ? filter(args[2], CONFIRM) : List.of();
                case "difficulty" -> canManage ? filter(args[2], DIFFICULTIES) : List.of();
                case "teleport", "tp" -> canManage
                        ? filter(args[2], source.onlinePlayerNames()) : List.of();
                case "spawn" -> spawnWorlds(source, args, canManage);
                case "time" -> timeWorlds(source, args, canManage);
                case "gamerule", "rule" -> ruleWorlds(source, args, canManage);
                case "preset" -> canManage && source.presetsSupported() && args[1].equalsIgnoreCase("apply")
                        ? filter(args[2], source.loadedWorldNames()) : List.of();
                case "portal" -> canDanger && isPortalTarget(args[1])
                        ? filter(args[2], PORTAL_STATES) : List.of();
                case "trash" -> !canDanger ? List.of()
                        : (args[1].equalsIgnoreCase("restore") || args[1].equalsIgnoreCase("purge"))
                                ? filter(args[2], source.trashEntryIds()) : List.of();
                default -> List.of();
            };
        }

        if (args.length == 4) {
            if (sub.equals("time") && args[1].equalsIgnoreCase("set")) {
                return canManage ? filter(args[3], TIME_VALUES) : List.of();
            }
            if (sub.equals("time") && args[1].equalsIgnoreCase("add")) {
                return canManage ? filter(args[3], TIME_ADD_VALUES) : List.of();
            }
            if (sub.equals("spawn") && args[1].equalsIgnoreCase("set")) {
                return canManage ? filter(args[3], source.coordinateSuggestions(0)) : List.of();
            }
            if (sub.equals("gamerule") || sub.equals("rule")) {
                if (args[1].equalsIgnoreCase("get")) {
                    return filter(args[3], source.gameRuleKeys());
                }
                if ((args[1].equalsIgnoreCase("set") || args[1].equalsIgnoreCase("reset")) && canManage) {
                    return filter(args[3], source.gameRuleKeys());
                }
                if (args[1].equalsIgnoreCase("list")) {
                    return filter(args[3], source.gameRulePages());
                }
                return List.of();
            }
            if (sub.equals("preset") && args[1].equalsIgnoreCase("apply")) {
                return canManage && source.presetsSupported()
                        ? filter(args[3], source.presetNames()) : List.of();
            }
            if (sub.equals("trash") && args[1].equalsIgnoreCase("purge")) {
                return canDanger ? filter(args[3], CONFIRM) : List.of();
            }
            return List.of();
        }

        if (args.length == 5) {
            if ((sub.equals("gamerule") || sub.equals("rule"))
                    && args[1].equalsIgnoreCase("set")) {
                return canManage ? filter(args[4], source.gameRuleValueSuggestions(args[3])) : List.of();
            }
            if (sub.equals("spawn") && args[1].equalsIgnoreCase("set")) {
                return canManage ? filter(args[4], source.coordinateSuggestions(1)) : List.of();
            }
            return List.of();
        }

        if (args.length == 6 && sub.equals("spawn") && args[1].equalsIgnoreCase("set")) {
            return canManage ? filter(args[5], source.coordinateSuggestions(2)) : List.of();
        }
        return List.of();
    }

    private static List<String> spawnWorlds(Source source, String[] args, boolean canManage) {
        if (args[1].equalsIgnoreCase("get")) {
            return filter(args[2], source.loadedWorldNames());
        }
        return canManage && args[1].equalsIgnoreCase("set")
                ? filter(args[2], source.loadedWorldNames()) : List.of();
    }

    private static List<String> timeWorlds(Source source, String[] args, boolean canManage) {
        if (args[1].equalsIgnoreCase("query")) {
            return filter(args[2], source.loadedWorldNames());
        }
        boolean write = args[1].equalsIgnoreCase("set") || args[1].equalsIgnoreCase("add")
                || args[1].equalsIgnoreCase("lock") || args[1].equalsIgnoreCase("unlock");
        return canManage && write ? filter(args[2], source.loadedWorldNames()) : List.of();
    }

    private static List<String> ruleWorlds(Source source, String[] args, boolean canManage) {
        if (args[1].equalsIgnoreCase("list") || args[1].equalsIgnoreCase("get")) {
            return filter(args[2], source.loadedWorldNames());
        }
        boolean write = args[1].equalsIgnoreCase("set") || args[1].equalsIgnoreCase("reset");
        return canManage && write ? filter(args[2], source.loadedWorldNames()) : List.of();
    }

    private static boolean isPortalTarget(String target) {
        return target.equalsIgnoreCase("end") || target.equalsIgnoreCase("nether") || target.equalsIgnoreCase("both");
    }

    /**
     * Root commands visible to the sender. Read-capable mixed commands are
     * always offered because every sender reaching completion has read access;
     * write-only roots follow the sender's manage/danger access, and lifecycle
     * roots disappear where the platform cannot run them.
     */
    private static List<String> roots(Access access, Source source) {
        boolean lifecycle = source.lifecycleSupported();
        List<String> roots = new ArrayList<>();
        roots.add("help");
        if (access.canDanger() && lifecycle) {
            roots.add("create");
        }
        roots.add("list");
        roots.add("info");
        if (access.canDanger() && lifecycle) {
            roots.add("import");
        }
        if (access.canManage() && lifecycle) {
            roots.add("load");
            roots.add("unload");
        }
        if (access.canManage()) {
            roots.add("teleport");
        }
        if (access.canDanger() && lifecycle) {
            roots.add("delete");
        }
        if (access.canDanger()) {
            roots.add("trash");
        }
        if (access.canManage()) {
            roots.add("difficulty");
        }
        roots.add("time");
        roots.add("spawn");
        roots.add("gamerule");
        roots.add("rule");
        if (source.presetsSupported()) {
            roots.add("preset");
        }
        if (access.canDanger()) {
            roots.add("reload");
            roots.add("portal");
        }
        return roots;
    }

    static List<String> filter(String token, List<String> candidates) {
        if (token == null || token.isEmpty()) {
            return new ArrayList<>(candidates);
        }
        String lower = token.toLowerCase(Locale.ROOT);
        List<String> matches = new ArrayList<>();
        for (String candidate : candidates) {
            String loweredCandidate = candidate.toLowerCase(Locale.ROOT);
            int colon = loweredCandidate.lastIndexOf(':');
            boolean suffixMatch = colon >= 0 && loweredCandidate.substring(colon + 1).startsWith(lower);
            if (loweredCandidate.startsWith(lower) || suffixMatch) {
                matches.add(candidate);
            }
        }
        return matches;
    }
}
