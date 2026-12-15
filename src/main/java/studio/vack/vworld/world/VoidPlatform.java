package studio.vack.vworld.world;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.Configuration;
import org.bukkit.generator.ChunkGenerator.ChunkData;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;

/**
 * The starter platform VWorld places at {@code 0, y, 0} in every Void world, so
 * a freshly created world never leaves players falling into the void.
 *
 * <p>The platform is drawn while a chunk is generated, which keeps it correct on
 * Paper and Folia without touching a live chunk from the wrong thread. It can
 * also be filled into an already-loaded world; that path only writes into a
 * chunk slice that is still completely empty, so an existing build is never
 * overwritten.</p>
 */
public record VoidPlatform(boolean enabled, Material material, int y, int radius) {

    /** Upper bound for {@code settings.void-platform.radius}; keeps the platform near spawn. */
    public static final int MAX_RADIUS = 7;

    private static final Material DEFAULT_MATERIAL = Material.BEDROCK;

    public static VoidPlatform from(Configuration config) {
        Material chosen = Material.matchMaterial(
                config.getString("settings.void-platform.block", "BEDROCK"));
        if (chosen == null || !chosen.isBlock() || chosen.isAir()) {
            chosen = DEFAULT_MATERIAL;
        }
        int radius = Math.max(0, Math.min(config.getInt("settings.void-platform.radius", 1), MAX_RADIUS));
        int y = config.getInt("settings.void-platform.y", 59);
        boolean enabled = config.getBoolean("settings.void-platform.enabled", true);
        return new VoidPlatform(enabled, chosen, y, radius);
    }

    /** A platform that is never drawn, used by the no-argument generator. */
    public static VoidPlatform disabled() {
        return new VoidPlatform(false, DEFAULT_MATERIAL, 59, 1);
    }

    /** Y coordinate a player should stand on, immediately above the platform. */
    public int spawnY() {
        return y + 1;
    }

    /** Whether the block column at {@code x, z} belongs to the platform. */
    public boolean contains(int x, int z) {
        return Math.abs(x) <= radius && Math.abs(z) <= radius;
    }

    /**
     * Draws this platform's slice of a chunk that is currently being generated.
     * The coordinates passed by Bukkit are the chunk coordinates, while
     * {@link ChunkData#setBlock} expects chunk-local 0-15 values.
     */
    public void draw(ChunkData data, int chunkX, int chunkZ) {
        if (!enabled || y < data.getMinHeight() || y >= data.getMaxHeight()) {
            return;
        }
        for (int x = lowX(chunkX); x <= highX(chunkX); x++) {
            for (int z = lowZ(chunkZ); z <= highZ(chunkZ); z++) {
                data.setBlock(x & 0xF, y, z & 0xF, material);
            }
        }
    }

    /**
     * Ensures the platform exists in an already-loaded world. Each affected
     * chunk is handled on its owning region thread, and a chunk is only filled
     * when every platform block in it is still air: anything an operator built
     * over the platform area is left untouched.
     */
    public void ensure(JavaPlugin plugin, World world,
                       java.util.function.Consumer<io.papermc.paper.threadedregions.scheduler.ScheduledTask> taskTracker) {
        if (!enabled || y < world.getMinHeight() || y >= world.getMaxHeight()) {
            return;
        }
        int minChunkX = Math.floorDiv(-radius, 16);
        int maxChunkX = Math.floorDiv(radius, 16);
        int minChunkZ = Math.floorDiv(-radius, 16);
        int maxChunkZ = Math.floorDiv(radius, 16);
        for (int chunkX = minChunkX; chunkX <= maxChunkX; chunkX++) {
            for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++) {
                // RegionScheduler takes CHUNK coordinates, not block coordinates.
                int targetChunkX = chunkX;
                int targetChunkZ = chunkZ;
                io.papermc.paper.threadedregions.scheduler.ScheduledTask scheduled =
                        Bukkit.getRegionScheduler().run(plugin, world, targetChunkX, targetChunkZ, task -> {
                            try {
                                fillIfEmpty(world, targetChunkX, targetChunkZ);
                            } catch (RuntimeException failure) {
                                plugin.getLogger().log(java.util.logging.Level.WARNING,
                                        "Could not place the Void starter platform in chunk "
                                                + targetChunkX + "," + targetChunkZ
                                                + " of world '" + world.getName() + "'.",
                                        failure);
                            }
                        });
                if (taskTracker != null) {
                    taskTracker.accept(scheduled);
                }
            }
        }
    }

    /**
     * Lowers a spawn that floats high above the platform. Worlds created before
     * the platform existed keep their old spawn (for example y=90); entering
     * them would drop a player onto the platform from far above. The spawn is
     * only moved when it sits inside the platform column, the platform block is
     * present, and every block between the platform and the spawn is air, so a
     * build is never bypassed.
     */
    public void ensureSpawn(JavaPlugin plugin, World world,
                            java.util.function.Consumer<io.papermc.paper.threadedregions.scheduler.ScheduledTask> taskTracker) {
        if (!enabled || y < world.getMinHeight() || y >= world.getMaxHeight()) {
            return;
        }
        Location spawn = world.getSpawnLocation();
        if (spawn.getBlockY() <= spawnY() || !contains(spawn.getBlockX(), spawn.getBlockZ())) {
            return;
        }
        int chunkX = spawn.getBlockX() >> 4;
        int chunkZ = spawn.getBlockZ() >> 4;
        io.papermc.paper.threadedregions.scheduler.ScheduledTask scheduled =
                Bukkit.getRegionScheduler().run(plugin, world, chunkX, chunkZ, task -> {
                    try {
                        lowerSpawnIfFloating(plugin, world, spawn, taskTracker);
                    } catch (RuntimeException failure) {
                        plugin.getLogger().log(java.util.logging.Level.WARNING,
                                "Could not adjust the Void world spawn in '" + world.getName() + "'.", failure);
                    }
                });
        if (taskTracker != null) {
            taskTracker.accept(scheduled);
        }
    }

    private void lowerSpawnIfFloating(JavaPlugin plugin, World world, Location spawn,
                                      java.util.function.Consumer<io.papermc.paper.threadedregions.scheduler.ScheduledTask> taskTracker) {
        int spawnX = spawn.getBlockX();
        int spawnZ = spawn.getBlockZ();
        int currentY = spawn.getBlockY();
        if (currentY <= spawnY() || !contains(spawnX, spawnZ)) {
            return;
        }
        if (isEmpty(world.getBlockAt(spawnX, y, spawnZ).getType())) {
            // No platform under the spawn: moving down would only make it worse.
            return;
        }
        for (int blockY = y + 1; blockY < currentY; blockY++) {
            if (!isEmpty(world.getBlockAt(spawnX, blockY, spawnZ).getType())) {
                return;
            }
        }
        // The world spawn is level data owned by the global region, while the
        // block checks above must run on the region owning the spawn chunk.
        io.papermc.paper.threadedregions.scheduler.ScheduledTask scheduled =
                Bukkit.getGlobalRegionScheduler().run(plugin, task -> {
                    Location current = world.getSpawnLocation();
                    if (current.getBlockY() <= spawnY()
                            || !contains(current.getBlockX(), current.getBlockZ())) {
                        return;
                    }
                    world.setSpawnLocation(current.getBlockX(), spawnY(), current.getBlockZ(), current.getYaw());
                });
        if (taskTracker != null) {
            taskTracker.accept(scheduled);
        }
    }

    private void fillIfEmpty(World world, int chunkX, int chunkZ) {
        List<Block> targets = new ArrayList<>();
        for (int x = lowX(chunkX); x <= highX(chunkX); x++) {
            for (int z = lowZ(chunkZ); z <= highZ(chunkZ); z++) {
                Block block = world.getBlockAt(x, y, z);
                if (!isEmpty(block.getType())) {
                    return;
                }
                targets.add(block);
            }
        }
        for (Block block : targets) {
            block.setType(material, false);
        }
    }

    private int lowX(int chunkX) {
        return Math.max(chunkX << 4, -radius);
    }

    private int highX(int chunkX) {
        return Math.min((chunkX << 4) + 15, radius);
    }

    private int lowZ(int chunkZ) {
        return Math.max(chunkZ << 4, -radius);
    }

    private int highZ(int chunkZ) {
        return Math.min((chunkZ << 4) + 15, radius);
    }

    private static boolean isEmpty(Material type) {
        return type == Material.AIR || type == Material.CAVE_AIR || type == Material.VOID_AIR;
    }
}
