package studio.vack.vworld.command.sub;

import org.bukkit.Difficulty;
import org.bukkit.command.CommandSender;
import studio.vack.vworld.VWorldPlugin;
import studio.vack.vworld.command.BaseCommand;
import studio.vack.vworld.messages.MessageService;
import studio.vack.vworld.world.WorldManager;

import java.util.Locale;
import java.util.Map;

/** {@code /vworld world <world> difficulty <peaceful|easy|normal|hard>} */
public final class DifficultyCommand extends BaseCommand {

    public DifficultyCommand(VWorldPlugin plugin, WorldManager worlds, MessageService messages) {
        super(plugin, worlds, messages);
    }

    @Override
    public String name() {
        return "difficulty";
    }

    @Override
    public String permission() {
        return "vworld.manage";
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (args.length != 3) {
            usage(sender, "/vworld world <world> difficulty <peaceful|easy|normal|hard>");
            return;
        }
        Difficulty difficulty;
        try {
            difficulty = Difficulty.valueOf(args[2].toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            send(sender, "difficulty-invalid");
            return;
        }
        scheduleWorld(sender, args[1], world -> {
            world.setDifficulty(difficulty);
            send(sender, "difficulty-updated", Map.of(
                    "world", world.getName(), "difficulty", difficulty.name()));
        });
    }
}
