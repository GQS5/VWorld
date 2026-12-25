package studio.vack.vworld.world;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class WorldTransitGuardTest {

    private final AtomicLong now = new AtomicLong();
    private final WorldTransitGuard guard = new WorldTransitGuard(now::get);

    private WorldOperationException.Code refusal(String world) {
        return assertThrows(WorldOperationException.class, () -> guard.beginUnload(world)).code();
    }

    @Test
    void nobodyMaySetOffForAWorldThatIsBeingUnloaded() {
        guard.beginUnload("Arena");
        assertNull(guard.beginArrival("arena"), "world names are case-insensitive");
        assertNotNull(guard.beginArrival("lobby"));
        guard.endUnload("ARENA");
        assertNotNull(guard.beginArrival("arena"));
    }

    @Test
    void unloadWaitsForEveryPlayerOnTheWay() {
        WorldTransitGuard.Arrival first = guard.beginArrival("arena");
        WorldTransitGuard.Arrival second = guard.beginArrival("arena");
        guard.endArrival(first);
        guard.endArrival(first);
        assertEquals(WorldOperationException.Code.WORLD_HAS_PLAYERS, refusal("arena"));
        guard.endArrival(second);
        assertDoesNotThrow(() -> guard.beginUnload("arena"));
    }

    @Test
    void aWorldIsUnloadedOnlyOnceAtATime() {
        guard.beginUnload("arena");
        assertEquals(WorldOperationException.Code.WORLD_BUSY, refusal("Arena"));
    }

    @Test
    void aTeleportThatNeverReportsBackExpires() {
        guard.beginArrival("arena");
        now.set(WorldTransitGuard.ARRIVAL_TIMEOUT_MILLIS - 1);
        assertEquals(WorldOperationException.Code.WORLD_HAS_PLAYERS, refusal("arena"));
        now.set(WorldTransitGuard.ARRIVAL_TIMEOUT_MILLIS);
        assertDoesNotThrow(() -> guard.beginUnload("arena"));
    }
}
