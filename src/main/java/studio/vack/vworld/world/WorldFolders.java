package studio.vack.vworld.world;

import org.bukkit.Bukkit;
import org.bukkit.World;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Locates world folders on the 1.21.x and 26.x storage layouts. */
final class WorldFolders {

    private WorldFolders() {
    }

    /**
     * Resolves the on-disk folder for a world on both storage layouts used by
     * supported servers.
     *
     * <p>Paper 26.x stores every world as a dimension below the primary world
     * folder ({@code world/dimensions/minecraft/<name>}), while the 1.21.x line
     * keeps {@code <container>/<name>}. A loaded world always reports its real
     * folder, which is preferred.</p>
     *
     * @return the normalized folder, or {@code null} when it does not exist.
     */
    public static Path resolve(String name) {
        World loaded = Bukkit.getWorld(name);
        if (loaded != null) {
            return loaded.getWorldFolder().toPath().toAbsolutePath().normalize();
        }
        Path container = Bukkit.getWorldContainer().toPath().toAbsolutePath().normalize();
        World primary = Bukkit.getWorlds().isEmpty() ? null : Bukkit.getWorlds().get(0);
        return resolveUnloaded(container,
                primary == null ? null : primary.getWorldFolder().toPath().toAbsolutePath().normalize(), name);
    }

    /**
     * When both layouts hold a folder of this name, the one the running server
     * itself uses wins: 26.x loads the dimension folder, and the other one is a
     * leftover or an import that has not happened yet.
     */
    static Path resolveUnloaded(Path container, Path primaryFolder, String name) {
        Path legacy = findDirectoryIgnoringCase(container, name);
        Path stem = primaryFolder == null ? null : modernDimensionStem(container, primaryFolder);
        Path modern = stem == null ? null
                : findDirectoryIgnoringCase(stem.resolve("dimensions").resolve("minecraft"), name);
        boolean modernServer = stem != null && primaryFolder.startsWith(stem.resolve("dimensions"));
        if (modern != null && (modernServer || legacy == null)) {
            return modern;
        }
        return legacy;
    }

    /**
     * Resolves a direct child directory, falling back to a unique
     * case-insensitive match. Folia lowercases dimension path names, so a world
     * registered as {@code MyWorld} can live in {@code myworld} on a
     * case-sensitive file system.
     */
    static Path findDirectoryIgnoringCase(Path parent, String name) {
        if (parent == null || name == null || !Files.isDirectory(parent)) {
            return null;
        }
        Path exact = parent.resolve(name);
        if (Files.isDirectory(exact)) {
            return exact;
        }
        List<Path> matches = new ArrayList<>();
        try (var stream = Files.list(parent)) {
            stream.filter(Files::isDirectory)
                    .filter(path -> path.getFileName().toString().equalsIgnoreCase(name))
                    .forEach(matches::add);
        } catch (IOException exception) {
            return null;
        }
        // Ambiguous names are rejected instead of guessing.
        return matches.size() == 1 ? matches.get(0) : null;
    }

    /**
     * Finds the directory that owns the Paper 26.x {@code dimensions/} tree, or
     * {@code null} on the legacy layout. On Paper 26.x the primary world reports
     * its dimension folder ({@code world/dimensions/minecraft/overworld}), so we
     * walk up until we find the stem that actually owns {@code dimensions/}.
     */
    private static Path modernDimensionStem(Path container, Path primaryFolder) {
        Path stem = primaryFolder;
        while (stem != null && stem.startsWith(container)
                && !Files.isDirectory(stem.resolve("dimensions"))) {
            if (stem.equals(container)) {
                stem = null;
            } else {
                stem = stem.getParent();
            }
        }
        return stem;
    }

    /**
     * The folder a world would occupy if it existed now: its current folder when
     * present, otherwise the location implied by the active storage layout.
     */
    public static Path expected(String name) {
        Path existing = resolve(name);
        if (existing != null) {
            return existing;
        }
        Path container = Bukkit.getWorldContainer().toPath().toAbsolutePath().normalize();
        World primary = Bukkit.getWorlds().isEmpty() ? null : Bukkit.getWorlds().get(0);
        if (primary != null) {
            Path stem = modernDimensionStem(container,
                    primary.getWorldFolder().toPath().toAbsolutePath().normalize());
            if (stem != null) {
                return stem.resolve("dimensions").resolve("minecraft").resolve(name).normalize();
            }
        }
        return container.resolve(name).normalize();
    }
}
