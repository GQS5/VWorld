package studio.vack.vworld.command;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Pure tab-completion logic. It only reads flat, immutable name lists, which
 * keeps the whole command tree testable without a running server and avoids
 * repeated world lookups during a completion request.
 *
 * <p>The tree follows the command layout: every per-world action lives under
 * {@code /vworld world <world> <action>}, so world names are the very first
 * completion after {@code world}.</p>
 */
public final class TabSuggestions {

    /** Snapshot of the names a completion may offer. */
    public interface Source {
        /** All known worlds: managed plus currently loaded. */
        List<String> worldNames();

        List<String> loadedWorldNames();

        List<String> loadedManagedWorldNames();

        List<String> loadableManagedWorldNames();

        /** Loaded worlds and world folders that are not managed yet, i.e. import candidates. */
        List<String> importableWorldNames();

        /** Managed worlds that can be deleted (everything except the primary world). */
        List<String> deletableManagedWorldNames();

        /** Trash selectors: the 1-based numbers shown by {@code trash list}, plus world names. */
        List<String> trashSelectors();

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
    public record Access(boolean canManage, boolean canDanger, boolean canTeleport) {

        public static final Access FULL = new Access(true, true, true);
        public static final Access READ_ONLY = new Access(false, false, false);

        /** Teleport access follows manage access unless a caller says otherwise. */
        public Access(boolean canManage, boolean canDanger) {
            this(canManage, canDanger, canManage);
        }
    }

    private static final List<String> KINDS = List.of("void", "normal", "flat", "nether", "end");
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
        if (sub.equals("tp")) {
            sub = "teleport";
        } else if (sub.equals("rule")) {
            sub = "gamerule";
        }
        boolean canManage = access.canManage();
        boolean canDanger = access.canDanger();
        boolean lifecycle = source.lifecycleSupported();

        if (args.length == 2) {
            return switch (sub) {
                case "create" -> List.of();
                case "import" -> canDanger && lifecycle
                        ? filter(args[1], source.importableWorldNames()) : List.of();
                case "world" -> filter(args[1], source.worldNames());
                case "trash" -> canDanger ? filter(args[1], TRASH_ACTIONS) : List.of();
                case "portal" -> canDanger ? filter(args[1], PORTAL_TARGETS) : List.of();
                // Legacy flat commands keep working as hidden aliases; they
                // still complete the same arguments as their grouped form.
                case "info", "load", "unload", "delete", "teleport", "difficulty" ->
                        legacyWorldArgument(sub, args[1], source, access);
                case "time" -> access.canManage() ? filter(args[1], TIME_ACTIONS) : filter(args[1], TIME_READ_ACTIONS);
                case "gamerule", "rule" -> access.canManage() ? filter(args[1], RULE_ACTIONS) : filter(args[1], RULE_READ_ACTIONS);
                case "spawn" -> access.canManage() ? filter(args[1], SPAWN_ACTIONS) : filter(args[1], SPAWN_READ_ACTIONS);
                default -> List.of();
            };
        }

        if (sub.equals("world")) {
            return completeWorld(source, args, access);
        }

        if (args.length == 3) {
            return switch (sub) {
                case "create", "import" -> canDanger && lifecycle ? filter(args[2], KINDS) : List.of();
                case "trash" -> !canDanger ? List.of()
                        : (args[1].equalsIgnoreCase("restore") || args[1].equalsIgnoreCase("purge"))
                                ? filter(args[2], source.trashSelectors()) : List.of();
                case "portal" -> canDanger && isPortalTarget(args[1])
                        ? filter(args[2], PORTAL_STATES) : List.of();
                // Legacy time|spawn|gamerule take their action first:
                // time set <world> [value], so the world name comes third.
                case "time", "gamerule", "spawn" -> actionFirstWorldArgument(sub, args[1], args[2], source, access);
                // Legacy teleport takes the world first: teleport <world> <player>.
                case "teleport" -> access.canTeleport()
                        ? filter(args[2], source.onlinePlayerNames()) : List.of();
                default -> List.of();
            };
        }

        // Legacy depth-4 and deeper positions, for example
        // time set <world> <value>, spawn set <world> <x> <y> <z>,
        // gamerule set <world> <rule> <value>, preset apply <world> <preset>,
        // and trash purge <entry> confirm.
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
            if (sub.equals("gamerule")) {
                if (args[1].equalsIgnoreCase("get") || (args[1].equalsIgnoreCase("set")
                        || args[1].equalsIgnoreCase("reset")) && canManage) {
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
            if (sub.equals("gamerule") && args[1].equalsIgnoreCase("set")) {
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

    private static List<String> completeWorld(Source source, String[] args, Access access) {
        boolean canManage = access.canManage();
        if (args.length == 3) {
            return filter(args[2], worldActions(access, source));
        }
        String action = args[2].toLowerCase(Locale.ROOT);
        if (action.equals("tp")) {
            action = "teleport";
        } else if (action.equals("rule")) {
            action = "gamerule";
        }
        if (args.length == 4) {
            return switch (action) {
                case "teleport" -> access.canTeleport()
                        ? filter(args[3], source.onlinePlayerNames()) : List.of();
                case "difficulty" -> canManage ? filter(args[3], DIFFICULTIES) : List.of();
                case "time" -> filter(args[3], canManage ? TIME_ACTIONS : TIME_READ_ACTIONS);
                case "spawn" -> filter(args[3], canManage ? SPAWN_ACTIONS : SPAWN_READ_ACTIONS);
                case "gamerule" -> filter(args[3], canManage ? RULE_ACTIONS : RULE_READ_ACTIONS);
                case "preset" -> !source.presetsSupported() ? List.of()
                        : filter(args[3], canManage ? PRESET_ACTIONS : PRESET_READ_ACTIONS);
                default -> List.of();
            };
        }
        if (args.length == 5) {
            return switch (action) {
                case "time" -> !canManage ? List.of()
                        : args[3].equalsIgnoreCase("set") ? filter(args[4], TIME_VALUES)
                        : args[3].equalsIgnoreCase("add") ? filter(args[4], TIME_ADD_VALUES)
                        : List.of();
                case "spawn" -> canManage && args[3].equalsIgnoreCase("set")
                        ? filter(args[4], source.coordinateSuggestions(0)) : List.of();
                case "gamerule" -> {
                    if (args[3].equalsIgnoreCase("list")) {
                        yield filter(args[4], source.gameRulePages());
                    }
                    if (args[3].equalsIgnoreCase("get")
                            || (canManage && (args[3].equalsIgnoreCase("set")
                            || args[3].equalsIgnoreCase("reset")))) {
                        yield filter(args[4], source.gameRuleKeys());
                    }
                    yield List.of();
                }
                case "preset" -> canManage && source.presetsSupported()
                        && args[3].equalsIgnoreCase("apply")
                        ? filter(args[4], source.presetNames()) : List.of();
                default -> List.of();
            };
        }
        if (args.length == 6) {
            if (action.equals("gamerule") && canManage && args[3].equalsIgnoreCase("set")) {
                return filter(args[5], source.gameRuleValueSuggestions(args[4]));
            }
            if (action.equals("spawn") && canManage && args[3].equalsIgnoreCase("set")) {
                return filter(args[5], source.coordinateSuggestions(1));
            }
            return List.of();
        }
        if (args.length == 7 && action.equals("spawn") && canManage
                && args[3].equalsIgnoreCase("set")) {
            return filter(args[6], source.coordinateSuggestions(2));
        }
        return List.of();
    }

    private static boolean isPortalTarget(String target) {
        return target.equalsIgnoreCase("end") || target.equalsIgnoreCase("nether") || target.equalsIgnoreCase("both");
    }

    /**
     * Legacy world-first commands ({@code info <world>}, {@code load <world>},
     * {@code unload <world>}, {@code delete <world>}, {@code teleport <world>}
     * and {@code difficulty <world>}) complete managed world names, narrowed
     * by the sender's access.
     */
    private static List<String> legacyWorldArgument(String sub, String token, Source source, Access access) {
        List<String> worlds;
        switch (sub) {
            case "info" -> worlds = source.worldNames();
            case "load" -> worlds = access.canManage() ? source.loadableManagedWorldNames() : List.of();
            case "unload" -> worlds = access.canManage() ? source.loadedManagedWorldNames() : List.of();
            case "delete" -> worlds = access.canDanger() ? source.deletableManagedWorldNames() : List.of();
            case "teleport" -> worlds = access.canTeleport() ? source.loadedWorldNames() : List.of();
            default -> worlds = access.canManage() ? source.loadedWorldNames() : List.of();
        }
        return filter(token, worlds);
    }

    /**
     * Legacy action-first commands ({@code time <action> <world>},
     * {@code gamerule <action> <world>}, {@code spawn <action> <world>})
     * complete the world name after the action.
     */
    private static List<String> actionFirstWorldArgument(String sub, String actionToken, String token, Source source, Access access) {
        boolean known;
        switch (sub) {
            case "time" -> known = switch (actionToken.toLowerCase(Locale.ROOT)) {
                case "set", "add", "query", "lock", "unlock" -> true;
                default -> false;
            };
            case "gamerule" -> known = switch (actionToken.toLowerCase(Locale.ROOT)) {
                case "list", "get", "set", "reset" -> true;
                default -> false;
            };
            case "spawn" -> known = switch (actionToken.toLowerCase(Locale.ROOT)) {
                case "get", "set" -> true;
                default -> false;
            };
            default -> known = false;
        }
        if (!known) {
            return List.of();
        }
        if (isWriteAction(sub, actionToken) && !access.canManage()) {
            return List.of();
        }
        return filter(token, source.worldNames());
    }

    /** Whether the given action of a legacy action-first command writes to a world. */
    private static boolean isWriteAction(String sub, String actionToken) {
        return switch (sub) {
            case "time" -> !actionToken.equalsIgnoreCase("query");
            case "gamerule" -> actionToken.equalsIgnoreCase("set") || actionToken.equalsIgnoreCase("reset");
            case "spawn" -> actionToken.equalsIgnoreCase("set");
            default -> false;
        };
    }

    /** Actions offered for one world, in the order the help lists them. */
    private static List<String> worldActions(Access access, Source source) {
        boolean lifecycle = source.lifecycleSupported();
        List<String> actions = new ArrayList<>();
        actions.add("info");
        if (access.canTeleport()) {
            actions.add("teleport");
        }
        if (access.canManage() && lifecycle) {
            actions.add("load");
            actions.add("unload");
        }
        if (access.canManage()) {
            actions.add("difficulty");
        }
        actions.add("time");
        actions.add("spawn");
        actions.add("gamerule");
        if (source.presetsSupported()) {
            actions.add("preset");
        }
        if (access.canDanger() && lifecycle) {
            actions.add("delete");
        }
        return actions;
    }

    /**
     * Root commands visible to the sender. Every entry is a stable top-level
     * command; per-world work is grouped under {@code world}.
     */
    private static List<String> roots(Access access, Source source) {
        boolean lifecycle = source.lifecycleSupported();
        List<String> roots = new ArrayList<>();
        roots.add("help");
        roots.add("world");
        roots.add("list");
        if (access.canDanger() && lifecycle) {
            roots.add("create");
            roots.add("import");
        }
        if (access.canDanger()) {
            roots.add("trash");
            roots.add("portal");
            roots.add("reload");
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
