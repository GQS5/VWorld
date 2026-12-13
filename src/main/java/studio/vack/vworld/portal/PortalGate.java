package studio.vack.vworld.portal;

import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.type.EndPortalFrame;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import studio.vack.vworld.VWorldPlugin;
import studio.vack.vworld.messages.MessageService;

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

    private final VWorldPlugin plugin;
    private final MessageService messages;

    public PortalGate(VWorldPlugin plugin, MessageService messages) {
        this.plugin = plugin;
        this.messages = messages;
    }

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
                plugin.getConfig().getBoolean(BLOCK_END_KEY, false),
                plugin.getConfig().getBoolean(BLOCK_NETHER_KEY, false));
        if (key == null) {
            return;
        }
        event.setCancelled(true);
        messages.sendDirect(player, key);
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
        if (!plugin.getConfig().getBoolean(BLOCK_END_KEY, false)) {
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
