package studio.vack.vworld.world;

import org.bukkit.block.Biome;
import org.bukkit.generator.BiomeProvider;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.generator.WorldInfo;
import org.bukkit.HeightMap;

import java.util.List;
import java.util.Objects;
import java.util.Random;

/**
 * Thread-safe, dependency-free empty world generator.
 * All vanilla terrain stages are disabled and the biome is consistently plains.
 * A configurable starter platform is drawn around the world origin so a new
 * Void world is safe to spawn in.
 */
public final class VoidWorldGenerator extends ChunkGenerator {

    private static final BiomeProvider BIOME_PROVIDER = new BiomeProvider() {
        @Override
        public Biome getBiome(WorldInfo worldInfo, int x, int y, int z) {
            return Biome.PLAINS;
        }

        @Override
        public List<Biome> getBiomes(WorldInfo worldInfo) {
            return List.of(Biome.PLAINS);
        }
    };

    private final VoidPlatform platform;

    /** A completely empty world, without a starter platform. */
    public VoidWorldGenerator() {
        this(VoidPlatform.disabled());
    }

    public VoidWorldGenerator(VoidPlatform platform) {
        this.platform = Objects.requireNonNull(platform, "platform");
    }

    @Override
    public BiomeProvider getDefaultBiomeProvider(WorldInfo worldInfo) {
        return BIOME_PROVIDER;
    }

    @Override
    public boolean shouldGenerateNoise() {
        return false;
    }

    @Override
    public boolean shouldGenerateSurface() {
        return false;
    }

    @Override
    public boolean shouldGenerateCaves() {
        return false;
    }

    @Override
    public boolean shouldGenerateDecorations() {
        return false;
    }

    @Override
    public boolean shouldGenerateMobs() {
        return false;
    }

    @Override
    public boolean shouldGenerateStructures() {
        return false;
    }

    @Override
    public int getBaseHeight(WorldInfo worldInfo, Random random, int x, int z, HeightMap heightMap) {
        return worldInfo.getMinHeight();
    }

    @Override
    public void generateNoise(WorldInfo worldInfo, Random random, int chunkX, int chunkZ, ChunkData chunkData) {
        // Intentionally empty: a VWorld Void chunk contains no terrain blocks.
    }

    @Override
    public void generateSurface(WorldInfo worldInfo, Random random, int chunkX, int chunkZ, ChunkData chunkData) {
        platform.draw(chunkData, chunkX, chunkZ);
    }

    @Override
    public void generateBedrock(WorldInfo worldInfo, Random random, int chunkX, int chunkZ, ChunkData chunkData) {
        // Intentionally empty; the starter platform is the only floor.
    }

    @Override
    public void generateCaves(WorldInfo worldInfo, Random random, int chunkX, int chunkZ, ChunkData chunkData) {
        // Intentionally empty.
    }

}
