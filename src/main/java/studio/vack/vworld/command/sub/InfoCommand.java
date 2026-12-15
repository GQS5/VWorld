package studio.vack.vworld.command.sub;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import studio.vack.vworld.VWorldPlugin;
import studio.vack.vworld.command.BaseCommand;
import studio.vack.vworld.messages.MessageService;
import studio.vack.vworld.world.WorldManager;
import studio.vack.vworld.world.WorldRecord;

import java.util.HashMap;
import java.util.Map;

/** {@code /vworld world <world> info} */
public final class InfoCommand extends BaseCommand {

    public InfoCommand(VWorldPlugin plugin, WorldManager worlds, MessageService messages) {
        super(plugin, worlds, messages);
    }

    @Override
    public String name() {
        return "info";
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (args.length != 2) {
            usage(sender, "/vworld world <world> info");
            return;
        }
        String name = args[1];
        scheduleGlobal(sender, () -> {
            World world = worlds.getLoadedWorld(name);
            WorldRecord record = worlds.getRecord(name).orElse(null);
            if (world == null && record == null) {
                send(sender, "world-not-found", Map.of("world", name));
                return;
            }
            if (world == null) {
                Map<String, Object> values = new HashMap<>();
                values.put("world", record.name());
                values.put("type", record.kind().name());
                values.put("environment", record.environment().name());
                values.put("loaded", messages.get("status-no"));
                values.put("difficulty", messages.get("status-unavailable"));
                values.put("x", messages.get("status-none"));
                values.put("y", messages.get("status-none"));
                values.put("z", messages.get("status-none"));
                send(sender, "world-info", values);
                return;
            }
            String type = record == null ? messages.get("status-external") : record.kind().name();
            Location spawn = world.getSpawnLocation();
            Map<String, Object> values = new HashMap<>();
            values.put("world", world.getName());
            values.put("type", type);
            values.put("environment", world.getEnvironment().name());
            values.put("loaded", messages.get("status-yes"));
            values.put("difficulty", world.getDifficulty().name());
            values.put("x", spawn.getBlockX());
            values.put("y", spawn.getBlockY());
            values.put("z", spawn.getBlockZ());
            send(sender, "world-info", values);
        });
    }
}
