package studio.vack.vworld.world.folia;

import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.generator.BiomeProvider;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.generator.WorldInfo;
import org.bukkit.plugin.java.JavaPlugin;
import studio.vack.vworld.api.WorldKind;
import studio.vack.vworld.world.FlatWorldSettings;
import studio.vack.vworld.world.VoidPlatform;
import studio.vack.vworld.world.VoidWorldGenerator;
import studio.vack.vworld.world.WorldOperationException;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

/**
 * Version-locked Folia world bridge for Folia 26.1.2, 26.2 and 26.3.
 *
 * <p>Folia's public {@code CraftServer#createWorld}/{@code unloadWorld} methods
 * throw {@link UnsupportedOperationException}, so this bridge deliberately uses
 * reflection against the server's internal startup world-creation path. It is
 * not part of the public Paper API surface, is compiled only against the Bukkit
 * API, and refuses to run unless the detected Folia version is supported and every
 * required internal class is present. Paper execution never enters this class
 * through {@code WorldManager}'s Folia branch.</p>
 */
public final class FoliaWorldBridge {

    static volatile Boolean supported;

    private FoliaWorldBridge() {
    }

    /** Whether the reflective Folia 26.x bridge can be attempted on this server. */
    public static boolean isSupported() {
        Boolean cached = supported;
        if (cached != null) {
            return cached;
        }
        boolean result = detectSupported();
        supported = result;
        return result;
    }

    static boolean detectSupported() {
        try {
            String version = minecraftVersionId();
            if (!supportsVersion(version)) {
                return false;
            }
            clazz("org.bukkit.craftbukkit.CraftServer");
            clazz("io.papermc.paper.world.PaperWorldLoader");
            clazz("net.minecraft.server.MinecraftServer");
            clazz("net.minecraft.server.level.ServerLevel");
            clazz("io.papermc.paper.FeatureHooks");
            clazz("org.bukkit.craftbukkit.generator.CraftWorldInfo");
            return true;
        } catch (Throwable failure) {
            return false;
        }
    }

    /** Folia versions whose internal signatures this bridge has been verified against. */
    static boolean supportsVersion(String version) {
        if (version == null) {
            return false;
        }
        String trimmed = version.trim();
        // Whole-component matching: 26.20 or 26.30 must not match 26.2/26.3.
        return trimmed.matches("26\\.1\\.2(\\..*)?")
                || trimmed.matches("26\\.2(\\..*)?")
                || trimmed.matches("26\\.3(\\..*)?");
    }

    static String minecraftVersionId() {
        try {
            Class<?> buildInfoType = clazz("io.papermc.paper.ServerBuildInfo");
            Object buildInfo = invokeStatic(buildInfoType, "buildInfo");
            Object version = invoke(buildInfo, "minecraftVersionId");
            if (version != null) {
                return String.valueOf(version);
            }
        } catch (Throwable ignored) {
            // Fall through to the Bukkit version string below.
        }
        try {
            return Bukkit.getVersion();
        } catch (Throwable failure) {
            return null;
        }
    }

    /**
     * Creates a fresh dimension or loads an existing one through Folia's internal
     * startup path. Must be called on the global region thread.
     */
    public static World createOrLoad(String name, WorldKind kind, World.Environment environment,
                                     boolean mustCreate, VoidPlatform platform, Long seed) {
        if (!isSupported()) {
            throw new WorldOperationException(WorldOperationException.Code.UNSUPPORTED,
                    "Folia world bridge is only available on Folia 26.1.2, 26.2 and 26.3.");
        }
        if (environment == World.Environment.CUSTOM) {
            throw new WorldOperationException(WorldOperationException.Code.UNSUPPORTED,
                    "Folia bridge does not know the custom dimension key for '" + name + "'.");
        }
        try {
            return createOrLoadInternal(name, kind, environment, mustCreate, platform, seed);
        } catch (WorldOperationException failure) {
            throw failure;
        } catch (Throwable failure) {
            throw new WorldOperationException(WorldOperationException.Code.INITIALIZATION_FAILED,
                    "Folia world bridge failed for '" + name + "'.", unwrap(failure));
        }
    }

    static World createOrLoadInternal(String name, WorldKind kind, World.Environment environment,
                                              boolean mustCreate, VoidPlatform platform,
                                              Long requestedSeed) throws Exception {
        String dimensionName = dimensionPathName(name);
        if (dimensionName == null) {
            throw new WorldOperationException(WorldOperationException.Code.INVALID_NAME,
                    "World name cannot be used as a Folia dimension path.");
        }

        Object craftServer = Bukkit.getServer();
        Object console = invoke(craftServer, "getServer");
        Object allLevels = invoke(console, "getAllLevels");
        if (!(allLevels instanceof Iterable<?> iterable) || !iterable.iterator().hasNext()) {
            throw new WorldOperationException(WorldOperationException.Code.INITIALIZATION_FAILED,
                    "Cannot create worlds before the main level exists.");
        }

        Object storageSource = field(console, "storageSource");
        Object context = field(console, "worldLoaderContext");
        Object datapackDimensions = invoke(context, "datapackDimensions");
        Object datapackWorldgen = datapackWorldgenOf(context);
        Object registryAccess = invoke(console, "registryAccess");

        Class<?> registries = clazz("net.minecraft.core.registries.Registries");
        Object levelStemRegistryKey = staticField(registries, "LEVEL_STEM");
        Object levelStemRegistry = invoke(registryAccess, "lookupOrThrow", levelStemRegistryKey);
        Object actualStemKey = actualStemKey(environment);
        Object configuredStem = invoke(levelStemRegistry, "getValue", actualStemKey);
        if (configuredStem == null) {
            throw new WorldOperationException(WorldOperationException.Code.INITIALIZATION_FAILED,
                    "Missing level stem for environment " + environment + ".");
        }

        Object identifier = invokeStatic(clazz("net.minecraft.resources.Identifier"),
                "fromNamespaceAndPath", "minecraft", dimensionName);
        Object stemKey = invokeStatic(clazz("net.minecraft.resources.ResourceKey"),
                "create", levelStemRegistryKey, identifier);
        Object dimensionKey = dimensionKeyFor(stemKey);
        Path dimensionPath = (Path) invoke(storageSource, "getDimensionPath", dimensionKey);
        if (mustCreate && Files.isRegularFile(dimensionPath.resolve("level.dat"))) {
            throw new WorldOperationException(WorldOperationException.Code.FOLDER_EXISTS,
                    "World folder already exists.");
        }
        if (!mustCreate && !Files.isDirectory(dimensionPath)
                && Files.isDirectory(Bukkit.getWorldContainer().toPath().resolve(name))) {
            // A 1.21 world folder beside the main world: Paper converts it in
            // createWorld, which Folia does not support, so call it here.
            invokeStatic(clazz("io.papermc.paper.world.migration.WorldFolderMigration"),
                    "migrateApiWorld", storageSource, registryAccess, name, actualStemKey, dimensionKey);
        }
        if (!mustCreate && !Files.isDirectory(dimensionPath)) {
            throw new WorldOperationException(WorldOperationException.Code.FOLDER_MISSING,
                    "World folder does not exist.");
        }

        Object loadedWorldData = invokeStatic(clazz("io.papermc.paper.world.PaperWorldLoader"),
                "loadWorldData", console, dimensionKey, name);
        Object uuid = invoke(loadedWorldData, "uuid");
        if (uuid instanceof UUID worldUuid && Bukkit.getWorld(worldUuid) != null) {
            throw new WorldOperationException(WorldOperationException.Code.ALREADY_LOADED,
                    "World is already loaded.");
        }

        Object primaryLevelData = invoke(console, "getWorldData");
        Object genSettings = readExistingSettings(storageSource, dimensionKey, registryAccess);
        Object customStem;
        if (genSettings == null) {
            Object options = construct(clazz("net.minecraft.world.level.levelgen.WorldOptions"),
                    seedOrRandom(requestedSeed), kind.generatesStructures(), false);
            Object properties = worldDimensionData(kind);
            Object dimensions = invoke(properties, "create", datapackWorldgen);
            Object bakeRegistry = invoke(datapackDimensions, "lookupOrThrow", levelStemRegistryKey);
            Object complete = invoke(dimensions, "bake", bakeRegistry);
            Object completeRegistry = invoke(complete, "dimensions");
            customStem = invoke(completeRegistry, "getValue", actualStemKey);
            if (customStem == null) {
                customStem = configuredStem;
            }
            genSettings = construct(clazz("net.minecraft.world.level.levelgen.WorldGenSettings"),
                    options, dimensions);
        } else {
            Object dimensions = invoke(genSettings, "dimensions");
            Object stem = invoke(dimensions, "get", actualStemKey);
            Object stemValue = stem instanceof Optional<?> optional ? optional.orElse(null) : null;
            customStem = stemValue != null ? stemValue : configuredStem;
        }

        Object genOptions = invoke(genSettings, "options");
        long seed = ((Number) invoke(genOptions, "seed")).longValue();
        long biomeZoomSeed = ((Number) invokeStatic(
                clazz("net.minecraft.world.level.biome.BiomeManager"), "obfuscateSeed", seed)).longValue();

        Object dimensionType = invoke(invoke(customStem, "type"), "value");
        Object vanillaGenerator = invoke(customStem, "generator");
        Object featureFlags = invoke(primaryLevelData, "enabledFeatures");
        Object dimensionNamespacedKey = invokeStatic(
                clazz("org.bukkit.craftbukkit.util.CraftNamespacedKey"), "fromMinecraft",
                invoke(dimensionKey, "identifier"));
        Object worldInfo = construct(clazz("org.bukkit.craftbukkit.generator.CraftWorldInfo"),
                name, dimensionNamespacedKey, seed, featureFlags, environment,
                dimensionType, vanillaGenerator, registryAccess, uuid);

        ChunkGenerator chunkGenerator = null;
        BiomeProvider biomeProvider = null;
        if (kind == WorldKind.VOID) {
            VoidWorldGenerator generator = new VoidWorldGenerator(platform);
            chunkGenerator = generator;
            biomeProvider = generator.getDefaultBiomeProvider((WorldInfo) worldInfo);
        } else {
            chunkGenerator = (ChunkGenerator) invoke(craftServer, "getGenerator", name);
            biomeProvider = (BiomeProvider) invoke(craftServer, "getBiomeProvider", name);
            if (biomeProvider == null && chunkGenerator != null) {
                biomeProvider = chunkGenerator.getDefaultBiomeProvider((WorldInfo) worldInfo);
            }
        }

        Object savedDataStorage = newSavedDataStorage(console, storageSource, dimensionPath, genSettings, registryAccess);
        List<Object> spawners = environment == World.Environment.NORMAL
                ? createSpawners(savedDataStorage) : List.of();
        boolean debugWorld = Boolean.TRUE.equals(invoke(primaryLevelData, "isDebugWorld"));
        Object executor = field(console, "executor");

        Object serverLevel = construct(clazz("net.minecraft.server.level.ServerLevel"),
                console, executor, storageSource, genSettings, dimensionKey, customStem,
                debugWorld, biomeZoomSeed, spawners, true, actualStemKey, environment,
                chunkGenerator, biomeProvider, savedDataStorage, loadedWorldData);

        Object craftWorld = invoke(serverLevel, "getWorld");
        if (craftWorld == null || Bukkit.getWorld(name) == null) {
            throw new WorldOperationException(WorldOperationException.Code.INITIALIZATION_FAILED,
                    "Folia did not memoize the created world '" + name + "'.");
        }

        invoke(console, "addLevel", serverLevel);
        invoke(console, "initWorld", serverLevel, null);
        invoke(serverLevel, "setSpawnSettings", true);
        invokeStatic(clazz("io.papermc.paper.FeatureHooks"), "tickEntityManager", serverLevel);
        invoke(console, "prepareLevel", serverLevel);
        return (World) craftWorld;
    }

    static long seedOrRandom(Long seed) {
        return seed != null ? seed : ThreadLocalRandom.current().nextLong();
    }

    /** The server.properties style terrain choice: {@code flat} with its layers, or {@code normal}. */
    static Object worldDimensionData(WorldKind kind) throws Exception {
        boolean flat = kind == WorldKind.FLAT;
        Object settings = invokeStatic(clazz("com.google.gson.JsonParser"), "parseString",
                flat ? FlatWorldSettings.JSON : "{}");
        return construct(clazz("net.minecraft.server.dedicated.DedicatedServerProperties$WorldDimensionData"),
                settings, flat ? "flat" : "normal");
    }

    /**
     * Fails when a player is in the world or on the way into it. Folia removes a
     * teleporting player from the old world first and parks it in the target's
     * pending teleports while chunks load, so the player list alone is not
     * enough. Closing the world then would freeze that player.
     */
    static void requireVacant(World world, Object handle) throws Exception {
        boolean occupied = !world.getPlayers().isEmpty();
        if (!occupied) {
            java.util.Collection<?> pending = (java.util.Collection<?>) field(handle, "pendingTeleports");
            synchronized (pending) {
                occupied = !pending.isEmpty();
            }
        }
        if (occupied) {
            throw new WorldOperationException(WorldOperationException.Code.WORLD_HAS_PLAYERS,
                    "World still contains players.");
        }
    }

    /**
     * Resolves the Level dimension key for a stem key. Folia 26.1.2 exposes
     * {@code PaperWorldLoader.dimensionKey}; 26.2/26.3 moved the conversion to
     * {@code Registries.levelStemToLevel}.
     */
    static Object dimensionKeyFor(Object stemKey) throws Exception {
        try {
            return invokeStatic(clazz("io.papermc.paper.world.PaperWorldLoader"), "dimensionKey", stemKey);
        } catch (NoSuchMethodException missing) {
            return invokeStatic(clazz("net.minecraft.core.registries.Registries"),
                    "levelStemToLevel", stemKey);
        }
    }

    /** 26.3 renamed the accessor to {@code datapackWorldRegistries()}. */
    static Object datapackWorldgenOf(Object context) throws Exception {
        try {
            return invoke(context, "datapackWorldgen");
        } catch (NoSuchMethodException missing) {
            return invoke(context, "datapackWorldRegistries");
        }
    }

    static Object readExistingSettings(Object storageSource, Object dimensionKey,
                                               Object registryAccess) throws Exception {
        Object type = staticField(clazz("net.minecraft.world.level.levelgen.WorldGenSettings"), "TYPE");
        Object result = invokeStatic(clazz("net.minecraft.world.level.storage.LevelStorageSource"),
                "readExistingSavedData", storageSource, dimensionKey, registryAccess, type);
        Object optional = invoke(result, "result");
        return optional instanceof Optional<?> present ? present.orElse(null) : null;
    }

    static Object newSavedDataStorage(Object console, Object storageSource, Path dimensionPath,
                                              Object genSettings, Object registryAccess) throws Exception {
        Object levelResourceData = staticField(clazz("net.minecraft.world.level.storage.LevelResource"), "DATA");
        String dataId = String.valueOf(invoke(levelResourceData, "id"));
        Object fixer = invoke(console, "getFixerUpper");
        Object savedDataStorage = construct(clazz("net.minecraft.world.level.storage.SavedDataStorage"),
                dimensionPath.resolve(dataId), fixer, registryAccess);
        Object copy = construct(clazz("net.minecraft.world.level.levelgen.WorldGenSettings"),
                invoke(genSettings, "options"), invoke(genSettings, "dimensions"));
        invoke(savedDataStorage, "set",
                staticField(clazz("net.minecraft.world.level.levelgen.WorldGenSettings"), "TYPE"), copy);
        return savedDataStorage;
    }

    static List<Object> createSpawners(Object savedDataStorage) throws Exception {
        List<Object> spawners = new ArrayList<>(5);
        spawners.add(construct(clazz("net.minecraft.world.level.levelgen.PhantomSpawner")));
        spawners.add(construct(clazz("net.minecraft.world.level.levelgen.PatrolSpawner")));
        spawners.add(construct(clazz("net.minecraft.world.entity.npc.CatSpawner")));
        spawners.add(construct(clazz("net.minecraft.world.entity.ai.village.VillageSiege")));
        spawners.add(construct(clazz("net.minecraft.world.entity.npc.wanderingtrader.WanderingTraderSpawner"),
                savedDataStorage));
        return spawners;
    }

    static Object actualStemKey(World.Environment environment) throws Exception {
        Class<?> levelStem = clazz("net.minecraft.world.level.dimension.LevelStem");
        return switch (environment) {
            case NETHER -> staticField(levelStem, "NETHER");
            case THE_END -> staticField(levelStem, "END");
            default -> staticField(levelStem, "OVERWORLD");
        };
    }

    static String dimensionPathName(String name) {
        if (name == null) {
            return null;
        }
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.matches("[a-z0-9_.-]+") ? lower : null;
    }

    /**
     * Closes a world without saving it, to roll back a failed creation. Any
     * other unload must use {@link #unloadAsync(JavaPlugin, World, boolean)}:
     * waiting for region saves on the global thread can deadlock the server.
     */
    public static boolean discard(World world) {
        if (!isSupported()) {
            throw new WorldOperationException(WorldOperationException.Code.UNSUPPORTED,
                    "Folia world bridge is only available on Folia 26.1.2, 26.2 and 26.3.");
        }
        try {
            return discardInternal(world);
        } catch (WorldOperationException failure) {
            throw failure;
        } catch (Throwable failure) {
            throw new WorldOperationException(WorldOperationException.Code.INITIALIZATION_FAILED,
                    "Folia world unload failed for '" + world.getName() + "'.", unwrap(failure));
        }
    }

    private static boolean discardInternal(World world) throws Exception {
        Object craftServer = Bukkit.getServer();
        Object console = invoke(craftServer, "getServer");
        Object handle = invoke(world, "getHandle");

        Object dimensionKey = invoke(handle, "dimension");
        String dimensionId = String.valueOf(invoke(invoke(dimensionKey, "identifier"), "toString"));
        if (dimensionId.equals("minecraft:overworld")) {
            return false;
        }

        org.bukkit.event.world.WorldUnloadEvent event = new org.bukkit.event.world.WorldUnloadEvent(world);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            return false;
        }

        closeLevel(craftServer, console, handle, world, false);
        return Bukkit.getWorld(world.getName()) == null;
    }

    /**
     * Unloads a bridge-created world without ever blocking a tick thread:
     * regions save on their own threads, the Moonrise flush runs on the async
     * scheduler, and only the final close/remove step returns to the global
     * region. Must be called from the global region thread.
     */
    public static CompletableFuture<Boolean> unloadAsync(JavaPlugin plugin, World world, boolean save) {
        if (!isSupported()) {
            return CompletableFuture.failedFuture(new WorldOperationException(
                    WorldOperationException.Code.UNSUPPORTED,
                    "Folia world bridge is only available on Folia 26.1.2, 26.2 and 26.3."));
        }
        CompletableFuture<Boolean> result = new CompletableFuture<>();
        Bukkit.getGlobalRegionScheduler().run(plugin, task -> beginUnloadAsync(plugin, world, save, result));
        return result;
    }

    private static void beginUnloadAsync(JavaPlugin plugin, World world, boolean save,
                                         CompletableFuture<Boolean> result) {
        final Object craftServer;
        final Object console;
        final Object handle;
        try {
            craftServer = Bukkit.getServer();
            console = invoke(craftServer, "getServer");
            handle = invoke(world, "getHandle");

            Object dimensionKey = invoke(handle, "dimension");
            String dimensionId = String.valueOf(invoke(invoke(dimensionKey, "identifier"), "toString"));
            if (dimensionId.equals("minecraft:overworld")) {
                result.complete(false);
                return;
            }
            requireVacant(world, handle);

            org.bukkit.event.world.WorldUnloadEvent event = new org.bukkit.event.world.WorldUnloadEvent(world);
            Bukkit.getPluginManager().callEvent(event);
            if (event.isCancelled()) {
                result.complete(false);
                return;
            }
        } catch (Throwable failure) {
            result.completeExceptionally(failedUnload(world, failure));
            return;
        }

        CompletableFuture<Void> saving = save
                ? saveWorldAsync(plugin, world, handle)
                        .thenCompose(ignored -> saveLevelDataAsync(plugin, handle, world))
                : CompletableFuture.completedFuture(null);
        saving.whenComplete((ignored, error) -> Bukkit.getGlobalRegionScheduler().run(plugin, closeTask -> {
            try {
                if (error != null) {
                    throw unwrap(error);
                }
                // Saving took several ticks; someone may have entered since.
                requireVacant(world, handle);
                closeLevel(craftServer, console, handle, world, save);
                result.complete(Bukkit.getWorld(world.getName()) == null);
            } catch (Throwable failure) {
                result.completeExceptionally(failedUnload(world, failure));
            }
        }));
    }

    private static WorldOperationException failedUnload(World world, Throwable failure) {
        if (unwrap(failure) instanceof WorldOperationException operation) {
            return operation;
        }
        return new WorldOperationException(WorldOperationException.Code.INITIALIZATION_FAILED,
                "Folia world unload failed for '" + world.getName() + "'.", unwrap(failure));
    }

    /** Final unload steps; every call here must run on the global region thread. */
    static void closeLevel(Object craftServer, Object console, Object handle, World world, boolean save)
            throws Exception {
        markNonSchedulable(handle);
        Object chunkSource = invoke(handle, "getChunkSource");
        invoke(chunkSource, "close", false);
        invokeStatic(clazz("io.papermc.paper.FeatureHooks"), "closeEntityManager", handle, save);

        Object worldsMap = field(craftServer, "worlds");
        if (worldsMap instanceof Map<?, ?> map) {
            map.remove(world.getName().toLowerCase(Locale.ROOT));
        }
        invoke(console, "removeLevel", handle);
        markNonSchedulable(handle);
    }

    /** ChunkPos exposes x()/z() accessors on newer lines and public fields on older ones. */
    static int chunkCoord(Object center, String axis) throws Exception {
        try {
            return ((Number) invoke(center, axis)).intValue();
        } catch (NoSuchMethodException missing) {
            return ((Number) field(center, axis)).intValue();
        }
    }

    /**
     * Saves every region of a bridge-created world without blocking the caller.
     * Region saves run on their owning region threads and the Moonrise flush
     * runs on the async scheduler; the returned future completes afterwards.
     * Must be called from the global region thread.
     */
    static CompletableFuture<Void> saveWorldAsync(JavaPlugin plugin, World world, Object handle) {
        List<CompletableFuture<?>> futures = new ArrayList<>();
        final Object chunkSource;
        try {
            chunkSource = invoke(handle, "getChunkSource");
            Object regioniser = field(handle, "regioniser");
            invoke(regioniser, "computeForAllRegionsUnsynchronised", (Consumer<Object>) region -> {
                CompletableFuture<Void> future = new CompletableFuture<>();
                futures.add(future);
                try {
                    Object center = invoke(region, "getCenterChunk");
                    if (center == null) {
                        future.complete(null);
                        return;
                    }
                    int x = chunkCoord(center, "x");
                    int z = chunkCoord(center, "z");
                    Bukkit.getRegionScheduler().run(plugin, world, x, z, task -> {
                        try {
                            invoke(chunkSource, "save", false);
                            future.complete(null);
                        } catch (Throwable failure) {
                            future.completeExceptionally(unwrap(failure));
                        }
                    });
                } catch (Throwable failure) {
                    future.completeExceptionally(unwrap(failure));
                }
            });
        } catch (Throwable failure) {
            return CompletableFuture.failedFuture(unwrap(failure));
        }

        CompletableFuture<Void> flushed = new CompletableFuture<>();
        CompletableFuture.allOf(futures.toArray(new CompletableFuture<?>[0]))
                .whenComplete((ignored, error) -> {
                    if (error != null) {
                        flushed.completeExceptionally(unwrap(error));
                        return;
                    }
                    Bukkit.getAsyncScheduler().runNow(plugin, task -> {
                        try {
                            Class<?> io = clazz("ca.spottedleaf.moonrise.patches.chunk_system.io.MoonriseRegionFileIO");
                            invokeStatic(io, "flush", handle);
                            invokeStatic(io, "flushRegionStorages", handle);
                            flushed.complete(null);
                        } catch (Throwable failure) {
                            flushed.completeExceptionally(unwrap(failure));
                        }
                    });
                });
        return flushed;
    }

    /**
     * Persists level data (the Paper PDC and every scheduled .dat save) on the
     * global region thread and completes when the storage save finishes. The
     * returned future never blocks the thread that starts it.
     */
    static CompletableFuture<Void> saveLevelDataAsync(JavaPlugin plugin, Object handle, World world) {
        CompletableFuture<Void> result = new CompletableFuture<>();
        Bukkit.getGlobalRegionScheduler().run(plugin, task -> {
            try {
                Object chunkSource = invoke(handle, "getChunkSource");
                Object storage = invoke(chunkSource, "getDataStorage");
                Object type = staticField(clazz("io.papermc.paper.world.saveddata.PaperWorldPDC"), "TYPE");
                Object pdc = invoke(storage, "computeIfAbsent", type);
                invoke(pdc, "setFrom", world.getPersistentDataContainer());
                Object scheduled = invoke(storage, "scheduleSave");
                if (scheduled instanceof CompletableFuture<?> future) {
                    future.whenComplete((ignored, error) -> {
                        if (error != null) {
                            result.completeExceptionally(unwrap(error));
                        } else {
                            result.complete(null);
                        }
                    });
                } else {
                    result.complete(null);
                }
            } catch (Throwable failure) {
                result.completeExceptionally(unwrap(failure));
            }
        });
        return result;
    }

    static void markNonSchedulable(Object handle) throws Exception {
        Object regioniser = field(handle, "regioniser");
        invoke(regioniser, "computeForAllRegionsUnsynchronised", (Consumer<Object>) region -> {
            try {
                Object data = invoke(region, "getData");
                if (field(data, "world") == handle) {
                    invoke(invoke(data, "getRegionSchedulingHandle"), "markNonSchedulable");
                }
            } catch (Exception failure) {
                throw new BridgeFailure(failure);
            }
        });
    }

    static final class BridgeFailure extends RuntimeException {
        private static final long serialVersionUID = 1L;

        private BridgeFailure(Throwable cause) {
            super(cause);
        }
    }

    static Throwable unwrap(Throwable failure) {
        Throwable current = failure;
        while ((current instanceof InvocationTargetException || current instanceof BridgeFailure)
                && current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return current;
    }

    static Class<?> clazz(String name) throws ReflectiveOperationException {
        ClassLoader loader = Bukkit.getServer().getClass().getClassLoader();
        return Class.forName(name, false, loader);
    }

    static Object invoke(Object target, String name, Object... args) throws Exception {
        Method method = findMethod(target.getClass(), name, args, false);
        method.setAccessible(true);
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException failure) {
            throw propagate(failure.getCause());
        }
    }

    static Object invokeStatic(Class<?> type, String name, Object... args) throws Exception {
        Method method = findMethod(type, name, args, true);
        method.setAccessible(true);
        try {
            return method.invoke(null, args);
        } catch (InvocationTargetException failure) {
            throw propagate(failure.getCause());
        }
    }

    static Exception propagate(Throwable cause) throws Exception {
        if (cause instanceof Exception exception) {
            return exception;
        }
        if (cause instanceof Error error) {
            throw error;
        }
        return new BridgeFailure(cause);
    }

    static Object construct(Class<?> type, Object... args) throws Exception {
        Constructor<?> constructor = findConstructor(type, args);
        constructor.setAccessible(true);
        try {
            return constructor.newInstance(args);
        } catch (InvocationTargetException failure) {
            throw propagate(failure.getCause());
        }
    }

    static Method findMethod(Class<?> type, String name, Object[] args, boolean wantStatic)
            throws NoSuchMethodException {
        List<Method> candidates = new ArrayList<>();
        candidates.addAll(Arrays.asList(type.getMethods()));
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            candidates.addAll(Arrays.asList(current.getDeclaredMethods()));
        }
        for (Method method : candidates) {
            if (!method.getName().equals(name) || method.getParameterCount() != args.length) {
                continue;
            }
            if (wantStatic != Modifier.isStatic(method.getModifiers())) {
                continue;
            }
            if (matches(method.getParameterTypes(), args)) {
                return method;
            }
        }
        throw new NoSuchMethodException(type.getName() + "#" + name);
    }

    static Constructor<?> findConstructor(Class<?> type, Object[] args) throws NoSuchMethodException {
        for (Constructor<?> constructor : type.getDeclaredConstructors()) {
            if (constructor.getParameterCount() == args.length && matches(constructor.getParameterTypes(), args)) {
                return constructor;
            }
        }
        throw new NoSuchMethodException(type.getName() + "#<init>");
    }

    static Object field(Object target, String name) throws Exception {
        Field found = findField(target.getClass(), name);
        found.setAccessible(true);
        return found.get(target);
    }

    static Object staticField(Class<?> type, String name) throws Exception {
        Field found = findField(type, name);
        found.setAccessible(true);
        return found.get(null);
    }

    static Field findField(Class<?> type, String name) throws NoSuchFieldException {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            try {
                return current.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) {
                // Continue up the hierarchy.
            }
        }
        return type.getField(name);
    }

    static boolean matches(Class<?>[] parameterTypes, Object[] args) {
        for (int index = 0; index < parameterTypes.length; index++) {
            Class<?> parameter = parameterTypes[index];
            Object arg = args[index];
            if (arg == null) {
                if (parameter.isPrimitive()) {
                    return false;
                }
                continue;
            }
            if (parameter.isPrimitive()) {
                if (wrapper(parameter) != arg.getClass()) {
                    return false;
                }
            } else if (!parameter.isAssignableFrom(arg.getClass())) {
                return false;
            }
        }
        return true;
    }

    static Class<?> wrapper(Class<?> primitive) {
        if (primitive == boolean.class) return Boolean.class;
        if (primitive == byte.class) return Byte.class;
        if (primitive == short.class) return Short.class;
        if (primitive == int.class) return Integer.class;
        if (primitive == long.class) return Long.class;
        if (primitive == float.class) return Float.class;
        if (primitive == double.class) return Double.class;
        if (primitive == char.class) return Character.class;
        return primitive;
    }
}
