package studio.vack.vworld.command;

import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import studio.vack.vworld.VWorldPlugin;
import studio.vack.vworld.messages.MessageService;
import studio.vack.vworld.world.WorldManager;

import java.util.Map;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;

/**
 * Shared plumbing for subcommands: messaging, error reporting and the
 * Paper/Folia scheduler split.
 *
 * <p>Time, GameRules, difficulty and presets are server-wide state and must run
 * on the global region thread on Folia. Spawn operations touch a single world
 * region. Paper executes both on its main thread.</p>
 */
public abstract class BaseCommand implements SubCommand {

    protected final VWorldPlugin plugin;
    protected final WorldManager worlds;
    protected final MessageService messages;

    protected BaseCommand(VWorldPlugin plugin, WorldManager worlds, MessageService messages) {
        this.plugin = plugin;
        this.worlds = worlds;
        this.messages = messages;
    }

    protected void send(CommandSender sender, String key) {
        messages.send(sender, key);
    }

    protected void send(CommandSender sender, String key, Map<String, ?> placeholders) {
        messages.send(sender, key, placeholders);
    }

    protected void usage(CommandSender sender, String usage) {
        messages.send(sender, "usage", Map.of("usage", usage));
    }

    /** Sends the standard no-permission message and returns {@code false} when denied. */
    protected boolean require(CommandSender sender, String permission) {
        if (permission == null || sender.hasPermission(permission)) {
            return true;
        }
        send(sender, "no-permission");
        return false;
    }

    protected void scheduleGlobal(CommandSender sender, Runnable operation) {
        Bukkit.getGlobalRegionScheduler().run(plugin, task -> {
            try {
                operation.run();
            } catch (Throwable throwable) {
                plugin.getLogger().log(java.util.logging.Level.SEVERE, "Command execution failed.", throwable);
                send(sender, "generic-error");
            }
        });
    }

    protected void scheduleWorld(CommandSender sender, String worldName, Consumer<World> operation) {
        Bukkit.getGlobalRegionScheduler().run(plugin, task -> {
            World world = worlds.getLoadedWorld(worldName);
            if (world == null) {
                send(sender, "world-not-found", Map.of("world", worldName));
                return;
            }
            guardedRun(sender, world, () -> operation.accept(world));
        });
    }

    protected void scheduleRegionWorld(CommandSender sender, String worldName, Consumer<World> operation) {
        Bukkit.getGlobalRegionScheduler().run(plugin, task -> {
            World world = worlds.getLoadedWorld(worldName);
            if (world == null) {
                send(sender, "world-not-found", Map.of("world", worldName));
                return;
            }
            scheduleOnWorld(sender, world, () -> operation.accept(world));
        });
    }

    protected void scheduleOnWorld(CommandSender sender, World world, Runnable operation) {
        Bukkit.getRegionScheduler().run(plugin, world, 0, 0,
                task -> guardedRun(sender, world, operation));
    }

    protected void guardedRun(CommandSender sender, World world, Runnable operation) {
        try {
            operation.run();
        } catch (Throwable throwable) {
            plugin.getLogger().log(java.util.logging.Level.SEVERE,
                    "World command failed for '" + world.getName() + "'.", throwable);
            send(sender, "generic-error");
        }
    }

    protected Throwable rootCause(Throwable throwable) {
        Throwable current = throwable;
        while ((current instanceof CompletionException || current instanceof ExecutionException)
                && current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }
}
