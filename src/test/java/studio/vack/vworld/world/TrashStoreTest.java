package studio.vack.vworld.world;

import org.bukkit.World;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import studio.vack.vworld.api.WorldKind;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TrashStoreTest {

    @TempDir
    Path tempDir;

    private TrashStore store() {
        return new TrashStore(tempDir.resolve("trash"));
    }

    private Path entryFolder(TrashStore store, String id) throws Exception {
        Path folder = store.trashRoot().resolve(id);
        Files.createDirectories(folder);
        Files.writeString(folder.resolve("level.dat"), "world data");
        return folder;
    }

    private void writeSpawnMetadata(TrashStore store, Path folder, String worldName) throws Exception {
        store.writeMetadata(folder, new TrashMetadata(
                worldName, WorldKind.VOID, World.Environment.NORMAL, false, 1234L, 5678L, worldName));
    }

    @Test
    void writesMetadataBesideTheFolderAndListsIt() throws Exception {
        TrashStore store = store();
        Path folder = entryFolder(store, "spawn-20261212-143000-123-111");
        writeSpawnMetadata(store, folder, "spawn");

        assertTrue(Files.isRegularFile(store.metadataPath(folder)),
                "metadata must be a sibling of the world folder, never inside it");
        assertFalse(Files.exists(folder.resolve(store.metadataPath(folder).getFileName().toString())),
                "the world folder itself must stay untouched");

        List<TrashEntry> entries = store.listEntries();
        assertEquals(1, entries.size());
        TrashEntry entry = entries.get(0);
        assertTrue(entry.canRegister());
        assertEquals("spawn", entry.worldName());
        assertEquals(WorldKind.VOID, entry.kind());
        assertEquals(World.Environment.NORMAL, entry.environment());
        assertFalse(entry.autoLoad());
        assertEquals(1234L, entry.createdAt());
        assertEquals(5678L, entry.deletedAt());
        assertEquals("spawn", entry.originalPath());
    }

    @Test
    void legacyEntryWithoutMetadataIsListedButCannotRegister() throws Exception {
        TrashStore store = store();
        entryFolder(store, "my-world-20261212-143000-123-987654");

        List<TrashEntry> entries = store.listEntries();
        assertEquals(1, entries.size());
        TrashEntry entry = entries.get(0);
        assertEquals("my-world", entry.worldName(), "hyphens inside the world name must be preserved");
        assertNull(entry.kind());
        assertNull(entry.environment());
        assertFalse(entry.metadataPresent());
        assertFalse(entry.canRegister());
        assertTrue(entry.deletedAt() > 0L, "the timestamp in a legacy entry id is used as the deletion time");
        assertTrue(entry.autoLoad(), "legacy entries default to auto-load if later re-registered by an operator");
    }

    @Test
    void invalidMetadataFallsBackToALegacyEntry() throws Exception {
        TrashStore store = store();
        Path folder = entryFolder(store, "broken-20261212-143000-123-222");
        Files.writeString(store.metadataPath(folder),
                "trash-version: 1\nworld-name: broken\ntype: NOT_A_TYPE\nenvironment: NORMAL\n");

        TrashEntry entry = store.listEntries().get(0);
        assertFalse(entry.metadataPresent());
        assertFalse(entry.canRegister());
        assertEquals("broken", entry.worldName());
    }

    @Test
    void resolvesExactIdExactWorldAndUniquePrefix() throws Exception {
        TrashStore store = store();
        Path spawn = entryFolder(store, "spawn-20261212-143000-123-111");
        Path nether = entryFolder(store, "nether-20261212-150000-456-222");
        writeSpawnMetadata(store, spawn, "spawn");
        store.writeMetadata(nether, new TrashMetadata("nether", WorldKind.NORMAL,
                World.Environment.NETHER, true, 99L, 100L, "world/dimensions/minecraft/nether"));

        assertEquals("spawn-20261212-143000-123-111", store.resolve("SPAWN-20261212-143000-123-111").id());
        assertEquals("nether-20261212-150000-456-222", store.resolve("nether").id());
        assertEquals("nether-20261212-150000-456-222", store.resolve("nether-20261212-150000-456-2").id());
    }

    @Test
    void ambiguousAndUnknownSelectorsAreRejected() throws Exception {
        TrashStore store = store();
        Path first = entryFolder(store, "spawn-20261212-140000-111-111");
        Path second = entryFolder(store, "spawn-20261212-150000-222-222");
        writeSpawnMetadata(store, first, "spawn");
        writeSpawnMetadata(store, second, "spawn");

        WorldOperationException ambiguous = assertThrows(WorldOperationException.class, () -> store.resolve("spawn"));
        assertEquals(WorldOperationException.Code.TRASH_ENTRY_AMBIGUOUS, ambiguous.code());

        WorldOperationException missing = assertThrows(WorldOperationException.class, () -> store.resolve("does-not-exist"));
        assertEquals(WorldOperationException.Code.TRASH_ENTRY_NOT_FOUND, missing.code());

        WorldOperationException traversal = assertThrows(WorldOperationException.class, () -> store.resolve("../worlds.yml"));
        assertEquals(WorldOperationException.Code.TRASH_ENTRY_NOT_FOUND, traversal.code());
    }

    @Test
    void resolvesTheNumberShownByTheList() throws Exception {
        TrashStore store = store();
        Path first = entryFolder(store, "spawn-20261212-140000-111-111");
        Path second = entryFolder(store, "nether-20261212-150000-222-222");
        store.writeMetadata(first, new TrashMetadata("spawn", WorldKind.VOID,
                World.Environment.NORMAL, true, 1L, 100L, "spawn"));
        store.writeMetadata(second, new TrashMetadata("nether", WorldKind.NORMAL,
                World.Environment.NETHER, true, 2L, 200L, "world_nether"));

        List<TrashEntry> listed = store.listEntries();
        assertEquals("nether-20261212-150000-222-222", listed.get(0).id(), "newest deletion first");
        assertEquals(listed.get(0).id(), store.resolve("1").id());
        assertEquals(listed.get(1).id(), store.resolve("2").id());

        WorldOperationException outOfRange = assertThrows(WorldOperationException.class,
                () -> store.resolve("3"));
        assertEquals(WorldOperationException.Code.TRASH_ENTRY_NOT_FOUND, outOfRange.code());
    }

    @Test
    void metadataFromANewerTrashVersionIsTreatedAsLegacy() throws Exception {
        TrashStore store = store();
        Path folder = entryFolder(store, "future-20261212-143000-123-333");
        Files.writeString(store.metadataPath(folder),
                "trash-version: 99\nworld-name: future\ntype: VOID\nenvironment: NORMAL\n");

        TrashEntry entry = store.listEntries().get(0);
        assertFalse(entry.metadataPresent(), "a newer metadata schema must not be guessed");
        assertFalse(entry.canRegister());
    }

    @Test
    void originalPathsStayInsideTheContainer() {
        Path container = tempDir.resolve("server");
        TrashEntry modern = new TrashEntry("spawn-x", "spawn", WorldKind.VOID, World.Environment.NORMAL,
                true, 1L, 2L, "world/dimensions/minecraft/spawn", container.resolve("trash/spawn-x"), true);
        assertEquals(container.resolve("world/dimensions/minecraft/spawn"),
                TrashStore.resolveOriginalPath(container, modern).orElseThrow());

        TrashEntry traversal = new TrashEntry("spawn-x", "spawn", WorldKind.VOID, World.Environment.NORMAL,
                true, 1L, 2L, "../spawn", container.resolve("trash/spawn-x"), true);
        assertTrue(TrashStore.resolveOriginalPath(container, traversal).isEmpty());

        TrashEntry mismatch = new TrashEntry("spawn-x", "spawn", WorldKind.VOID, World.Environment.NORMAL,
                true, 1L, 2L, "someone-else", container.resolve("trash/spawn-x"), true);
        assertTrue(TrashStore.resolveOriginalPath(container, mismatch).isEmpty());

        // An operator-edited metadata file can hold a path this OS rejects.
        TrashEntry invalid = new TrashEntry("spawn-x", "spawn", WorldKind.VOID, World.Environment.NORMAL,
                true, 1L, 2L, "bad\u0000path", container.resolve("trash/spawn-x"), true);
        assertTrue(TrashStore.resolveOriginalPath(container, invalid).isEmpty());

        assertEquals("world/dimensions/minecraft/spawn",
                TrashStore.relativeToContainer(container, container.resolve("world/dimensions/minecraft/spawn")).orElseThrow());
        assertTrue(TrashStore.relativeToContainer(container, tempDir.resolve("outside")).isEmpty());
    }

    @Test
    void deleteRecursivelyRemovesNestedFoldersAndIgnoresMissingPaths() throws Exception {
        Path nested = tempDir.resolve("entry/region/r.0.0.mca");
        Files.createDirectories(nested.getParent());
        Files.writeString(nested, "region");

        TrashStore.deleteRecursively(tempDir.resolve("entry"));
        assertFalse(Files.exists(tempDir.resolve("entry")));
        TrashStore.deleteRecursively(tempDir.resolve("entry"));
    }
}
