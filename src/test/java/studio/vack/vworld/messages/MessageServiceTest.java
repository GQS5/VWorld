package studio.vack.vworld.messages;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MessageServiceTest {

    @Test
    void translatesColoursAfterPlaceholderSubstitution() {
        assertEquals("\u00A7aYes", MessageService.render("{loaded}", Map.of("loaded", "&aYes")));
    }

    @Test
    void translatesColoursAlreadyPresentInTheMessageBody() {
        assertEquals("\u00A77Loaded: \u00A7aYes",
                MessageService.render("&7Loaded: {loaded}", Map.of("loaded", "&aYes")));
    }

    @Test
    void stripsSectionSignsFromPlaceholderValues() {
        assertEquals("safe", MessageService.render("{value}", Map.of("value", "\u00A7csafe")));
    }

    @Test
    void leavesUnknownPlaceholdersUntouched() {
        assertEquals("{unknown}", MessageService.render("{unknown}", Map.of("world", "spawn")));
    }

    @Test
    void bundledThemeRendersSeverityColours() throws Exception {
        org.bukkit.configuration.file.YamlConfiguration bundled;
        try (InputStream stream = Objects.requireNonNull(
                getClass().getResourceAsStream("/messages.yml"))) {
            bundled = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(
                    new InputStreamReader(stream, StandardCharsets.UTF_8));
        }
        assertTrue(bundled.getString("prefix").contains("&#"),
                "the prefix uses a hex gradient");
        assertTrue(rendered(bundled, "messages.world-created", "world", "spawn")
                .contains("\u00A7x"), "success messages use hex colours");
        assertTrue(rendered(bundled, "messages.world-not-found", "world", "spawn")
                .contains("\u00A7x"), "errors use hex colours");
        assertTrue(rendered(bundled, "messages.teleport-world-not-loaded", "world", "spawn")
                .contains("\u00A7x"), "warnings use hex colours");
    }

    private static String rendered(org.bukkit.configuration.file.YamlConfiguration bundled,
                                   String key, String placeholder, String value) {
        String body = bundled.getString(key);
        return MessageService.render(bundled.getString("prefix") + body, Map.of(placeholder, value));
    }
}
