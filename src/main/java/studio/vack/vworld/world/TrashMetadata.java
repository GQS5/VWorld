package studio.vack.vworld.world;

import org.bukkit.World;
import studio.vack.vworld.api.WorldKind;

/** The metadata written next to a trashed world so it can be restored faithfully. */
public record TrashMetadata(String worldName,
                            WorldKind kind,
                            World.Environment environment,
                            boolean autoLoad,
                            long createdAt,
                            long deletedAt,
                            String originalPath) {
}
