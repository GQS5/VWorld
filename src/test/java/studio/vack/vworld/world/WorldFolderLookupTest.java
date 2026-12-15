package studio.vack.vworld.world;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Folia lowercases dimension path names, so a world registered as
 * {@code MyWorld} can live in {@code myworld} on a case-sensitive file system.
 * The lookup must find it without ever guessing between two candidates.
 */
class WorldFolderLookupTest {

    @TempDir
    Path temp;

    @Test
    void resolvesAnExactChildDirectory() throws Exception {
        Path world = Files.createDirectory(temp.resolve("spawn"));

        assertEquals(world, WorldManager.findDirectoryIgnoringCase(temp, "spawn"));
    }

    @Test
    void resolvesALowercaseFolderForACaseDifferentWorldName() throws Exception {
        Path world = Files.createDirectory(temp.resolve("myworld"));

        assertEquals(world, WorldManager.findDirectoryIgnoringCase(temp, "MyWorld"));
    }

    @Test
    void ignoresFilesAndMissingParents() throws Exception {
        Files.createFile(temp.resolve("myworld"));

        assertNull(WorldManager.findDirectoryIgnoringCase(temp, "MyWorld"));
        assertNull(WorldManager.findDirectoryIgnoringCase(temp.resolve("missing"), "MyWorld"));
    }

    @Test
    void rejectsMissingOrNullNames() {
        assertNull(WorldManager.findDirectoryIgnoringCase(temp, null));
        assertNull(WorldManager.findDirectoryIgnoringCase(null, "spawn"));
    }
}
