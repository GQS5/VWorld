package studio.vack.vworld.portal;

import io.papermc.paper.event.entity.EntityInsideBlockEvent;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.type.EndPortalFrame;
import org.bukkit.entity.EnderPearl;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import studio.vack.vworld.VWorldPlugin;
import studio.vack.vworld.messages.MessageService;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Optional access gate for the End and the Nether.
 *
 * <p>The gate blocks <em>entry</em> only. Travel back out of a closed dimension
 * is always allowed so that closing a world can never trap a player inside it.
 * The End portal may still be lit while closed; it simply cannot teleport
 * anyone until the operator runs {@code /vworld portal end open}, which takes
 * effect immediately because every event reads the live configuration.</p>
 *
 * <p>On Folia these events are delivered on the region that owns the player, so
 * messages are sent directly instead of being rescheduled. Paper delivers them
 * on its main thread.</p>
 */
public final class PortalGate implements Listener {

    public static final String BYPASS_PERMISSION = "vworld.portal.bypass";
    public static final String BLOCK_END_KEY = "settings.block-end-portals";
    public static final String BLOCK_NETHER_KEY = "settings.block-nether-portals";

    private static final long NOTICE_INTERVAL_MILLIS = 3_000L;

    private final VWorldPlugin plugin;
    private final MessageService messages;
    private final Map<UUID, Long> lastNotice = new ConcurrentHashMap<>();

    public PortalGate(VWorldPlugin plugin, MessageService messages) {
        this.plugin = plugin;
        this.messages = messages;
    }

    /**
     * Stops travel at the portal block itself. This is the check that matters:
     * Folia never fires {@link PlayerPortalEvent}, and a player riding through a
     * portal only shows up there as the vehicle. The event also fires for many
     * other blocks, so anything that is not a portal leaves at once.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInsidePortalBlock(EntityInsideBlockEvent event) {
        if (!plugin.isEndPortalBlocked() && !plugin.isNetherPortalBlocked()) {
            return;
        }
        TeleportCause cause = portalCause(event.getBlock().getType());
        if (cause == null) {
            return;
        }
        String key = blockMessageKey(cause, event.getBlock().getWorld().getEnvironment(),
                plugin.isEndPortalBlocked(), plugin.isNetherPortalBlocked());
        if (key == null) {
            return;
        }
        List<Player> travellers = new ArrayList<>();
        collectPlayers(event.getEntity(), travellers);
        travellers.removeIf(player -> player.hasPermission(BYPASS_PERMISSION));
        if (travellers.isEmpty()) {
            return;
        }
        event.setCancelled(true);
        travellers.forEach(player -> notifyBlocked(player, key));
    }

    /** The portal a block belongs to, or {@code null} for any other block. */
    static TeleportCause portalCause(Material block) {
        return switch (block) {
            case NETHER_PORTAL -> TeleportCause.NETHER_PORTAL;
            case END_PORTAL -> TeleportCause.END_PORTAL;
            default -> null;
        };
    }

    private static void collectPlayers(Entity entity, List<Player> players) {
        if (entity instanceof Player player) {
            players.add(player);
        }
        // A pearl that changes dimension pulls its thrower after it.
        if (entity instanceof EnderPearl pearl && pearl.getShooter() instanceof Player thrower) {
            players.add(thrower);
        }
        for (Entity passenger : entity.getPassengers()) {
            collectPlayers(passenger, players);
        }
    }

    /** The block event repeats every tick while a player stands in the portal. */
    private void notifyBlocked(Player player, String key) {
        long now = System.currentTimeMillis();
        Long last = lastNotice.get(player.getUniqueId());
        if (last != null && now - last < NOTICE_INTERVAL_MILLIS) {
            return;
        }
        lastNotice.put(player.getUniqueId(), now);
        messages.sendDirect(player, key);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        lastNotice.remove(event.getPlayer().getUniqueId());
    }

    /** Backstop on Paper for portal travel that did not start in a portal block. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPortal(PlayerPortalEvent event) {
        Player player = event.getPlayer();
        if (player.hasPermission(BYPASS_PERMISSION)) {
            return;
        }
        World from = event.getFrom().getWorld();
        String key = blockMessageKey(
                event.getCause(),
                from == null ? null : from.getEnvironment(),
                plugin.isEndPortalBlocked(),
                plugin.isNetherPortalBlocked());
        if (key == null) {
            return;
        }
        event.setCancelled(true);
        notifyBlocked(player, key);
    }

    /**
     * Warns a player who inserts an eye while the End is closed. The insertion
     * itself is deliberately allowed: keeping the frame complete means the
     * portal works the instant the operator reopens the End, without asking
     * players to rebuild it or restarting the server.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEyeInsert(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Block block = event.getClickedBlock();
        if (block == null || block.getType() != Material.END_PORTAL_FRAME) {
            return;
        }
        if (!plugin.isEndPortalBlocked()) {
            return;
        }
        Player player = event.getPlayer();
        if (player.hasPermission(BYPASS_PERMISSION)) {
            return;
        }
        ItemStack item = event.getItem();
        if (item == null || item.getType() != Material.ENDER_EYE) {
            return;
        }
        if (block.getBlockData() instanceof EndPortalFrame frame && frame.hasEye()) {
            return;
        }
        messages.sendDirect(player, "portal-end-frame-closed");
    }

    /**
     * Returns the message key for a blocked portal, or {@code null} when the
     * travel must be allowed. Pure so the entry/exit rules can be unit-tested
     * without a server.
     */
    static String blockMessageKey(TeleportCause cause,
                                  World.Environment from,
                                  boolean blockEnd,
                                  boolean blockNether) {
        if (cause == TeleportCause.END_PORTAL && blockEnd && from != World.Environment.THE_END) {
            return "portal-blocked-end";
        }
        if (cause == TeleportCause.NETHER_PORTAL && blockNether && from != World.Environment.NETHER) {
            return "portal-blocked-nether";
        }
        return null;
    }
}
