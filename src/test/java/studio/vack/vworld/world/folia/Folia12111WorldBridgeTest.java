package studio.vack.vworld.world.folia;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Folia12111WorldBridgeTest {

    @Test
    void isUnsupportedOutsideFolia1_21_11() {
        // Unit tests run without a Minecraft server, so detection must fail closed.
        assertFalse(Folia12111WorldBridge.isSupported());
        assertFalse(FoliaWorldBridge.isSupported());
    }

    @Test
    void supportsOnlyVerified121Versions() {
        assertTrue(Folia12111WorldBridge.supportsVersion("1.21.4"));
        assertTrue(Folia12111WorldBridge.supportsVersion("1.21.5"));
        assertTrue(Folia12111WorldBridge.supportsVersion("1.21.6"));
        assertTrue(Folia12111WorldBridge.supportsVersion("1.21.8"));
        assertTrue(Folia12111WorldBridge.supportsVersion("1.21.11"));
        assertFalse(Folia12111WorldBridge.supportsVersion("1.21.1"));
        assertFalse(Folia12111WorldBridge.supportsVersion("26.1.2"));
        assertFalse(Folia12111WorldBridge.supportsVersion(null));
    }
}
