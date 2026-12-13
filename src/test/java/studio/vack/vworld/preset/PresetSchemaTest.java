package studio.vack.vworld.preset;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PresetSchemaTest {

    @Test
    void missingStampMeansCurrentVersion() {
        YamlConfiguration presets = new YamlConfiguration();
        presets.set("presets.smp.description", "test");

        assertEquals(PresetSchema.CURRENT_VERSION, PresetSchema.readVersion(presets));
        assertTrue(PresetSchema.supports(presets), "legacy files without a stamp stay usable");
    }

    @Test
    void newerVersionIsRejected() {
        YamlConfiguration presets = new YamlConfiguration();
        presets.set(PresetSchema.VERSION_KEY, PresetSchema.CURRENT_VERSION + 1);

        assertEquals(PresetSchema.CURRENT_VERSION + 1, PresetSchema.readVersion(presets));
        assertFalse(PresetSchema.supports(presets));
    }

    @Test
    void nonNumericStampIsRejected() {
        YamlConfiguration presets = new YamlConfiguration();
        presets.set(PresetSchema.VERSION_KEY, "two");

        assertThrows(IllegalArgumentException.class, () -> PresetSchema.readVersion(presets));
    }

    @Test
    void zeroVersionIsRejected() {
        YamlConfiguration presets = new YamlConfiguration();
        presets.set(PresetSchema.VERSION_KEY, 0);

        assertThrows(IllegalArgumentException.class, () -> PresetSchema.readVersion(presets));
    }
}
