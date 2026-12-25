package studio.vack.vworld.world;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The copy path used when the trash is on another disk than the worlds. */
class TrashStoreMoveTest {

    @TempDir
    Path temp;

    private Path world() throws IOException {
        Path world = Files.createDirectories(temp.resolve("arena"));
        Files.createDirectories(world.resolve("region"));
        Files.createDirectories(world.resolve("empty"));
        Files.writeString(world.resolve("level.dat"), "level");
        Files.writeString(world.resolve("region/r.0.0.mca"), "chunks");
        return world;
    }

    @Test
    void theCopyIsCompleteAndTheSourceStays() throws IOException {
        Path world = world();
        Path target = temp.resolve("trashed");
        TrashStore.copyTree(world, target);
        assertEquals("level", Files.readString(world.resolve("level.dat")));
        assertEquals("level", Files.readString(target.resolve("level.dat")));
        assertEquals("chunks", Files.readString(target.resolve("region/r.0.0.mca")));
        assertTrue(Files.isDirectory(target.resolve("empty")));
        assertFalse(Files.exists(temp.resolve("trashed" + TrashStore.PARTIAL_SUFFIX)));
    }

    @Test
    void undoingACopyKeepsTheSourceAndUndoingARenameBringsItBack() throws IOException {
        Path world = world();
        Path target = temp.resolve("trashed");
        TrashStore.copyTree(world, target);
        TrashStore.undoTransfer(world, target, true);
        assertFalse(Files.exists(target));
        assertFalse(TrashStore.transfer(world, target), "the same disk needs no copy");
        assertFalse(Files.exists(world));
        TrashStore.undoTransfer(world, target, false);
        assertEquals("chunks", Files.readString(world.resolve("region/r.0.0.mca")));
    }

    @Test
    void neverReplacesAnExistingTree() throws IOException {
        Path world = world();
        Path target = Files.createDirectory(temp.resolve("trashed"));
        Files.writeString(target.resolve("keep"), "keep");
        assertThrows(IOException.class, () -> TrashStore.transfer(world, target));
        assertThrows(IOException.class, () -> TrashStore.copyTree(world, target));
        assertEquals("level", Files.readString(world.resolve("level.dat")));
        assertEquals("keep", Files.readString(target.resolve("keep")));
    }

    @Test
    void anInterruptedCopyIsNeverListedAndGetsCleanedUp() throws IOException {
        Path entry = Files.createDirectory(temp.resolve("arena-20261225-120000-000-1"));
        Path partial = Files.createDirectory(temp.resolve("arena-20261225-120001-000-2" + TrashStore.PARTIAL_SUFFIX));
        TrashStore store = new TrashStore(temp);
        assertEquals(1, store.listEntries().size());
        store.deletePartialCopies();
        assertFalse(Files.exists(partial));
        assertTrue(Files.exists(entry));
    }

    @Test
    void linkedFoldersStayLinks() throws IOException {
        Path world = world();
        Path elsewhere = Files.createDirectory(temp.resolve("other-disk"));
        try {
            Files.createSymbolicLink(world.resolve("poi"), elsewhere);
        } catch (IOException | UnsupportedOperationException notAllowed) {
            Assumptions.abort("symbolic links are not available here");
        }
        Path target = temp.resolve("trashed");
        TrashStore.copyTree(world, target);
        assertEquals(elsewhere, Files.readSymbolicLink(target.resolve("poi")));
    }
}
