package studio.vack.vworld.command.sub;

import org.bukkit.World;
import org.bukkit.command.CommandSender;
import studio.vack.vworld.VWorldPlugin;
import studio.vack.vworld.command.BaseCommand;
import studio.vack.vworld.messages.MessageService;
import studio.vack.vworld.util.GameRuleResolver;
import studio.vack.vworld.util.RuleAccessor;
import studio.vack.vworld.util.WorldTimeParser;
import studio.vack.vworld.world.WorldManager;

import java.util.Locale;
import java.util.Map;

/** {@code /vworld world <world> time <set|add|query|lock|unlock> [value]} */
public final class TimeCommand extends BaseCommand {

    public TimeCommand(VWorldPlugin plugin, WorldManager worlds, MessageService messages) {
        super(plugin, worlds, messages);
    }

    @Override
    public String name() {
        return "time";
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (args.length < 3) {
            usage(sender, "/vworld world <world> time <set|add|query|lock|unlock> [value]");
            return;
        }
        String action = args[1].toLowerCase(Locale.ROOT);
        if (!action.equals("query") && !require(sender, "vworld.manage")) {
            return;
        }
        String worldName = args[2];
        switch (action) {
            case "query" -> {
                if (args.length != 3) {
                    usage(sender, "/vworld world <world> time query");
                    return;
                }
                scheduleWorld(sender, worldName, world -> send(sender, "time-query", Map.of(
                        "world", world.getName(), "time", world.getTime(), "full-time", world.getFullTime())));
            }
            case "set" -> {
                if (args.length != 4) {
                    usage(sender, "/vworld world <world> time set <day|noon|sunset|night|midnight|ticks>");
                    return;
                }
                final long ticks;
                try {
                    ticks = WorldTimeParser.parse(args[3]);
                } catch (IllegalArgumentException exception) {
                    send(sender, "time-invalid");
                    return;
                }
                scheduleWorld(sender, worldName, world -> {
                    world.setTime(ticks);
                    send(sender, "time-set", Map.of("world", world.getName(), "time", ticks));
                });
            }
            case "add" -> {
                if (args.length != 4) {
                    usage(sender, "/vworld world <world> time add <ticks>");
                    return;
                }
                final long delta;
                try {
                    delta = Long.parseLong(args[3]);
                } catch (NumberFormatException exception) {
                    send(sender, "time-invalid");
                    return;
                }
                scheduleWorld(sender, worldName, world -> {
                    long next;
                    try {
                        next = Math.floorMod(Math.addExact(world.getTime(), delta), 24000L);
                    } catch (ArithmeticException exception) {
                        send(sender, "time-invalid");
                        return;
                    }
                    world.setTime(next);
                    send(sender, "time-set", Map.of("world", world.getName(), "time", next));
                });
            }
            case "lock", "unlock" -> {
                if (args.length != 3) {
                    usage(sender, "/vworld world <world> time <lock|unlock>");
                    return;
                }
                boolean locked = action.equals("lock");
                scheduleWorld(sender, worldName, world -> {
                    if (!setDaylightCycle(world, !locked)) {
                        send(sender, "time-rule-unavailable");
                        return;
                    }
                    send(sender, locked ? "time-locked" : "time-unlocked", Map.of("world", world.getName()));
                });
            }
            default -> usage(sender, "/vworld world <world> time <set|add|query|lock|unlock> [value]");
        }
    }

    /** Resolves the daylight-cycle rule under both the legacy and registry names. */
    private boolean setDaylightCycle(World world, boolean enabled) {
        var rule = GameRuleResolver.find("minecraft:advance_time")
                .or(() -> GameRuleResolver.find("doDaylightCycle"));
        return rule.filter(entry -> RuleAccessor.write(world, entry.rule(), enabled)).isPresent();
    }
}
