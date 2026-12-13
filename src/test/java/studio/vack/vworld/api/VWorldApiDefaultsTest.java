package studio.vack.vworld.api;

import org.bukkit.World;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.concurrent.CompletionException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VWorldApiDefaultsTest {

    /** Minimal legacy implementation: only the original 1.0.0 abstract methods. */
    private static final VWorldApi LEGACY = new VWorldApi() {
        @Override
        public String getVersion() {
            return "legacy";
        }

        @Override
        public Set<String> getManagedWorldNames() {
            return Set.of();
        }

        @Override
        public boolean isManaged(String worldName) {
            return false;
        }

        @Override
        public java.util.concurrent.CompletableFuture<World> createWorld(String worldName, WorldKind kind) {
            return java.util.concurrent.CompletableFuture.completedFuture(null);
        }

        @Override
        public java.util.concurrent.CompletableFuture<World> createVoidWorld(String worldName) {
            return createWorld(worldName, WorldKind.VOID);
        }

        @Override
        public java.util.concurrent.CompletableFuture<World> createNormalWorld(String worldName) {
            return createWorld(worldName, WorldKind.NORMAL);
        }
    };

    @Test
    void newMethodsHaveSafeDefaultsForLegacyImplementations() {
        assertEquals("legacy", LEGACY.getVersion());
        assertTrue(LEGACY.getLoadedWorldNames().isEmpty());
        assertFalse(LEGACY.isLoaded("anything"));
        assertTrue(LEGACY.getWorldInfo("anything").isEmpty());
        assertFalse(LEGACY.isFolia());
        assertFalse(LEGACY.isFoliaBridgeEnabled());
        assertTrue(LEGACY.isLifecycleSupported(), "non-Folia defaults assume lifecycle support");
        assertFalse(LEGACY.isEndBlocked());
        assertFalse(LEGACY.isNetherBlocked());
        assertTrue(LEGACY.getTrashEntries().isEmpty());
        assertFalse(LEGACY.reload());
    }

    @Test
    void newLifecycleMethodsFailClosedByDefault() {
        CompletionException loadFailure = assertThrows(CompletionException.class,
                () -> LEGACY.loadWorld("x").join());
        assertTrue(loadFailure.getCause() instanceof UnsupportedOperationException);
        assertThrows(UnsupportedOperationException.class, () -> LEGACY.setEndBlocked(true));
        assertThrows(UnsupportedOperationException.class, () -> LEGACY.restoreTrashEntry("x"));
    }

    @Test
    void worldInfoCarriesSnapshotFields() {
        WorldInfo info = new WorldInfo("spawn", WorldKind.VOID, World.Environment.NORMAL,
                true, true, false, null, null);
        assertEquals("spawn", info.name());
        assertEquals(WorldKind.VOID, info.kind());
        assertTrue(info.loaded());
        assertTrue(info.managed());
        assertFalse(info.autoLoad());
        assertNull(info.spawn());
        assertNull(info.difficulty());
    }
}
