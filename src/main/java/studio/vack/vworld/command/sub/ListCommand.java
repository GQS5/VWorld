package studio.vack.vworld.command.sub;

import org.bukkit.command.CommandSender;
import studio.vack.vworld.VWorldPlugin;
import studio.vack.vworld.command.BaseCommand;
import studio.vack.vworld.messages.MessageService;
import studio.vack.vworld.world.WorldManager;
import studio.vack.vworld.world.WorldRecord;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** {@code /vworld list} */
public final class ListCommand extends BaseCommand {

    public ListCommand(VWorldPlugin plugin, WorldManager worlds, MessageService messages) {
        super(plugin, worlds, messages);
    }

    @Override
    public String name() {
        return "list";
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        scheduleGlobal(sender, () -> sendList(sender));
    }

    private void sendList(CommandSender sender) {
        Set<String> loadedNames = worlds.getLoadedWorldNames();
        List<WorldRecord> managed = new ArrayList<>(worlds.getRecords());
        managed.sort(Comparator.comparing(WorldRecord::name, String.CASE_INSENSITIVE_ORDER));

        Set<String> managedNames = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (WorldRecord record : managed) {
            managedNames.add(record.name());
        }
        Set<String> external = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (String loaded : loadedNames) {
            if (!managedNames.contains(loaded)) {
                external.add(loaded);
            }
        }

        int count = managed.size() + external.size();
        send(sender, "worlds-header", Map.of("count", count));
        if (count == 0) {
            send(sender, "worlds-empty");
            return;
        }
        for (WorldRecord record : managed) {
            send(sender, "world-entry", Map.of(
                    "world", record.name(),
                    "type", record.kind().name(),
                    "status", loadedNames.contains(record.name())
                            ? messages.get("status-loaded") : messages.get("status-unloaded")));
        }
        for (String name : external) {
            send(sender, "world-entry", Map.of(
                    "world", name,
                    "type", messages.get("status-external"),
                    "status", messages.get("status-loaded")));
        }
    }
}
