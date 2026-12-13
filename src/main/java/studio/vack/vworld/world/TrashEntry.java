package studio.vack.vworld.world;

import org.bukkit.World;
import studio.vack.vworld.api.WorldKind;

import java.nio.file.Path;

/**
 * One deleted world inside {@code plugins/VWorld/trash/}.
 *
 * @param id              the trash folder name, for example {@code spawn-20261212-143000-123-456}
 * @param worldName       the world name recovered from metadata, or from the entry id
 * @param kind            the stored world kind, or {@code null} for a legacy entry without metadata
 * @param environment     the stored environment, or {@code null} for a legacy entry
 * @param autoLoad        the stored auto-load flag (defaults to {@code true} for legacy entries)
 * @param createdAt       the original registration time in epoch milliseconds (0 for legacy entries)
 * @param deletedAt       epoch milliseconds of the deletion, best effort for legacy entries
 * @param originalPath    the folder path recorded relative to the server container, or {@code null}
 * @param folder          the directory inside the trash root
 * @param metadataPresent whether a readable metadata file was found
 */
public record TrashEntry(String id,
                         String worldName,
                         WorldKind kind,
                         World.Environment environment,
                         boolean autoLoad,
                         long createdAt,
                         long deletedAt,
                         String originalPath,
                         Path folder,
                         boolean metadataPresent) {

    /** Whether the entry carries enough information to be re-registered after a restore. */
    public boolean canRegister() {
        return metadataPresent && worldName != null && kind != null && environment != null;
    }

    /** A copy with a new folder, used after the folder is moved out of the trash. */
    public TrashEntry withFolder(Path newFolder) {
        return new TrashEntry(id, worldName, kind, environment, autoLoad, createdAt,
                deletedAt, originalPath, newFolder, metadataPresent);
    }
}
