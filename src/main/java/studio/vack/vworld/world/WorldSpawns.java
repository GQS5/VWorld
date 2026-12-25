package studio.vack.vworld.world;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.plugin.java.JavaPlugin;
import studio.vack.vworld.api.WorldKind;

import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;

/**
 * Gives a new Nether or End world a spawn a player can stand on. The server
 * picks a spawn for overworld terrain only: in the Nether it can end up inside
 * rock or on the roof, and in the End it can hang over the void.
 */
final class WorldSpawns {

    /** The Nether roof starts at 123; stay well below it and above the lava sea at 31. */
    private static final int NETHER_TOP = 110;
    private static final int NETHER_BOTTOM = 34;
    private static final int NETHER_PLATFORM_Y = 70;
    /** Same height and distance as the platform an End portal leads to. */
    private static final int END_X = 100;
    private static final int END_Z = 8;
    private static final int END_PLATFORM_Y = 48;
    private static final int PLATFORM_RADIUS = 2;

    private WorldSpawns() {
    }

    /**
     * Prepares the spawn on the region that owns it. The returned future always
     * completes normally: the world exists already, so a failure is only logged.
     */
    static CompletableFuture<Void> prepare(JavaPlugin plugin, World world, WorldKind kind) {
        if (kind != WorldKind.NETHER && kind != WorldKind.END) {
            return CompletableFuture.completedFuture(null);
        }
        CompletableFuture<Void> done = new CompletableFuture<>();
        Location current = world.getSpawnLocation();
        int chunkX = kind == WorldKind.END ? END_X >> 4 : current.getBlockX() >> 4;
        int chunkZ = kind == WorldKind.END ? END_Z >> 4 : current.getBlockZ() >> 4;
        Bukkit.getRegionScheduler().run(plugin, world, chunkX, chunkZ, task -> {
            try {
                Block feet = kind == WorldKind.END
                        ? buildPlatform(world, END_X, END_PLATFORM_Y, END_Z)
                        : netherSpawn(world, chunkX << 4, chunkZ << 4);
                // The world spawn is level data owned by the global region.
                Bukkit.getGlobalRegionScheduler().run(plugin, spawnTask -> {
                    try {
                        world.setSpawnLocation(feet.getX(), feet.getY(), feet.getZ(), 0.0f);
                    } catch (RuntimeException failure) {
                        warn(plugin, world, failure);
                    }
                    done.complete(null);
                });
            } catch (RuntimeException failure) {
                warn(plugin, world, failure);
                done.complete(null);
            }
        });
        return done;
    }

    private static void warn(JavaPlugin plugin, World world, RuntimeException failure) {
        plugin.getLogger().log(Level.WARNING, "Could not prepare a safe spawn in '" + world.getName()
                + "'. Set one with /vworld world " + world.getName() + " spawn set.", failure);
    }

    /** First safe floor in the chunk, or a platform when the chunk has none. */
    private static Block netherSpawn(World world, int minX, int minZ) {
        for (int x = minX + 2; x < minX + 14; x++) {
            for (int z = minZ + 2; z < minZ + 14; z++) {
                for (int y = NETHER_TOP; y > NETHER_BOTTOM; y--) {
                    Block feet = world.getBlockAt(x, y, z);
                    if (feet.isEmpty() && feet.getRelative(0, 1, 0).isEmpty()
                            && isSafeFloor(feet.getRelative(0, -1, 0).getType())) {
                        return feet;
                    }
                }
            }
        }
        return buildPlatform(world, minX + 8, NETHER_PLATFORM_Y, minZ + 8);
    }

    private static boolean isSafeFloor(Material floor) {
        return floor.isSolid() && floor.isOccluding() && floor != Material.MAGMA_BLOCK;
    }

    /** Obsidian floor with three blocks of air above it; returns the block to stand in. */
    private static Block buildPlatform(World world, int centerX, int y, int centerZ) {
        for (int x = centerX - PLATFORM_RADIUS; x <= centerX + PLATFORM_RADIUS; x++) {
            for (int z = centerZ - PLATFORM_RADIUS; z <= centerZ + PLATFORM_RADIUS; z++) {
                world.getBlockAt(x, y, z).setType(Material.OBSIDIAN, false);
                for (int above = 1; above <= 3; above++) {
                    world.getBlockAt(x, y + above, z).setType(Material.AIR, false);
                }
            }
        }
        return world.getBlockAt(centerX, y + 1, centerZ);
    }
}
