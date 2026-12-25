package studio.vack.vworld.portal;

import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class PortalGateTest {

    @Test
    void blocksEntryToClosedEndButAllowsReturning() {
        assertEquals("portal-blocked-end", PortalGate.blockMessageKey(
                TeleportCause.END_PORTAL, World.Environment.NORMAL, true, false));
        assertEquals("portal-blocked-end", PortalGate.blockMessageKey(
                TeleportCause.END_PORTAL, World.Environment.NETHER, true, false));
        assertNull(PortalGate.blockMessageKey(
                TeleportCause.END_PORTAL, World.Environment.THE_END, true, false),
                "a player already in the End must be able to leave");
    }

    @Test
    void blocksEntryToClosedNetherButAllowsReturning() {
        assertEquals("portal-blocked-nether", PortalGate.blockMessageKey(
                TeleportCause.NETHER_PORTAL, World.Environment.NORMAL, false, true));
        assertNull(PortalGate.blockMessageKey(
                TeleportCause.NETHER_PORTAL, World.Environment.NETHER, false, true),
                "a player already in the Nether must be able to leave");
    }

    @Test
    void openGateAllowsEverything() {
        assertNull(PortalGate.blockMessageKey(
                TeleportCause.END_PORTAL, World.Environment.NORMAL, false, false));
        assertNull(PortalGate.blockMessageKey(
                TeleportCause.NETHER_PORTAL, World.Environment.NORMAL, false, false));
    }

    @Test
    void endGatewayIsNotEntryAndStaysAvailable() {
        assertNull(PortalGate.blockMessageKey(
                TeleportCause.END_GATEWAY, World.Environment.THE_END, true, true));
    }

    @Test
    void unknownSourceIsTreatedAsEntry() {
        assertEquals("portal-blocked-end", PortalGate.blockMessageKey(
                TeleportCause.END_PORTAL, null, true, false));
    }

    @Test
    void onlyPortalBlocksAreGated() {
        assertEquals(TeleportCause.NETHER_PORTAL, PortalGate.portalCause(Material.NETHER_PORTAL));
        assertEquals(TeleportCause.END_PORTAL, PortalGate.portalCause(Material.END_PORTAL));
        assertNull(PortalGate.portalCause(Material.END_GATEWAY));
        assertNull(PortalGate.portalCause(Material.COBWEB));
    }

    @Test
    void unrelatedTeleportsAreNeverBlocked() {
        assertNull(PortalGate.blockMessageKey(
                TeleportCause.PLUGIN, World.Environment.NORMAL, true, true));
        assertNull(PortalGate.blockMessageKey(
                TeleportCause.COMMAND, World.Environment.NORMAL, true, true));
    }
}
