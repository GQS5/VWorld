package studio.vack.vworld.command.sub;

import org.bukkit.command.CommandSender;
import studio.vack.vworld.VWorldPlugin;
import studio.vack.vworld.command.BaseCommand;
import studio.vack.vworld.command.SubCommand;
import studio.vack.vworld.messages.MessageService;
import studio.vack.vworld.world.WorldManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * {@code /vworld world <world> <action>} — one entry point for everything that
 * operates on a single world. The action implementations are the existing
 * subcommand classes; this dispatcher only reorders their arguments, so both
 * the behaviour and the permission checks stay in one place.
 */
public final class WorldCommand extends BaseCommand {

    /** Actions whose legacy form keeps the action before the world name. */
    private static final Set<String> ACTION_FIRST = Set.of("time", "spawn", "gamerule", "preset");

    static final String USAGE =
            "/vworld world <world> <info|load|unload|teleport|difficulty|time|gamerule|spawn|preset|delete>";

    private final Map<String, SubCommand> actions;

    public WorldCommand(VWorldPlugin plugin, WorldManager worlds, MessageService messages,
                        Map<String, SubCommand> actions) {
        super(plugin, worlds, messages);
        this.actions = Map.copyOf(actions);
    }

    @Override
    public String name() {
        return "world";
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (args.length < 2) {
            usage(sender, USAGE);
            return;
        }
        String worldName = args[1];
        if (args.length == 2) {
            run(sender, "info", new String[]{"info", worldName});
            return;
        }
        String requested = args[2].toLowerCase(Locale.ROOT);
        String action = canonical(requested);
        SubCommand command = actions.get(action);
        if (command == null) {
            usage(sender, USAGE);
            return;
        }
        if (!allowed(sender, command.permission())) {
            send(sender, "no-permission");
            return;
        }
        // `/world <world> spawn` reads the spawn; a few other actions have an
        // obvious read-only default when no sub-action follows.
        if (args.length == 3) {
            switch (action) {
                case "spawn" -> {
                    command.execute(sender, new String[]{"spawn", "get", worldName});
                    return;
                }
                case "time" -> {
                    command.execute(sender, new String[]{"time", "query", worldName});
                    return;
                }
                case "gamerule" -> {
                    command.execute(sender, new String[]{"gamerule", "list", worldName});
                    return;
                }
                case "preset" -> {
                    command.execute(sender, new String[]{"preset", "list"});
                    return;
                }
                default -> {
                }
            }
        }
        // Preset listing is global, so it never takes a world argument.
        if (action.equals("preset") && args.length == 4 && args[3].equalsIgnoreCase("list")) {
            command.execute(sender, new String[]{"preset", "list"});
            return;
        }
        command.execute(sender, legacyArguments(action, worldName, args));
    }

    /** Runs one action with a usage of its own, for the bare {@code /vworld world <world>} form. */
    private void run(CommandSender sender, String action, String[] legacyArguments) {
        SubCommand command = actions.get(action);
        if (command == null) {
            usage(sender, USAGE);
            return;
        }
        if (!allowed(sender, command.permission())) {
            send(sender, "no-permission");
            return;
        }
        command.execute(sender, legacyArguments);
    }

    private static String canonical(String requested) {
        return switch (requested) {
            case "tp" -> "teleport";
            case "rule" -> "gamerule";
            default -> requested;
        };
    }

    /**
     * Rewrites {@code world <world> <action> ...} into the layout the action
     * class already understands, for example {@code time set <world> day} or
     * {@code difficulty <world> hard}.
     */
    static String[] legacyArguments(String action, String worldName, String[] args) {
        List<String> legacy = new ArrayList<>();
        legacy.add(action);
        if (ACTION_FIRST.contains(action)) {
            // time|spawn|gamerule|preset keep their sub-action first:
            // world <world> time set day -> time set <world> day
            legacy.add(args[3].toLowerCase(Locale.ROOT));
            legacy.add(worldName);
            for (int index = 4; index < args.length; index++) {
                legacy.add(args[index]);
            }
            return legacy.toArray(String[]::new);
        }
        legacy.add(worldName);
        for (int index = 3; index < args.length; index++) {
            legacy.add(args[index]);
        }
        return legacy.toArray(String[]::new);
    }

    private static boolean allowed(CommandSender sender, String permission) {
        return permission == null || sender.hasPermission(permission);
    }
}
