package studio.vack.vworld.command.sub;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import studio.vack.vworld.VWorldPlugin;
import studio.vack.vworld.command.BaseCommand;
import studio.vack.vworld.messages.MessageService;
import studio.vack.vworld.world.WorldManager;
import studio.vack.vworld.world.WorldOperationException;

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
        String targetName = args.length == 3 ? args[2] : null;
        if (targetName != null && !sender.hasPermission("vworld.teleport.others")) {
            send(sender, "teleport-others-denied");
            return;
        }
        Player selfPlayer = sender instanceof Player player ? player : null;
        if (targetName == null && selfPlayer == null) {
            send(sender, "player-only");
            return;
        }
        Bukkit.getGlobalRegionScheduler().run(plugin, task -> {
            Player target = targetName == null ? selfPlayer : Bukkit.getPlayerExact(targetName);
            if (target == null) {
                send(sender, "teleport-player-not-found", Map.of("player", targetName));
                return;
            }
            worlds.teleportToSpawn(target, worldName).whenComplete((moved, error) ->
                    report(sender, target, worldName, moved, rootCause(error)));
        });
    }

    private void report(CommandSender sender, Player target, String worldName, Boolean moved, Throwable error) {
        if (error instanceof WorldOperationException operation) {
            switch (operation.code()) {
                case NOT_LOADED -> send(sender, worlds.isManaged(worldName)
                        ? "teleport-world-not-loaded" : "world-not-found", Map.of("world", worldName));
                case WORLD_BUSY -> send(sender, "world-busy", Map.of("world", worldName));
                default -> send(sender, "teleport-failed", Map.of("world", worldName));
            }
            return;
        }
        if (error != null || !Boolean.TRUE.equals(moved)) {
            if (error != null) {
                plugin.getLogger().log(Level.WARNING,
                        "Could not teleport " + target.getName() + " to '" + worldName + "'.", error);
            }
            send(sender, "teleport-failed", Map.of("world", worldName));
            return;
        }
        if (sender instanceof Player player && player.getUniqueId().equals(target.getUniqueId())) {
            send(sender, "teleport-success", Map.of("world", worldName));
            return;
        }
        send(sender, "teleport-other-success", Map.of("player", target.getName(), "world", worldName));
        messages.send(target, "teleport-received", Map.of("world", worldName));
    }
}
