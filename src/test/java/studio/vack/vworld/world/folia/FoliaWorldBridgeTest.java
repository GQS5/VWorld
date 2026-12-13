package studio.vack.vworld.world.folia;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FoliaWorldBridgeTest {

    @Test
    void isUnsupportedOutsideFolia26_1_2() {
        // Unit tests run without a Minecraft server, so detection must fail closed.
        assertFalse(FoliaWorldBridge.isSupported());
    }

    @Test
    void supportsOnlyVerified26Versions() {
        assertTrue(FoliaWorldBridge.supportsVersion("26.1.2"));
        assertTrue(FoliaWorldBridge.supportsVersion("26.2"));
        assertTrue(FoliaWorldBridge.supportsVersion("26.3"));
        assertFalse(FoliaWorldBridge.supportsVersion("1.21.11"));
        assertFalse(FoliaWorldBridge.supportsVersion("26.4"));
        assertFalse(FoliaWorldBridge.supportsVersion(null));
    }

    @Test
    void dimensionPathNamesAreLowercaseIdentifiers() {
        assertEquals("my-world_1", FoliaWorldBridge.dimensionPathName("My-World_1"));
        assertEquals("spawn", FoliaWorldBridge.dimensionPathName("spawn"));
        assertNull(FoliaWorldBridge.dimensionPathName("bad/name"));
        assertNull(FoliaWorldBridge.dimensionPathName("bad name"));
        assertNull(FoliaWorldBridge.dimensionPathName(null));
    }
}
