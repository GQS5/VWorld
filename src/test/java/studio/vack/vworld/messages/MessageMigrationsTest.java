package studio.vack.vworld.messages;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MessageMigrationsTest {

    private static YamlConfiguration bundled() {
        YamlConfiguration bundled = new YamlConfiguration();
        bundled.set("messages.worlds-header", "&dWorlds &8(&f{count}&8):");
        bundled.set("messages.world-entry", "&8 - &b{world} &7| &f{type} &7| {status}");
        bundled.set("messages.world-exists-folder",
                "&eA world folder named &b{world} &ealready exists. Load it and use &b/vworld import {world} <void|normal>&e.");
        bundled.set("messages.new-key", "&aNew");
        bundled.set("messages.world-deleted",
                "&aWorld &b{world} &awas removed from VWorld and its folder was moved to &fplugins/VWorld/trash/{trash}&a. Restore it with &b/vworld trash restore {trash}&a, or purge it permanently with &b/vworld trash purge {trash} confirm&a.");
        bundled.set("messages.help", java.util.List.of(
                "&8&m----------------------------------------",
                "&d&lVWorld &8| &7World Management",
                "&b/vworld create <name> <void|normal> &8- &7Create a world",
                "&b/vworld preset apply <world> <preset>",
                "&b/vworld portal <end|nether|both|status> [open|close] &8- &7Control portal access",
                "&b/vworld trash list &8- &7List deleted worlds in trash",
                "&b/vworld trash restore <entry> &8- &7Restore a deleted world",
                "&b/vworld trash purge <entry> confirm &8- &7Permanently delete a trash entry",
                "&b/vworld reload &8- &7Reload VWorld configuration",
                "&8&m----------------------------------------"));
        return bundled;
    }

    @Test
    void addsNewHelpLineBeforeTrailingSeparator() {
        java.util.List<String> previous = new java.util.ArrayList<>(
                bundled().getStringList("messages.help"));
        previous.removeIf(line -> line.contains("/vworld portal"));

        YamlConfiguration user = new YamlConfiguration();
        user.set(MessageMigrations.VERSION_KEY, 3);
        user.set("messages.help", previous);

        assertTrue(MessageMigrations.migrate(user, bundled(), 4));

        java.util.List<String> help = user.getStringList("messages.help");
        assertEquals("&b/vworld portal <end|nether|both|status> [open|close] &8- &7Control portal access",
                help.get(help.size() - 2), "the new command line goes before the closing separator");
        assertEquals("&8&m----------------------------------------", help.get(help.size() - 1));
        assertEquals(1, help.stream().filter(line -> line.contains("/vworld portal")).count());
        assertEquals(4, user.getInt(MessageMigrations.VERSION_KEY));
    }

    @Test
    void neverDuplicatesAnExistingHelpLine() {
        YamlConfiguration user = new YamlConfiguration();
        user.set(MessageMigrations.VERSION_KEY, 3);
        user.set("messages.help", java.util.List.of(
                "&b/vworld portal <end|nether|both|status> [open|close] &8- &7Control portal access",
                "&8&m----------------------------------------"));

        assertTrue(MessageMigrations.migrate(user, bundled(), 4));

        java.util.List<String> help = user.getStringList("messages.help");
        assertEquals(1, help.stream()
                .filter(line -> line.contains("/vworld portal"))
                .count());
    }

    @Test
    void appendsMissingHelpLineWhenNoSeparatorExists() {
        YamlConfiguration user = new YamlConfiguration();
        user.set(MessageMigrations.VERSION_KEY, 3);
        user.set("messages.help", java.util.List.of(
                "&b/vworld create <name> <void|normal> &8- &7Create a world",
                "&b/vworld reload &8- &7Reload VWorld configuration"));

        assertTrue(MessageMigrations.migrate(user, bundled(), 4));

        java.util.List<String> help = user.getStringList("messages.help");
        assertTrue(help.stream().anyMatch(line -> line.contains("/vworld portal")),
                "missing command lines are appended when no separator exists");
    }

    @Test
    void addsTrashHelpLinesAndUpdatesDeletedMessageAtVersionFive() {
        java.util.List<String> previous = new java.util.ArrayList<>(
                bundled().getStringList("messages.help"));
        previous.removeIf(line -> line.contains("/vworld trash"));

        YamlConfiguration user = new YamlConfiguration();
        user.set(MessageMigrations.VERSION_KEY, 4);
        user.set("messages.help", previous);
        user.set("messages.world-deleted",
                "&aWorld &b{world} &awas removed from VWorld and its folder was moved to &fplugins/VWorld/trash/{trash}&a. Delete that folder when you are sure.");

        assertTrue(MessageMigrations.migrate(user, bundled(), 5));

        java.util.List<String> help = user.getStringList("messages.help");
        assertEquals(1, help.stream().filter(line -> line.contains("/vworld trash list")).count());
        assertEquals(1, help.stream().filter(line -> line.contains("/vworld trash restore")).count());
        assertEquals(1, help.stream().filter(line -> line.contains("/vworld trash purge")).count());
        assertEquals("&8&m----------------------------------------", help.get(help.size() - 1));
        assertEquals(bundled().getString("messages.world-deleted"), user.getString("messages.world-deleted"));
        assertEquals(5, user.getInt(MessageMigrations.VERSION_KEY));
    }

    @Test
    void replacesLegacyHeaderAndBulletEntry() {
        YamlConfiguration user = new YamlConfiguration();
        user.set("messages.worlds-header", "&dManaged worlds &8(&f{count}&8):");
        user.set("messages.world-entry", "&8 \u2022 &b{world} &7| &f{type} &7| {status}");

        assertTrue(MessageMigrations.migrate(user, bundled(), 2));

        assertEquals("&dWorlds &8(&f{count}&8):", user.getString("messages.worlds-header"));
        assertEquals("&8 - &b{world} &7| &f{type} &7| {status}",
                user.getString("messages.world-entry"));
        assertEquals(2, user.getInt("messages-version"));
    }

    @Test
    void replacesMojibakeBullet() {
        YamlConfiguration user = new YamlConfiguration();
        user.set("messages.world-entry", "&8 \u00E2\u20AC\u00A2 &b{world}");

        assertTrue(MessageMigrations.migrate(user, bundled(), 2));
        assertEquals("&8 - &b{world} &7| &f{type} &7| {status}",
                user.getString("messages.world-entry"));
    }

    @Test
    void keepsCustomMessagesIntact() {
        YamlConfiguration user = new YamlConfiguration();
        user.set("messages.worlds-header", "&dMy own world list &8(&f{count}&8):");
        user.set("messages.world-entry", "&8> &b{world} &7[{type}] {status}");

        // The version stamp is still written, but custom text must survive.
        assertTrue(MessageMigrations.migrate(user, bundled(), 2));

        assertEquals("&dMy own world list &8(&f{count}&8):",
                user.getString("messages.worlds-header"));
        assertEquals("&8> &b{world} &7[{type}] {status}", user.getString("messages.world-entry"));
        assertEquals(2, user.getInt(MessageMigrations.VERSION_KEY));
    }

    @Test
    void stampsVersionWithoutTouchingCustomText() {
        YamlConfiguration user = new YamlConfiguration();
        user.set(MessageMigrations.VERSION_KEY, 1);
        user.set("messages.worlds-header", "Custom");

        assertTrue(MessageMigrations.migrate(user, bundled(), 2));
        assertEquals(2, user.getInt(MessageMigrations.VERSION_KEY));
        assertEquals("Custom", user.getString("messages.worlds-header"));
    }

    @Test
    void doesNothingWhenAlreadyCurrent() {
        YamlConfiguration user = new YamlConfiguration();
        user.set(MessageMigrations.VERSION_KEY, 2);
        user.set("messages.worlds-header", "&dWorlds &8(&f{count}&8):");

        assertFalse(MessageMigrations.migrate(user, bundled(), 2));
    }

    @Test
    void upgradesLegacyFolderHintAtVersionThree() {
        YamlConfiguration user = new YamlConfiguration();
        user.set("messages.world-exists-folder",
                "&eA world folder named &b{world} &ealready exists. Use &b/vworld load {world} &eif it is a VWorld-managed world.");

        assertTrue(MessageMigrations.migrate(user, bundled(), 3));

        assertEquals(bundled().getString("messages.world-exists-folder"),
                user.getString("messages.world-exists-folder"));
        assertEquals(3, user.getInt(MessageMigrations.VERSION_KEY));
    }

    @Test
    void keepsCustomFolderHint() {
        YamlConfiguration user = new YamlConfiguration();
        user.set("messages.world-exists-folder", "&cMy own folder message.");

        assertTrue(MessageMigrations.migrate(user, bundled(), 3));

        assertEquals("&cMy own folder message.", user.getString("messages.world-exists-folder"));
    }

    @Test
    void adoptsTheVersionSevenWording() throws Exception {
        YamlConfiguration bundled = resource("/messages.yml");
        YamlConfiguration user = resource("/messages-v6.yml");
        user.set("messages.no-permission", "&cCustom permission text.");

        assertTrue(MessageMigrations.migrate(user, bundled, 7));

        assertEquals(7, user.getInt(MessageMigrations.VERSION_KEY));
        assertEquals(bundled.getStringList("messages.help"), user.getStringList("messages.help"),
                "the old command tree is replaced by the grouped layout");
        assertTrue(user.getStringList("messages.help").stream()
                .noneMatch(line -> line.contains("/vworld info <world>")));
        assertEquals(bundled.getString("messages.trash-entry"), user.getString("messages.trash-entry"),
                "the compact numbered trash list replaces the old line");
        assertEquals(bundled.getString("messages.world-deleted"), user.getString("messages.world-deleted"),
                "delete no longer asks for a manual unload");
        assertEquals("&cCustom permission text.", user.getString("messages.no-permission"),
                "custom wording survives the upgrade");
    }

    @Test
    void keepsCustomisedMessagesAtVersionSeven() throws Exception {
        YamlConfiguration bundled = resource("/messages.yml");
        YamlConfiguration user = resource("/messages-v6.yml");
        user.set("messages.trash-entry", "&7My own trash line");
        user.set("messages.help", java.util.List.of("&dMy own help"));

        MessageMigrations.migrate(user, bundled, 7);

        assertEquals("&7My own trash line", user.getString("messages.trash-entry"));
        // The help block always adopts the bundled tree: it documents commands
        // that no longer exist. MessageService backs the file up first.
        assertEquals(bundled.getStringList("messages.help"), user.getStringList("messages.help"));
    }

    @Test
    void adoptsVersionEightWording() throws Exception {
        YamlConfiguration bundled = resource("/messages.yml");
        YamlConfiguration user = resource("/messages-v7.yml");
        user.set("messages.no-permission", "&cCustom permission text.");

        assertTrue(MessageMigrations.migrate(user, bundled, 8));

        assertEquals(8, user.getInt(MessageMigrations.VERSION_KEY));
        assertEquals(bundled.getString("messages.invalid-name"), user.getString("messages.invalid-name"),
                "the polished world-name hint replaces the old default");
        assertEquals(bundled.getString("messages.world-delete-not-unloaded"),
                user.getString("messages.world-delete-not-unloaded"));
        assertEquals("&cCustom permission text.", user.getString("messages.no-permission"),
                "custom wording survives the polish upgrade");
    }

    @Test
    void keepsCustomisedMessagesAtVersionEight() throws Exception {
        YamlConfiguration bundled = resource("/messages.yml");
        YamlConfiguration user = resource("/messages-v7.yml");
        user.set("messages.invalid-name", "&7My own name hint");

        MessageMigrations.migrate(user, bundled, 8);

        assertEquals("&7My own name hint", user.getString("messages.invalid-name"));
    }

    private static YamlConfiguration resource(String path) throws Exception {
        try (InputStream stream = MessageMigrationsTest.class.getResourceAsStream(path)) {
            assertNotNull(stream, path);
            return YamlConfiguration.loadConfiguration(
                    new InputStreamReader(stream, StandardCharsets.UTF_8));
        }
    }

    @Test
    void restylesUntouchedDefaultsAtVersionSix() throws Exception {
        YamlConfiguration bundled = resource("/messages.yml");
        YamlConfiguration user = resource("/messages-v5.yml");
        user.set("messages.no-permission", "&cCustom permission text.");

        assertTrue(MessageMigrations.migrate(user, bundled, 6));

        assertEquals(6, user.getInt(MessageMigrations.VERSION_KEY));
        assertEquals(bundled.getString("prefix"), user.getString("prefix"),
                "the untouched default prefix adopts the VWorld theme");
        assertTrue(user.getString("prefix").contains("&#"), "the theme uses hex colours");
        assertEquals(bundled.getString("messages.world-created"),
                user.getString("messages.world-created"));
        assertEquals("&cCustom permission text.", user.getString("messages.no-permission"),
                "custom wording must survive the restyle");
        assertTrue(user.getStringList("messages.help").stream()
                        .anyMatch(line -> line.contains("/vworld world <world>")),
                "the help now points at the grouped /vworld world layout");
    }
}
