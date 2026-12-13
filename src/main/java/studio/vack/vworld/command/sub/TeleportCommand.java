package studio.vack.vworld.command.sub;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import studio.vack.vworld.VWorldPlugin;
import studio.vack.vworld.command.BaseCommand;
import studio.vack.vworld.messages.MessageService;
import studio.vack.vworld.world.WorldManager;

import java.util.List;
import java.util.Map;
import java.util.logging.Level;

/**
 * {@code /vworld world <world> teleport [player]}
 *
 * <p>Teleports to the world's spawn point. The destination chunk is loaded by
 * {@link Player#teleportAsync(Location)}, which is safe on both Paper and Folia;
 * the world region thread only reads the spawn location.</p>
 */
public final class TeleportCommand extends BaseCommand {

    public TeleportCommand(VWorldPlugin plugin, WorldManager worlds, MessageService messages) {
        super(plugin, worlds, messages);
    }

    @Override
    public String name() {
        return "teleport";
    }

    @Override
    public List<String> aliases() {
        return List.of("tp");
    }

    @Override
    public String permission() {
        return "vworld.teleport";
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (args.length < 2 || args.length > 3) {
            usage(sender, "/vworld world <world> teleport [player]");
            return;
        }
        String worldName = args[1];
        Player target;
        boolean self;
        if (args.length == 3) {
            if (!sender.hasPermission("vworld.teleport.others")) {
                send(sender, "teleport-others-denied");
                return;
            }
            target = Bukkit.getPlayerExact(args[2]);
            if (target == null) {
                send(sender, "teleport-player-not-found", Map.of("player", args[2]));
                return;
            }
            self = sender instanceof Player player && player.getUniqueId().equals(target.getUniqueId());
        } else {
            if (!(sender instanceof Player player)) {
                send(sender, "player-only");
                return;
            }
            target = player;
            self = true;
        }
        if (worlds.getLoadedWorld(worldName) == null) {
            if (worlds.getRecord(worldName).isPresent()) {
                send(sender, "teleport-world-not-loaded", Map.of("world", worldName));
            } else {
                send(sender, "world-not-found", Map.of("world", worldName));
            }
            return;
        }
        scheduleRegionWorld(sender, worldName, world -> {
            Location destination = world.getSpawnLocation();
            target.teleportAsync(destination).whenComplete((moved, error) -> {
                if (error != null || !Boolean.TRUE.equals(moved)) {
                    if (error != null) {
                        plugin.getLogger().log(Level.WARNING,
                                "Could not teleport " + target.getName() + " to '" + world.getName() + "'.",
                                error);
                    }
                    send(sender, "teleport-failed", Map.of("world", world.getName()));
                    return;
                }
                if (self) {
                    send(sender, "teleport-success", Map.of("world", world.getName()));
                    return;
                }
                send(sender, "teleport-other-success",
                        Map.of("player", target.getName(), "world", world.getName()));
                messages.send(target, "teleport-received", Map.of("world", world.getName()));
            });
        });
    }
}
