package studio.vack.vworld;

import org.bukkit.World;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import studio.vack.vworld.api.WorldKind;
import studio.vack.vworld.world.WorldRecord;
import studio.vack.vworld.world.WorldRegistry;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class WorldRegistryTest {

    @TempDir
    Path tempDir;

    private WorldRegistry registry(Path file) {
        return new WorldRegistry(file, Logger.getLogger("VWorldRegistryTest"));
    }

    private WorldRecord record(String name) {
        return new WorldRecord(name, WorldKind.VOID, World.Environment.NORMAL, true, 1234L);
    }

    @Test
    void persistsAndReloadsRegisteredWorlds() throws Exception {
        Path file = tempDir.resolve("worlds.yml");
        WorldRegistry registry = registry(file);
        registry.load();
        registry.register(record("spawn"));

        WorldRegistry reloaded = registry(file);
        reloaded.load();
        assertTrue(reloaded.contains("SPAWN"));
        assertEquals(WorldKind.VOID, reloaded.get("spawn").orElseThrow().kind());
    }

    @Test
    void corruptYamlIsBackedUpAndWritesAreRefused() throws Exception {
        Path file = tempDir.resolve("worlds.yml");
        byte[] original = "worlds:\n  spawn: [this is broken\n".getBytes();
        Files.write(file, original);
        WorldRegistry registry = registry(file);

        assertThrows(IOException.class, registry::load);
        assertArrayEquals(original, Files.readAllBytes(file));
        try (var files = Files.list(tempDir)) {
            assertTrue(files.anyMatch(path -> path.getFileName().toString().contains("worlds.yml.corrupt-")
                    && path.getFileName().toString().endsWith(".bak")));
        }
        assertThrows(IOException.class, () -> registry.register(record("spawn")));
        assertArrayEquals(original, Files.readAllBytes(file));
    }

    @Test
    void emptyExistingRegistryIsBackedUpInsteadOfTreatedAsNoWorlds() throws Exception {
        Path file = tempDir.resolve("worlds.yml");
        Files.writeString(file, "\n  # truncated registry\n");
        WorldRegistry registry = registry(file);

        assertThrows(IOException.class, registry::load);
        assertTrue(Files.exists(file), "original empty file must remain untouched");
        try (var files = Files.list(tempDir)) {
            assertTrue(files.anyMatch(path -> path.getFileName().toString().endsWith(".bak")));
        }
    }

    @Test
    void emptyWorldsSectionIsRejectedAndBackedUp() throws Exception {
        Path file = tempDir.resolve("worlds.yml");
        Files.writeString(file, "worlds: {}\n");
        WorldRegistry registry = registry(file);

        assertThrows(IOException.class, registry::load);
        assertTrue(Files.exists(file), "original empty registry must remain untouched");
        try (var files = Files.list(tempDir)) {
            assertTrue(files.anyMatch(path -> path.getFileName().toString().endsWith(".bak")));
        }
        assertThrows(IOException.class, () -> registry.register(record("spawn")),
                "writes must stay disabled after an empty registry is rejected");
    }

    @Test
    void stampedEmptyRegistryLoadsAndUnregisteringLastWorldStaysLoadable() throws Exception {
        Path file = tempDir.resolve("worlds.yml");
        WorldRegistry registry = registry(file);
        registry.load();
        registry.register(record("only"));
        registry.unregister("only");

        String persisted = Files.readString(file);
        assertTrue(persisted.contains("registry-version: 1"));
        assertTrue(persisted.contains("worlds: {}"), "empty candidates must persist an explicit empty section");

        WorldRegistry reloaded = registry(file);
        reloaded.load();
        assertTrue(reloaded.all().isEmpty());
        assertFalse(reloaded.contains("only"));

        // Files written before the explicit empty section existed contain only
        // the version stamp; that exact stamped shape is a valid empty registry.
        Path stampedOnly = tempDir.resolve("stamped-only.yml");
        Files.writeString(stampedOnly, "registry-version: 1\n");
        WorldRegistry legacyEmpty = registry(stampedOnly);
        legacyEmpty.load();
        assertTrue(legacyEmpty.all().isEmpty());
        legacyEmpty.register(record("again"));
        assertTrue(legacyEmpty.contains("again"));
    }

    @Test
    void invalidRegistryEntryIsBackedUpInsteadOfSilentlyIgnored() throws Exception {
        Path file = tempDir.resolve("worlds.yml");
        Files.writeString(file, "worlds:\n  spawn:\n    type: NOT_A_WORLD_TYPE\n");
        WorldRegistry registry = registry(file);

        assertThrows(IOException.class, registry::load);
        try (var files = Files.list(tempDir)) {
            assertTrue(files.anyMatch(path -> path.getFileName().toString().endsWith(".bak")));
        }
        assertFalse(registry.contains("spawn"));
    }

    @Test
    void failedPersistenceDoesNotMutateInMemoryRegistry() throws Exception {
        Path file = tempDir.resolve("worlds.yml");
        WorldRegistry registry = registry(file);
        registry.load();

        Files.createDirectory(file);
        Files.writeString(file.resolve("sentinel"), "prevent replacement");

        assertThrows(IOException.class, () -> registry.register(record("spawn")));
        assertFalse(registry.contains("spawn"), "record must only become visible after disk commit succeeds");
    }

    @Test
    void corruptFileChangedAfterLoadIsBackedUpAndNeverOverwritten() throws Exception {
        Path file = tempDir.resolve("worlds.yml");
        WorldRegistry registry = registry(file);
        registry.load();
        byte[] corrupt = "worlds: [broken".getBytes();
        Files.write(file, corrupt);

        assertThrows(IOException.class, () -> registry.register(record("spawn")));
        assertArrayEquals(corrupt, Files.readAllBytes(file));
        assertFalse(registry.contains("spawn"));
        try (var files = Files.list(tempDir)) {
            assertTrue(files.anyMatch(path -> path.getFileName().toString().endsWith(".bak")));
        }
    }

    @Test
    void refusesToOverwriteAValidRegistryChangedExternally() throws Exception {
        Path file = tempDir.resolve("worlds.yml");
        WorldRegistry registry = registry(file);
        registry.load();
        registry.register(record("spawn"));

        Files.writeString(file, "worlds:\n  external:\n    type: NORMAL\n    environment: NORMAL\n    auto-load: true\n    created-at: 55\n");
        assertThrows(IOException.class, () -> registry.register(record("resource")));
        assertTrue(registry.contains("spawn"));
        assertFalse(registry.contains("resource"));
        assertTrue(Files.readString(file).contains("external"));
    }


    @Test
    void removedRegistryAfterLoadDoesNotClearInMemoryRecords() throws Exception {
        Path file = tempDir.resolve("worlds.yml");
        WorldRegistry registry = registry(file);
        registry.load();
        registry.register(record("spawn"));
        Files.delete(file);

        assertThrows(IOException.class, registry::load);
        assertTrue(registry.contains("spawn"), "a missing file must not silently clear the loaded registry");
        assertThrows(IOException.class, () -> registry.register(record("resource")));
    }

    @Test
    void failedAutoLoadUpdateDoesNotMutateInMemoryRecord() throws Exception {
        Path file = tempDir.resolve("worlds.yml");
        WorldRegistry registry = registry(file);
        registry.load();
        registry.register(record("spawn"));

        Files.delete(file);
        Files.createDirectory(file);
        Files.writeString(file.resolve("sentinel"), "prevent replacement");

        assertThrows(IOException.class, () -> registry.setAutoLoad("spawn", false));
        assertTrue(registry.get("spawn").orElseThrow().autoLoad());
    }

    @Test
    void writesSchemaVersionAndAcceptsLegacyFilesWithoutOne() throws Exception {
        Path file = tempDir.resolve("worlds.yml");
        WorldRegistry registry = registry(file);
        registry.load();
        registry.register(record("spawn"));
        assertTrue(Files.readString(file).contains("registry-version: 1"),
                "new writes must carry the schema stamp");

        Path legacy = tempDir.resolve("legacy.yml");
        Files.writeString(legacy, "worlds:\n  old:\n    type: NORMAL\n    environment: NORMAL\n"
                + "    auto-load: true\n    created-at: 7\n");
        WorldRegistry legacyRegistry = registry(legacy);
        legacyRegistry.load();
        assertTrue(legacyRegistry.contains("old"), "a pre-versioned file is version 1");
        legacyRegistry.unregister("old");
        assertTrue(Files.readString(legacy).contains("registry-version: 1"),
                "the next write upgrades the file in place");
    }

    @Test
    void newerRegistryVersionIsRejectedAndBackedUp() throws Exception {
        Path file = tempDir.resolve("worlds.yml");
        String content = "registry-version: 99\nworlds:\n  spawn:\n    type: NORMAL\n"
                + "    environment: NORMAL\n    auto-load: true\n    created-at: 1\n";
        Files.writeString(file, content);
        WorldRegistry registry = registry(file);

        assertThrows(IOException.class, registry::load);
        assertEquals(content, Files.readString(file), "the newer file must not be rewritten");
        try (var files = Files.list(tempDir)) {
            assertTrue(files.anyMatch(path -> path.getFileName().toString().contains("worlds.yml.corrupt-")));
        }
        assertThrows(IOException.class, () -> registry.register(record("spawn")),
                "writes stay disabled after a newer schema is rejected");
    }

    @Test
    void unregisterPersistsRemovalAndKeepsOtherRecords() throws Exception {
        Path file = tempDir.resolve("worlds.yml");
        WorldRegistry registry = registry(file);
        registry.load();
        registry.register(record("keep"));
        registry.register(record("remove"));

        registry.unregister("REMOVE");

        assertFalse(registry.contains("remove"));
        assertTrue(registry.contains("keep"));
        WorldRegistry reloaded = registry(file);
        reloaded.load();
        assertFalse(reloaded.contains("remove"));
        assertTrue(reloaded.contains("keep"));
    }

    @Test
    void newWorldTypesRaiseTheSchemaVersionOnlyWhenUsed(@TempDir Path folder) throws IOException {
        Path file = folder.resolve("worlds.yml");
        WorldRegistry registry = new WorldRegistry(file, Logger.getAnonymousLogger());
        registry.load();
        registry.register(record("spawn"));
        assertTrue(Files.readString(file).contains("registry-version: 1"), "older builds can still read this file");
        registry.register(new WorldRecord("hell", WorldKind.NETHER, World.Environment.NETHER, true, 1L));
        assertTrue(Files.readString(file).contains("registry-version: 2"));
        WorldRegistry reloaded = new WorldRegistry(file, Logger.getAnonymousLogger());
        reloaded.load();
        assertEquals(WorldKind.NETHER, reloaded.get("hell").orElseThrow().kind());
        registry.unregister("hell");
        assertTrue(Files.readString(file).contains("registry-version: 1"));
    }
}
