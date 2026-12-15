package studio.vack.vworld.messages;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/** Guards the upgrade path operators rely on when new keys are added. */
class MessageDefaultsTest {

    @Test
    void missingKeysResolveFromBundledDefaults() {
        YamlConfiguration bundled = YamlConfiguration.loadConfiguration(new InputStreamReader(
                Objects.requireNonNull(getClass().getResourceAsStream("/messages.yml")),
                StandardCharsets.UTF_8));
        YamlConfiguration user = new YamlConfiguration();
        user.set("messages-version", 2);
        user.set("messages.no-permission", "custom");
        user.setDefaults(bundled);
        user.options().copyDefaults(true);

        assertNotNull(bundled.getString("messages.world-imported"));
        // Single-argument lookups consult attached defaults; this is the path
        // MessageService.send uses, so new keys render before the file is saved.
        assertEquals(bundled.getString("messages.world-imported"),
                user.getString("messages.world-imported"));
        assertNotNull(user.getString("messages.world-delete-not-unloaded"));
        // Status values are embedded into other messages by the commands.
        assertNotNull(user.getString("messages.status-loaded"));
        assertNotNull(user.getString("messages.status-unloaded"));
        assertNotNull(user.getString("messages.status-yes"));
        assertNotNull(user.getString("messages.status-no"));
        assertNotNull(user.getString("messages.status-unknown"));
    }
}
