package studio.vack.vworld.world;

import org.bukkit.World.Environment;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ImportableFolderTest {

    @TempDir
    Path folder;

    @Test
    void onlyFoldersWithWorldDataQualify() throws Exception {
        assertFalse(ImportableFolder.isWorld(folder));
        Files.createDirectory(folder.resolve("region"));
        assertTrue(ImportableFolder.isWorld(folder));
    }

    @Test
    void refusesAFolderThatOnlyHoldsAnotherDimension() throws Exception {
        Files.createDirectories(folder.resolve("DIM-1/region"));
        assertTrue(ImportableFolder.matches(folder, Environment.NETHER));
        assertFalse(ImportableFolder.matches(folder, Environment.NORMAL));
        assertFalse(ImportableFolder.matches(folder, Environment.THE_END));
        Files.createDirectory(folder.resolve("region"));
        assertTrue(ImportableFolder.matches(folder, Environment.NORMAL), "a singleplayer save holds all three");
    }

    @Test
    void aPlainOverworldFolderIsNotANether() throws Exception {
        Path old = Files.createDirectories(folder.resolve("old/region")).getParent();
        assertTrue(ImportableFolder.matches(old, Environment.NORMAL));
        assertFalse(ImportableFolder.matches(old, Environment.NETHER));
        assertFalse(ImportableFolder.matches(old, Environment.THE_END));
        Path modern = Files.createDirectories(folder.resolve("world/dimensions/minecraft/hell/region")).getParent();
        assertTrue(ImportableFolder.matches(modern, Environment.NETHER), "26.x does not mark the dimension");
    }

    @Test
    void readsTheStoredWorldId() throws Exception {
        UUID id = UUID.randomUUID();
        assertEquals(Optional.empty(), ImportableFolder.storedId(folder));
        Path file = folder.resolve("uid.dat");
        Files.write(file, ByteBuffer.allocate(16)
                .putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits()).array());
        assertEquals(Optional.of(id), ImportableFolder.storedId(folder));
        Files.write(file, new byte[3]);
        assertEquals(Optional.empty(), ImportableFolder.storedId(folder), "a truncated file is ignored");
    }
}
