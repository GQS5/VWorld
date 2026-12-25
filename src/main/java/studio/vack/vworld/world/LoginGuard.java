package studio.vack.vworld.world;

import com.destroystokyo.paper.event.player.PlayerConnectionCloseEvent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;
import studio.vack.vworld.messages.MessageService;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Covers the players a world's player list does not show yet: the ones logging
 * in to it. The server picks the world early in the login, so closing it before
 * the join leaves the client on the loading screen for good.
 */
public final class LoginGuard implements Listener {

    /** Resource pack prompts can hold a login open for minutes. */
    private static final long LOGIN_TIMEOUT_MILLIS = 300_000L;
    private static final long MAX_WAIT_MILLIS = 15_000L;
    private static final long POLL_MILLIS = 50L;

    private final JavaPlugin plugin;
    private final WorldTransitGuard transit;
    private final MessageService messages;
    private final Map<UUID, Login> logins = new ConcurrentHashMap<>();

    /**
     * @param replaces the same player still had a connection when this login
     *                 started. The server closes that one first, and its close
     *                 event must not end this login.
     */
    private record Login(WorldTransitGuard.Arrival arrival, boolean replaces) {
    }

    LoginGuard(JavaPlugin plugin, WorldTransitGuard transit, MessageService messages) {
        this.plugin = plugin;
        this.transit = transit;
        this.messages = messages;
    }

    /** Runs on a login thread, which may read the player file and wait. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        if (event.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) {
            return;
        }
        UUID player = event.getUniqueId();
        String world = savedWorld(player);
        if (world == null) {
            return;
        }
        WorldTransitGuard.Arrival arrival = transit.beginArrival(world, LOGIN_TIMEOUT_MILLIS);
        long deadline = System.currentTimeMillis() + MAX_WAIT_MILLIS;
        // Once the running unload is done the server sends the player to the
        // primary world by itself.
        while (arrival == null && System.currentTimeMillis() < deadline) {
            try {
                Thread.sleep(POLL_MILLIS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
            arrival = transit.beginArrival(world, LOGIN_TIMEOUT_MILLIS);
        }
        if (arrival == null) {
            // Letting the player in now could put them into the closing world.
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                    messages.component("world-busy", Map.of("world", world)));
            return;
        }
        WorldTransitGuard.Arrival started = arrival;
        boolean online = Bukkit.getPlayer(player) != null;
        logins.compute(player, (ignored, previous) -> {
            if (previous != null) {
                transit.endArrival(previous.arrival());
            }
            return new Login(started, online || previous != null);
        });
    }

    private String savedWorld(UUID player) {
        try {
            Location location = Bukkit.getOfflinePlayer(player).getLocation();
            World world = location == null ? null : location.getWorld();
            return world == null ? null : world.getName();
        } catch (RuntimeException unreadable) {
            plugin.getLogger().log(Level.FINE, "Could not read the saved world of " + player + ".", unreadable);
            return null;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        finish(event.getPlayer().getUniqueId(), false);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onConnectionClose(PlayerConnectionCloseEvent event) {
        finish(event.getPlayerUniqueId(), true);
    }

    private void finish(UUID player, boolean closed) {
        logins.computeIfPresent(player, (ignored, login) -> {
            if (closed && login.replaces()) {
                return new Login(login.arrival(), false);
            }
            transit.endArrival(login.arrival());
            return null;
        });
    }
}
