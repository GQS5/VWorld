package studio.vack.vworld.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigMigrationsTest {

    private static final String OLD_CONFIG = String.join("\n",
            "# VWorld settings",
            "settings:",
            "  protect-primary-world: true",
            "  void-spawn-y: 80",
            "  block-end-portals: false",
            "");

    @Test
    void insertsThePlatformBlockUnderSettings() {
        String updated = ConfigMigrations.apply(OLD_CONFIG);

        assertTrue(updated.contains("  void-platform:\n    enabled: true\n    block: BEDROCK\n    y: 59\n    radius: 1"));
        assertTrue(updated.contains("  protect-primary-world: true"));
        assertTrue(updated.indexOf("void-platform:") < updated.indexOf("protect-primary-world"));
        assertTrue(updated.endsWith("\n"));
    }

    @Test
    void isIdempotent() {
        String once = ConfigMigrations.apply(OLD_CONFIG);
        assertEquals(once, ConfigMigrations.apply(once));
    }

    @Test
    void keepsWindowsLineEndings() {
        String updated = ConfigMigrations.apply(OLD_CONFIG.replace("\n", "\r\n"));

        assertTrue(updated.contains("\r\n  void-platform:\r\n"));
        assertFalse(updated.replace("\r\n", "").contains("\n"));
        assertTrue(updated.endsWith("\r\n"));
    }

    @Test
    void createsASettingsSectionWhenMissing() {
        String updated = ConfigMigrations.apply("# empty\n");

        assertTrue(updated.contains("settings:\n  # Starter platform"));
        assertTrue(updated.contains("  void-platform:\n"));
    }

    @Test
    void removesTheDeprecatedFoliaBridgeToggleAndItsComments() {
        String raw = String.join("\n",
                "settings:",
                "  # EXPERIMENTAL: allow VWorld to create worlds on Folia.",
                "  # Set it to false to keep lifecycle disabled.",
                "  experimental-folia-bridge: false",
                "  # Keep this unrelated comment.",
                "  protect-primary-world: true",
                "  void-platform:",
                "    enabled: true",
                "");

        String updated = ConfigMigrations.apply(raw);

        assertFalse(updated.contains("experimental-folia-bridge"));
        assertFalse(updated.contains("EXPERIMENTAL"));
        assertTrue(updated.contains("  # Keep this unrelated comment."));
        assertTrue(updated.contains("  protect-primary-world: true"));
    }
}
