package studio.vack.vworld.world;

import org.bukkit.World;

import java.io.DataInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;

/** Read-only checks on a world folder before it is imported and loaded. */
final class ImportableFolder {

    private ImportableFolder() {
    }

    /** Whether the folder holds world data in either storage layout. */
    static boolean isWorld(Path folder) {
        return Files.isRegularFile(folder.resolve("level.dat"))
                || Files.isDirectory(folder.resolve("region"));
    }

    /**
     * Whether the folder can hold a world of this environment. It cannot when
     * the only terrain in it belongs to another dimension; loading it anyway
     * would generate fresh terrain beside the real one.
     */
    static boolean matches(Path folder, World.Environment environment) {
        boolean direct = Files.isDirectory(folder.resolve("region"));
        boolean nether = Files.isDirectory(folder.resolve("DIM-1").resolve("region"));
        boolean end = Files.isDirectory(folder.resolve("DIM1").resolve("region"));
        if (!nether && !end) {
            // 26.x keeps every dimension in its own folder below "dimensions",
            // so there a plain region folder does not say which one it is. A
            // 1.21 folder keeps Nether and End terrain in DIM-1 and DIM1, so
            // there it is an Overworld.
            return !direct || environment == World.Environment.NORMAL || isDimensionFolder(folder);
        }
        return switch (environment) {
            case NETHER -> nether;
            case THE_END -> end;
            default -> direct;
        };
    }

    private static boolean isDimensionFolder(Path folder) {
        Path namespace = folder.toAbsolutePath().normalize().getParent();
        Path dimensions = namespace == null ? null : namespace.getParent();
        return dimensions != null && dimensions.endsWith("dimensions");
    }

    /** The world id stored in the folder. A copied world keeps the id of its original. */
    static Optional<UUID> storedId(Path folder) {
        Path file = folder.resolve("uid.dat");
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        try (DataInputStream input = new DataInputStream(Files.newInputStream(file))) {
            return Optional.of(new UUID(input.readLong(), input.readLong()));
        } catch (IOException unreadable) {
            return Optional.empty();
        }
    }
}
