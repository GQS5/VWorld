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

        assertEquals(world, WorldFolders.findDirectoryIgnoringCase(temp, "spawn"));
    }

    @Test
    void resolvesALowercaseFolderForACaseDifferentWorldName() throws Exception {
        Path world = Files.createDirectory(temp.resolve("myworld"));

        assertEquals(world, WorldFolders.findDirectoryIgnoringCase(temp, "MyWorld"));
    }

    @Test
    void ignoresFilesAndMissingParents() throws Exception {
        Files.createFile(temp.resolve("myworld"));

        assertNull(WorldFolders.findDirectoryIgnoringCase(temp, "MyWorld"));
        assertNull(WorldFolders.findDirectoryIgnoringCase(temp.resolve("missing"), "MyWorld"));
    }

    @Test
    void theLayoutOfTheRunningServerWins() throws Exception {
        Path legacy = Files.createDirectory(temp.resolve("arena"));
        Path dimensions = Files.createDirectories(temp.resolve("world/dimensions/minecraft"));
        Path modern = Files.createDirectory(dimensions.resolve("arena"));

        assertEquals(modern, WorldFolders.resolveUnloaded(temp, dimensions.resolve("overworld"), "arena"));
        assertEquals(legacy, WorldFolders.resolveUnloaded(temp, temp.resolve("world"), "arena"));
        Files.delete(modern);
        assertEquals(legacy, WorldFolders.resolveUnloaded(temp, dimensions.resolve("overworld"), "arena"));
    }

    @Test
    void rejectsMissingOrNullNames() {
        assertNull(WorldFolders.findDirectoryIgnoringCase(temp, null));
        assertNull(WorldFolders.findDirectoryIgnoringCase(null, "spawn"));
    }
}
