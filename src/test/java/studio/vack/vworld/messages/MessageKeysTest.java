package studio.vack.vworld.messages;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MessageKeysTest {

    private static YamlConfiguration bundle(String name) {
        return YamlConfiguration.loadConfiguration(new InputStreamReader(
                Objects.requireNonNull(MessageKeysTest.class.getResourceAsStream(name)), StandardCharsets.UTF_8));
    }

    @Test
    void everyMessageTheCodeSendsIsBundled() throws IOException {
        YamlConfiguration bundled = bundle("/messages.yml");
        Pattern send = Pattern.compile("(?:send|sendDirect)\\((?:sender|target|player), \"([a-z-]+)\"");
        TreeSet<String> used = new TreeSet<>();
        List<Path> sources;
        try (var files = Files.walk(Path.of("src/main/java"))) {
            sources = files.filter(file -> file.toString().endsWith(".java")).toList();
        }
        for (Path source : sources) {
            Matcher matcher = send.matcher(Files.readString(source));
            while (matcher.find()) {
                used.add(matcher.group(1));
            }
        }
        assertTrue(used.size() > 40, "the pattern no longer finds the messages: " + used.size());
        used.removeIf(key -> bundled.isSet("messages." + key));
        assertEquals(new TreeSet<String>(), used, "messages missing from messages.yml");
    }

    @Test
    void versionNineUpdatesUntouchedTextAndKeepsEdits() {
        YamlConfiguration bundled = bundle("/messages.yml");
        YamlConfiguration untouched = bundle("/messages-v8.yml");
        assertTrue(MessageMigrations.migrate(untouched, bundled, 9));
        assertEquals(bundled.getStringList("messages.help"), untouched.getStringList("messages.help"));
        assertEquals(bundled.getString("messages.invalid-type"), untouched.getString("messages.invalid-type"));

        YamlConfiguration edited = bundle("/messages-v8.yml");
        edited.set("messages.invalid-type", "mine");
        edited.set("messages.help", List.of("&7my help"));
        MessageMigrations.migrate(edited, bundled, 9);
        assertEquals("mine", edited.getString("messages.invalid-type"));
        assertEquals("&7my help", edited.getStringList("messages.help").get(0));
    }
}
