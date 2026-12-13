package studio.vack.vworld.command.sub;

import org.bukkit.command.CommandSender;
import studio.vack.vworld.VWorldPlugin;
import studio.vack.vworld.command.BaseCommand;
import studio.vack.vworld.messages.MessageService;
import studio.vack.vworld.world.WorldManager;

/** {@code /vworld reload} */
public final class ReloadCommand extends BaseCommand {

    public ReloadCommand(VWorldPlugin plugin, WorldManager worlds, MessageService messages) {
        super(plugin, worlds, messages);
    }

    @Override
    public String name() {
        return "reload";
    }

    @Override
    public String permission() {
        return "vworld.danger";
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        scheduleGlobal(sender, () -> {
            if (plugin.reloadVWorld()) {
                send(sender, "config-reloaded");
            } else {
                send(sender, "reload-failed");
            }
        });
    }
}
