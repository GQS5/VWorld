package studio.vack.vworld.command.sub;

import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import studio.vack.vworld.VWorldPlugin;
import studio.vack.vworld.command.BaseCommand;
import studio.vack.vworld.messages.MessageService;
import studio.vack.vworld.util.FiniteCoordinateParser;
import studio.vack.vworld.world.WorldManager;

import java.util.Locale;
import java.util.Map;

/** {@code /vworld world <world> spawn <set|get> [x y z]} */
public final class SpawnCommand extends BaseCommand {

    public SpawnCommand(VWorldPlugin plugin, WorldManager worlds, MessageService messages) {
        super(plugin, worlds, messages);
    }

    @Override
    public String name() {
        return "spawn";
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (args.length < 3) {
            usage(sender, "/vworld world <world> spawn <set|get> [x y z]");
            return;
        }
        String action = args[1].toLowerCase(Locale.ROOT);
        String worldName = args[2];
        if (action.equals("get")) {
            if (args.length != 3) {
                usage(sender, "/vworld world <world> spawn get");
                return;
            }
            scheduleRegionWorld(sender, worldName, world -> {
                Location spawn = world.getSpawnLocation();
                send(sender, "spawn-location", Map.of(
                        "world", world.getName(), "x", spawn.getBlockX(), "y", spawn.getBlockY(),
                        "z", spawn.getBlockZ(), "yaw", Math.round(spawn.getYaw()),
                        "pitch", Math.round(spawn.getPitch())));
            });
            return;
        }
        if (!action.equals("set")) {
            usage(sender, "/vworld world <world> spawn <set|get> [x y z]");
            return;
        }
        if (!require(sender, "vworld.manage")) {
            return;
        }

        final Location target;
        if (args.length == 3) {
            if (!(sender instanceof Player player)) {
                send(sender, "player-only");
                return;
            }
            Location current = player.getLocation().clone();
            if (current.getWorld() == null || !current.getWorld().getName().equalsIgnoreCase(worldName)) {
                send(sender, "spawn-set-same-world", Map.of("world", worldName));
                return;
            }
            target = current;
        } else if (args.length == 6) {
            try {
                double x = FiniteCoordinateParser.parse(args[3]);
                double y = FiniteCoordinateParser.parse(args[4]);
                double z = FiniteCoordinateParser.parse(args[5]);
                target = new Location(null, x, y, z);
            } catch (NumberFormatException exception) {
                send(sender, "spawn-coordinate-invalid");
                return;
            }
        } else {
            usage(sender, "/vworld world <world> spawn set [x y z]");
            return;
        }

        scheduleRegionWorld(sender, worldName, world -> {
            Location applied = new Location(world, target.getX(), target.getY(), target.getZ(),
                    target.getYaw(), target.getPitch());
            if (world.setSpawnLocation(applied)) {
                send(sender, "spawn-set", Map.of(
                        "world", world.getName(), "x", applied.getBlockX(),
                        "y", applied.getBlockY(), "z", applied.getBlockZ()));
            } else {
                send(sender, "generic-error");
            }
        });
    }
}
