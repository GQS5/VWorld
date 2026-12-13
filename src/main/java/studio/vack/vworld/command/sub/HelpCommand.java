package studio.vack.vworld.command.sub;

import org.bukkit.command.CommandSender;
import studio.vack.vworld.VWorldPlugin;
import studio.vack.vworld.command.BaseCommand;
import studio.vack.vworld.messages.MessageService;
import studio.vack.vworld.world.WorldManager;

import java.util.List;
import java.util.Map;

/** {@code /vworld help} */
public final class HelpCommand extends BaseCommand {

    public HelpCommand(VWorldPlugin plugin, WorldManager worlds, MessageService messages) {
        super(plugin, worlds, messages);
    }

    @Override
    public String name() {
        return "help";
    }

    @Override
    public String permission() {
        return null;
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        sendHelp(sender);
    }

    public void sendHelp(CommandSender sender) {
        List<String> lines = messages.getStringList("help");
        if (lines.isEmpty()) {
            messages.sendText(sender, "&dVWorld &7- use &b/vworld help&7.");
            return;
        }
        messages.sendLines(sender, "help", lines, Map.of());
    }
}
