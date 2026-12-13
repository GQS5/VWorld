package studio.vack.vworld.api;

import org.bukkit.Difficulty;
import org.bukkit.Location;
import org.bukkit.World;

/**
 * Snapshot of one world as known to VWorld. The spawn location is a fresh copy
 * taken at snapshot time; the record itself holds no mutable VWorld state.
 *
 * @param name        the world name
 * @param kind        the managed kind, or {@code null} for a loaded external world
 * @param environment the world environment, or {@code null} when not loaded and not managed
 * @param loaded      whether the world is currently loaded
 * @param managed     whether VWorld manages this world
 * @param autoLoad    whether the world auto-loads on startup (managed worlds only)
 * @param spawn       the spawn location when loaded, otherwise {@code null}
 * @param difficulty  the difficulty when loaded, otherwise {@code null}
 */
public record WorldInfo(String name,
                        WorldKind kind,
                        World.Environment environment,
                        boolean loaded,
                        boolean managed,
                        boolean autoLoad,
                        Location spawn,
                        Difficulty difficulty) {
}
