package studio.vack.vworld.command;

import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import studio.vack.vworld.VWorldPlugin;
import studio.vack.vworld.command.sub.CreateCommand;
import studio.vack.vworld.command.sub.DeleteCommand;
import studio.vack.vworld.command.sub.DifficultyCommand;
import studio.vack.vworld.command.sub.GameRuleCommand;
import studio.vack.vworld.command.sub.HelpCommand;
import studio.vack.vworld.command.sub.ImportCommand;
import studio.vack.vworld.command.sub.InfoCommand;
import studio.vack.vworld.command.sub.ListCommand;
import studio.vack.vworld.command.sub.LoadCommand;
import studio.vack.vworld.command.sub.PortalCommand;
import studio.vack.vworld.command.sub.PresetCommand;
import studio.vack.vworld.command.sub.ReloadCommand;
import studio.vack.vworld.command.sub.SpawnCommand;
import studio.vack.vworld.command.sub.TeleportCommand;
import studio.vack.vworld.command.sub.TimeCommand;
import studio.vack.vworld.command.sub.TrashCommand;
import studio.vack.vworld.command.sub.UnloadCommand;
import studio.vack.vworld.command.sub.WorldCommand;
import studio.vack.vworld.messages.MessageService;
import studio.vack.vworld.world.WorldManager;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Thin dispatcher for {@code /vworld}.
 *
 * <p>Top-level commands stay short: {@code help}, {@code list}, {@code create},
 * {@code import}, {@code world}, {@code trash}, {@code portal} and
 * {@code reload}. Everything that acts on one world lives under
 * {@code /vworld world <world> <action>}, so the first completion after
 * {@code world} is always the list of world names.</p>
 */
public final class VWorldCommand implements CommandExecutor, TabCompleter {

    private final MessageService messages;
    private final Map<String, SubCommand> subcommands = new LinkedHashMap<>();
    private final HelpCommand help;
    private final TabSuggestions.Source tabSource;

    public VWorldCommand(VWorldPlugin plugin, WorldManager worlds, MessageService messages) {
        this.messages = messages;
        this.help = new HelpCommand(plugin, worlds, messages);
        this.tabSource = new WorldTabSource(plugin, worlds);

        Map<String, SubCommand> worldActions = new LinkedHashMap<>();
        worldActions.put("info", new InfoCommand(plugin, worlds, messages));
        worldActions.put("load", new LoadCommand(plugin, worlds, messages));
        worldActions.put("unload", new UnloadCommand(plugin, worlds, messages));
        worldActions.put("teleport", new TeleportCommand(plugin, worlds, messages));
        worldActions.put("difficulty", new DifficultyCommand(plugin, worlds, messages));
        worldActions.put("time", new TimeCommand(plugin, worlds, messages));
        worldActions.put("gamerule", new GameRuleCommand(plugin, worlds, messages));
        worldActions.put("spawn", new SpawnCommand(plugin, worlds, messages));
        worldActions.put("preset", new PresetCommand(plugin, worlds, messages));
        worldActions.put("delete", new DeleteCommand(plugin, worlds, messages));

        register(help,
                new CreateCommand(plugin, worlds, messages),
                new ListCommand(plugin, worlds, messages),
                new ImportCommand(plugin, worlds, messages),
                new WorldCommand(plugin, worlds, messages, worldActions),
                new TrashCommand(plugin, worlds, messages),
                new PortalCommand(plugin, worlds, messages),
                new ReloadCommand(plugin, worlds, messages));
        // The previous flat layout (for example /vworld time set <world> day)
        // keeps working for existing scripts. These entries are hidden: they are
        // not listed in help or offered by tab completion.
        register(worldActions.values().toArray(SubCommand[]::new));
    }

    private void register(SubCommand... commands) {
        for (SubCommand command : commands) {
            subcommands.put(command.name(), command);
            for (String alias : command.aliases()) {
                subcommands.put(alias, command);
            }
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            help.sendHelp(sender);
            return true;
        }
        SubCommand subcommand = subcommands.get(args[0].toLowerCase(Locale.ROOT));
        if (subcommand == null) {
            help.sendHelp(sender);
            return true;
        }
        if (!allowed(sender, subcommand.permission())) {
            messages.send(sender, "no-permission");
            return true;
        }
        subcommand.execute(sender, args);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission("vworld.read")) {
            return args.length <= 1
                    ? TabSuggestions.filter(args.length == 0 ? "" : args[0], List.of("help"))
                    : List.of();
        }
        if (args.length >= 1) {
            SubCommand subcommand = subcommands.get(args[0].toLowerCase(Locale.ROOT));
            if (subcommand != null && !allowed(sender, subcommand.permission())) {
                return List.of();
            }
        }
        // A player's own coordinates are the useful suggestion for spawn set:
        // /vworld world <world> spawn set x y z
        if (sender instanceof Player player && args.length >= 5 && args.length <= 7
                && args[0].equalsIgnoreCase("world") && args[2].equalsIgnoreCase("spawn")
                && args[3].equalsIgnoreCase("set") && sender.hasPermission("vworld.manage")) {
            Location location = player.getLocation();
            if (location != null) {
                int axis = args.length - 5;
                int value = axis == 0 ? location.getBlockX() : axis == 1 ? location.getBlockY() : location.getBlockZ();
                return TabSuggestions.filter(args[args.length - 1], List.of(String.valueOf(value)));
            }
        }
        TabSuggestions.Access access = new TabSuggestions.Access(
                sender.hasPermission("vworld.manage"),
                sender.hasPermission("vworld.danger"),
                sender.hasPermission("vworld.teleport"));
        return TabSuggestions.complete(tabSource, args, access);
    }

    private static boolean allowed(CommandSender sender, String permission) {
        return permission == null || sender.hasPermission(permission);
    }
}
