package studio.vack.vworld.world;

import org.bukkit.World;
import studio.vack.vworld.api.WorldKind;

public record WorldRecord(
        String name,
        WorldKind kind,
        World.Environment environment,
        boolean autoLoad,
        long createdAt
) {
}
