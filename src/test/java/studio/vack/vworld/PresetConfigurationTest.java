package studio.vack.vworld;

import org.bukkit.Difficulty;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class PresetConfigurationTest {

    @Test
    void bundledPresetsHaveValidStructureAndTypedValues() throws Exception {
        try (InputStream stream = getClass().getClassLoader().getResourceAsStream("presets.yml")) {
            assertNotNull(stream, "presets.yml must be packaged in the plugin JAR");
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(
                    new InputStreamReader(stream, StandardCharsets.UTF_8));

            ConfigurationSection presets = yaml.getConfigurationSection("presets");
            assertNotNull(presets, "presets root section is required");
            assertTrue(presets.getKeys(false).containsAll(
                    java.util.Set.of("smp", "spawn", "creative", "resource")));

            for (String presetName : presets.getKeys(false)) {
                ConfigurationSection preset = presets.getConfigurationSection(presetName);
                assertNotNull(preset, "preset must be a section: " + presetName);

                String difficulty = preset.getString("difficulty");
                assertNotNull(difficulty, "difficulty is required for " + presetName);
                assertDoesNotThrow(() -> Difficulty.valueOf(difficulty.toUpperCase(java.util.Locale.ROOT)));

                ConfigurationSection rules = preset.getConfigurationSection("gamerules");
                assertNotNull(rules, "gamerules section is required for " + presetName);
                for (String ruleKey : rules.getKeys(false)) {
                    assertTrue(ruleKey.startsWith("minecraft:"),
                            "GameRule key must use the canonical Minecraft namespace: " + ruleKey);
                    Object value = rules.get(ruleKey);
                    assertTrue(value instanceof Boolean || value instanceof Integer,
                            "GameRule values must be Boolean or Integer: " + presetName + "/" + ruleKey);
                }
            }
        }
    }
}
