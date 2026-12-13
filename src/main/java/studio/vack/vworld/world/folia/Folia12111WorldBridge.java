package studio.vack.vworld.world.folia;

import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.generator.BiomeProvider;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.generator.WorldInfo;
import org.bukkit.plugin.java.JavaPlugin;
import studio.vack.vworld.api.WorldKind;
import studio.vack.vworld.world.VoidPlatform;
import studio.vack.vworld.world.VoidWorldGenerator;
import studio.vack.vworld.world.WorldOperationException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BooleanSupplier;

/**
 * Experimental pre-26 Folia counterpart of {@link FoliaWorldBridge}
 * (Folia 1.21.4, 1.21.5, 1.21.6, 1.21.8 and 1.21.11).
 *
 * <p>These server lines predate the 26.x world-loader rework: worlds are
 * built around a per-world {@code PrimaryLevelData}, a per-world storage access
 * rooted at {@code <container>/<name>}. The 1.21.11 line additionally has a
 * {@code PaperWorldLoader}; older lines read existing level data straight from
 * the storage access, and their {@code ServerLevel} constructor takes a
 * {@code ChunkProgressListener}. This bridge rebuilds that path reflectively
 * (mirroring Paper's own runtime world creation on each line) and then applies
 * the same Folia steps as the 26.x bridge: entity-manager ticking on create,
 * and per-region save plus region-scheduling shutdown on unload. Every
 * reflective step fails closed with an initialization error instead of guessing.</p>
 */
public final class Folia12111WorldBridge {

    private static volatile Boolean supported;

    private Folia12111WorldBridge() {
    }

    /** Whether this reflective bridge can be attempted on this server. */
    public static boolean isSupported() {
        Boolean cached = supported;
        if (cached != null) {
            return cached;
        }
        boolean result = detectSupported();
        supported = result;
        return result;
    }

    private static boolean detectSupported() {
        try {
            String version = FoliaWorldBridge.minecraftVersionId();
            if (!supportsVersion(version)) {
                return false;
            }
            FoliaWorldBridge.clazz("net.minecraft.server.level.ServerLevel");
            FoliaWorldBridge.clazz("io.papermc.paper.FeatureHooks");
            FoliaWorldBridge.clazz("org.bukkit.craftbukkit.generator.CraftWorldInfo");
            FoliaWorldBridge.clazz("net.minecraft.world.level.storage.DimensionDataStorage");
            return true;
        } catch (Throwable failure) {
            return false;
        }
    }

    /** Folia 1.21.x versions whose internal signatures this bridge has been verified against. */
    static boolean supportsVersion(String version) {
        if (version == null) {
            return false;
        }
        // Whole-component matching: 1.21.40 must not match 1.21.4.
        return version.trim().matches("1\\.21\\.(4|5|6|8|11)([.-].*)?");
    }

    private static boolean is12111() {
        String version = FoliaWorldBridge.minecraftVersionId();
        return version != null && version.contains("1.21.11");
    }

    private static volatile Class<?> idClassCache;

    /** {@code Identifier} on 1.21.11, {@code ResourceLocation} on older 1.21.x lines. */
    private static Class<?> idClass() throws Exception {
        Class<?> cached = idClassCache;
        if (cached != null) {
            return cached;
        }
        try {
            cached = FoliaWorldBridge.clazz("net.minecraft.resources.Identifier");
        } catch (ReflectiveOperationException missing) {
            cached = FoliaWorldBridge.clazz("net.minecraft.resources.ResourceLocation");
        }
        idClassCache = cached;
        return cached;
    }

    private static volatile Class<?> gameRulesClassCache;

    /** Registry-style GameRules on 1.21.11, legacy-package GameRules on older lines. */
    private static Class<?> gameRulesClass() throws Exception {
        Class<?> cached = gameRulesClassCache;
        if (cached != null) {
            return cached;
        }
        try {
            cached = FoliaWorldBridge.clazz("net.minecraft.world.level.gamerules.GameRules");
        } catch (ReflectiveOperationException missing) {
            cached = FoliaWorldBridge.clazz("net.minecraft.world.level.GameRules");
        }
        gameRulesClassCache = cached;
        return cached;
    }

    /**
     * Creates a fresh world or loads an existing folder through Folia 1.21.x's
     * internal world-construction path. Must be called on the global region thread.
     */
    public static World createOrLoad(String name, WorldKind kind, World.Environment environment,
                                     boolean generateStructures, boolean mustCreate, VoidPlatform platform) {
        if (!isSupported()) {
            throw new WorldOperationException(WorldOperationException.Code.UNSUPPORTED,
                    "Experimental Folia 1.21.x world bridge is not available on this server.");
        }
        if (environment == World.Environment.CUSTOM) {
            throw new WorldOperationException(WorldOperationException.Code.UNSUPPORTED,
                    "Experimental Folia bridge does not know the custom dimension key for '" + name + "'.");
        }
        try {
            return createOrLoadInternal(name, kind, environment, generateStructures, mustCreate, platform);
        } catch (WorldOperationException failure) {
            throw failure;
        } catch (Throwable failure) {
            throw new WorldOperationException(WorldOperationException.Code.INITIALIZATION_FAILED,
                    "Experimental Folia 1.21.x world bridge failed for '" + name + "'.",
                    FoliaWorldBridge.unwrap(failure));
        }
    }

    private static World createOrLoadInternal(String name, WorldKind kind, World.Environment environment,
                                              boolean generateStructures, boolean mustCreate,
                                              VoidPlatform platform) throws Exception {
        String dimensionName = FoliaWorldBridge.dimensionPathName(name);
        if (dimensionName == null) {
            throw new WorldOperationException(WorldOperationException.Code.INVALID_NAME,
                    "World name cannot be used as a Folia dimension path.");
        }

        Object craftServer = Bukkit.getServer();
        Object console = FoliaWorldBridge.invoke(craftServer, "getServer");
        Object allLevels = FoliaWorldBridge.invoke(console, "getAllLevels");
        if (!(allLevels instanceof Iterable<?> iterable) || !iterable.iterator().hasNext()) {
            throw new WorldOperationException(WorldOperationException.Code.INITIALIZATION_FAILED,
                    "Cannot create worlds before the main level exists.");
        }

        Path container = Bukkit.getWorldContainer().toPath().toAbsolutePath().normalize();
        Path expectedFolder = container.resolve(name).normalize();
        if (!expectedFolder.startsWith(container) || expectedFolder.equals(container)) {
            throw new WorldOperationException(WorldOperationException.Code.INVALID_NAME,
                    "World path is not valid.");
        }
        if (mustCreate && Files.isRegularFile(expectedFolder.resolve("level.dat"))) {
            throw new WorldOperationException(WorldOperationException.Code.FOLDER_EXISTS,
                    "World folder already exists.");
        }
        if (!mustCreate && !Files.isDirectory(expectedFolder)) {
            throw new WorldOperationException(WorldOperationException.Code.FOLDER_MISSING,
                    "World folder does not exist.");
        }

        Object context = worldLoaderContext(console);
        Object datapackDimensions = FoliaWorldBridge.invoke(context, "datapackDimensions");
        Object datapackWorldgen = FoliaWorldBridge.invoke(context, "datapackWorldgen");
        Object dataConfiguration = FoliaWorldBridge.invoke(context, "dataConfiguration");
        Object registryAccess = FoliaWorldBridge.invoke(console, "registryAccess");

        Class<?> registries = FoliaWorldBridge.clazz("net.minecraft.core.registries.Registries");
        Object levelStemRegistryKey = FoliaWorldBridge.staticField(registries, "LEVEL_STEM");
        Object dimensionRegistryKey = FoliaWorldBridge.staticField(registries, "DIMENSION");
        Object stemRegistry = FoliaWorldBridge.invoke(datapackDimensions, "lookupOrThrow", levelStemRegistryKey);
        Object actualStemKey = actualStemKey(environment);
        Object configuredStem = FoliaWorldBridge.invoke(stemRegistry, "getValue", actualStemKey);
        if (configuredStem == null) {
            // The datapack-dimensions registry may hold only datapack stems on
            // this version; fall back to the server's merged frozen registry.
            Object mainStemRegistry = FoliaWorldBridge.invoke(registryAccess, "lookupOrThrow", levelStemRegistryKey);
            configuredStem = FoliaWorldBridge.invoke(mainStemRegistry, "getValue", actualStemKey);
        }
        if (configuredStem == null) {
            throw new WorldOperationException(WorldOperationException.Code.INITIALIZATION_FAILED,
                    "Missing level stem for environment " + environment + ".");
        }

        Object identifier = FoliaWorldBridge.invokeStatic(idClass(),
                "fromNamespaceAndPath", "minecraft", dimensionName);
        Object dimensionKey = FoliaWorldBridge.invokeStatic(
                FoliaWorldBridge.clazz("net.minecraft.resources.ResourceKey"),
                "create", dimensionRegistryKey, identifier);

        Object storageSource = FoliaWorldBridge.invokeStatic(
                FoliaWorldBridge.clazz("net.minecraft.world.level.storage.LevelStorageSource"),
                "createDefault", container);
        Object storageAccess = FoliaWorldBridge.invoke(storageSource, "validateAndCreateAccess", name, actualStemKey);
        boolean success = false;
        try {
            Object primaryData = null;
            Object complete = null;
            if (is12111()) {
                Object levelDataResult = FoliaWorldBridge.invokeStatic(
                        FoliaWorldBridge.clazz("io.papermc.paper.world.PaperWorldLoader"),
                        "getLevelData", storageAccess);
                Object dataTag = FoliaWorldBridge.invoke(levelDataResult, "dataTag");
                if (Boolean.TRUE.equals(FoliaWorldBridge.invoke(levelDataResult, "fatalError"))) {
                    throw new WorldOperationException(WorldOperationException.Code.INITIALIZATION_FAILED,
                            "Existing world data for '" + name + "' could not be read.");
                }
                if (dataTag != null) {
                    Object loaded = FoliaWorldBridge.invokeStatic(
                            FoliaWorldBridge.clazz("net.minecraft.world.level.storage.LevelStorageSource"),
                            "getLevelDataAndDimensions", dataTag, dataConfiguration, stemRegistry, datapackWorldgen);
                    primaryData = FoliaWorldBridge.invoke(loaded, "worldData");
                    complete = FoliaWorldBridge.invoke(loaded, "dimensions");
                }
            } else if (Boolean.TRUE.equals(FoliaWorldBridge.invoke(storageAccess, "hasWorldData"))) {
                // Pre-1.21.11 lines read existing data straight from the storage
                // access, with summary compatibility checks and a fallback tag.
                Object dataTag;
                Object summary;
                try {
                    dataTag = FoliaWorldBridge.invoke(storageAccess, "getDataTag");
                    summary = FoliaWorldBridge.invoke(storageAccess, "getSummary", dataTag);
                } catch (Throwable firstFailure) {
                    dataTag = FoliaWorldBridge.invoke(storageAccess, "getDataTagFallback");
                    FoliaWorldBridge.invoke(storageAccess, "restoreLevelDataFromOld");
                    summary = FoliaWorldBridge.invoke(storageAccess, "getSummary", dataTag);
                }
                if (summary != null) {
                    if (Boolean.TRUE.equals(FoliaWorldBridge.invoke(summary, "requiresManualConversion"))) {
                        throw new WorldOperationException(WorldOperationException.Code.INITIALIZATION_FAILED,
                                "World '" + name + "' must be opened in an older version to be safely converted.");
                    }
                    if (Boolean.FALSE.equals(FoliaWorldBridge.invoke(summary, "isCompatible"))) {
                        throw new WorldOperationException(WorldOperationException.Code.INITIALIZATION_FAILED,
                                "World '" + name + "' was created by an incompatible version.");
                    }
                }
                Object loaded = FoliaWorldBridge.invokeStatic(
                        FoliaWorldBridge.clazz("net.minecraft.world.level.storage.LevelStorageSource"),
                        "getLevelDataAndDimensions", dataTag, dataConfiguration, stemRegistry, datapackWorldgen);
                primaryData = FoliaWorldBridge.invoke(loaded, "worldData");
                complete = FoliaWorldBridge.invoke(loaded, "dimensions");
                applyPrimaryMetadata(primaryData, complete, name);
            }
            if (primaryData == null || complete == null) {
                BuiltData built = buildPrimaryData(name, generateStructures, dataConfiguration,
                        datapackWorldgen, stemRegistry);
                primaryData = built.primaryData();
                complete = built.complete();
            }

            Object optionsSet = FoliaWorldBridge.field(console, "options");
            if (Boolean.TRUE.equals(FoliaWorldBridge.invoke(optionsSet, "has", "forceUpgrade"))) {
                Object completeRegistry = FoliaWorldBridge.invoke(complete, "dimensionsRegistryAccess");
                FoliaWorldBridge.invokeStatic(FoliaWorldBridge.clazz("net.minecraft.server.Main"),
                        "forceUpgrade", storageAccess, primaryData,
                        FoliaWorldBridge.invoke(console, "getFixerUpper"),
                        FoliaWorldBridge.invoke(optionsSet, "has", "eraseCache"),
                        (BooleanSupplier) () -> true, completeRegistry,
                        FoliaWorldBridge.invoke(optionsSet, "has", "recreateRegionFiles"));
            }

            Object stem = FoliaWorldBridge.invoke(FoliaWorldBridge.invoke(complete, "dimensions"),
                    "getValue", actualStemKey);
            if (stem == null) {
                stem = configuredStem;
            }

            long seed = ((Number) FoliaWorldBridge.invoke(
                    FoliaWorldBridge.invoke(primaryData, "worldGenOptions"), "seed")).longValue();
            long biomeZoomSeed = ((Number) FoliaWorldBridge.invokeStatic(
                    FoliaWorldBridge.clazz("net.minecraft.world.level.biome.BiomeManager"),
                    "obfuscateSeed", seed)).longValue();

            Object worldInfo = FoliaWorldBridge.construct(
                    FoliaWorldBridge.clazz("org.bukkit.craftbukkit.generator.CraftWorldInfo"),
                    primaryData, storageAccess, environment,
                    FoliaWorldBridge.invoke(FoliaWorldBridge.invoke(stem, "type"), "value"),
                    FoliaWorldBridge.invoke(stem, "generator"), registryAccess);

            ChunkGenerator chunkGenerator = null;
            BiomeProvider biomeProvider = null;
            if (kind == WorldKind.VOID) {
                VoidWorldGenerator generator = new VoidWorldGenerator(platform);
                chunkGenerator = generator;
                biomeProvider = generator.getDefaultBiomeProvider((WorldInfo) worldInfo);
            } else {
                chunkGenerator = (ChunkGenerator) FoliaWorldBridge.invoke(craftServer, "getGenerator", name);
                biomeProvider = (BiomeProvider) FoliaWorldBridge.invoke(craftServer, "getBiomeProvider", name);
                if (biomeProvider == null && chunkGenerator != null) {
                    biomeProvider = chunkGenerator.getDefaultBiomeProvider((WorldInfo) worldInfo);
                }
            }

            List<Object> spawners = environment == World.Environment.NORMAL
                    ? createSpawners(primaryData) : List.of();
            boolean debugWorld = Boolean.TRUE.equals(FoliaWorldBridge.invoke(primaryData, "isDebugWorld"));
            Object executor = FoliaWorldBridge.field(console, "executor");
            Object randomSequences = FoliaWorldBridge.invoke(
                    FoliaWorldBridge.invoke(console, "overworld"), "getRandomSequences");

            Object serverLevel;
            if (is12111()) {
                serverLevel = FoliaWorldBridge.construct(
                        FoliaWorldBridge.clazz("net.minecraft.server.level.ServerLevel"),
                        console, executor, storageAccess, primaryData, dimensionKey, stem,
                        debugWorld, biomeZoomSeed, spawners, true, randomSequences, environment,
                        chunkGenerator, biomeProvider);
            } else {
                Object progressListener = createProgressListener(console, primaryData);
                serverLevel = FoliaWorldBridge.construct(
                        FoliaWorldBridge.clazz("net.minecraft.server.level.ServerLevel"),
                        console, executor, storageAccess, primaryData, dimensionKey, stem,
                        progressListener, debugWorld, biomeZoomSeed, spawners, true, randomSequences,
                        environment, chunkGenerator, biomeProvider);
            }

            Object craftWorld = FoliaWorldBridge.invoke(serverLevel, "getWorld");
            if (craftWorld == null || Bukkit.getWorld(name) == null) {
                throw new WorldOperationException(WorldOperationException.Code.INITIALIZATION_FAILED,
                        "Folia did not memoize the created world '" + name + "'.");
            }

            if (!is12111()) {
                assignRandomSpawnSelection(serverLevel);
                addSpawnTickets(serverLevel);
            }
            FoliaWorldBridge.invoke(console, "addLevel", serverLevel);
            if (is12111()) {
                FoliaWorldBridge.invoke(console, "initWorld", serverLevel, primaryData,
                        FoliaWorldBridge.invoke(primaryData, "worldGenOptions"));
                FoliaWorldBridge.invoke(serverLevel, "setSpawnSettings", true);
                FoliaWorldBridge.invokeStatic(FoliaWorldBridge.clazz("io.papermc.paper.FeatureHooks"),
                        "tickEntityManager", serverLevel);
                FoliaWorldBridge.invoke(console, "prepareLevel", serverLevel);
            } else {
                // Folia up to 1.21.8 defers initWorld to the world's first
                // region tick (checkInitialised gate in tickServer), so mirror
                // its startup sequence instead: spawn tickets first, then
                // prepareLevels, then register the world for ticking.
                Object chunkSourceForTickets = FoliaWorldBridge.invoke(serverLevel, "getChunkSource");
                Object chunkMapForTickets = FoliaWorldBridge.field(chunkSourceForTickets, "chunkMap");
                Object listenerForTickets = FoliaWorldBridge.field(chunkMapForTickets, "progressListener");
                Object playerList = FoliaWorldBridge.invoke(console, "getPlayerList");
                FoliaWorldBridge.invoke(playerList, "addWorldborderListener", serverLevel);
                Object bossEvents = FoliaWorldBridge.invoke(console, "getCustomBossEvents");
                Object bossTag = FoliaWorldBridge.invoke(primaryData, "getCustomBossEvents");
                if (bossTag != null) {
                    FoliaWorldBridge.invoke(bossEvents, "load", bossTag, registryAccess);
                }
                FoliaWorldBridge.invoke(console, "forceDifficulty");
                FoliaWorldBridge.invokeStatic(FoliaWorldBridge.clazz("io.papermc.paper.FeatureHooks"),
                        "tickEntityManager", serverLevel);
                FoliaWorldBridge.invoke(console, "prepareLevels", listenerForTickets, serverLevel);
                Object regionized = FoliaWorldBridge.invokeStatic(
                        FoliaWorldBridge.clazz("io.papermc.paper.threadedregions.RegionizedServer"),
                        "getInstance");
                FoliaWorldBridge.invoke(regionized, "addWorld", serverLevel);
                Bukkit.getPluginManager().callEvent(new org.bukkit.event.world.WorldLoadEvent((World) craftWorld));
            }
            success = true;
            return (World) craftWorld;
        } finally {
            if (!success) {
                closeQuietly(storageAccess);
            }
        }
    }

    private record BuiltData(Object primaryData, Object complete) {
    }

    private static BuiltData buildPrimaryData(String name, boolean generateStructures, Object dataConfiguration,
                                              Object datapackWorldgen, Object stemRegistry) throws Exception {
        Object options = FoliaWorldBridge.construct(
                FoliaWorldBridge.clazz("net.minecraft.world.level.levelgen.WorldOptions"),
                ThreadLocalRandom.current().nextLong(), generateStructures, false);
        Object json = FoliaWorldBridge.construct(FoliaWorldBridge.clazz("com.google.gson.JsonObject"));
        Object properties = FoliaWorldBridge.construct(
                FoliaWorldBridge.clazz("net.minecraft.server.dedicated.DedicatedServerProperties$WorldDimensionData"),
                json, "normal");
        Object dimensions = FoliaWorldBridge.invoke(properties, "create", datapackWorldgen);
        Object complete = FoliaWorldBridge.invoke(dimensions, "bake", stemRegistry);

        Object lifecycle = FoliaWorldBridge.invoke(FoliaWorldBridge.invoke(complete, "lifecycle"),
                "add", FoliaWorldBridge.invoke(datapackWorldgen, "allRegistriesLifecycle"));
        Object gameType = FoliaWorldBridge.invokeStatic(
                FoliaWorldBridge.clazz("net.minecraft.world.level.GameType"), "byId",
                Bukkit.getServer().getDefaultGameMode().getValue());
        Object easy = FoliaWorldBridge.staticField(
                FoliaWorldBridge.clazz("net.minecraft.world.Difficulty"), "EASY");
        Object gameRules = newGameRules(dataConfiguration);
        Object levelSettings = FoliaWorldBridge.construct(
                FoliaWorldBridge.clazz("net.minecraft.world.level.LevelSettings"),
                name, gameType, false, easy, false, gameRules, dataConfiguration);
        Object primaryData = FoliaWorldBridge.construct(
                FoliaWorldBridge.clazz("net.minecraft.world.level.storage.PrimaryLevelData"),
                levelSettings, options,
                FoliaWorldBridge.invoke(complete, "specialWorldProperty"), lifecycle);

        applyPrimaryMetadata(primaryData, complete, name);
        return new BuiltData(primaryData, complete);
    }

    private static Object newGameRules(Object dataConfiguration) throws Exception {
        try {
            return FoliaWorldBridge.construct(gameRulesClass(),
                    FoliaWorldBridge.invoke(dataConfiguration, "enabledFeatures"));
        } catch (NoSuchMethodException missing) {
            return FoliaWorldBridge.construct(gameRulesClass());
        }
    }

    /** Sets the custom-dimensions registry, level name and modded info exactly like Paper's runtime creation. */
    private static void applyPrimaryMetadata(Object primaryData, Object complete, String name) throws Exception {
        Object completeRegistry = FoliaWorldBridge.invoke(complete, "dimensionsRegistryAccess");
        Class<?> registries = FoliaWorldBridge.clazz("net.minecraft.core.registries.Registries");
        Object stemRegistryKey = FoliaWorldBridge.staticField(registries, "LEVEL_STEM");
        Object completeStemRegistry = FoliaWorldBridge.invoke(completeRegistry, "lookupOrThrow", stemRegistryKey);
        java.lang.reflect.Field customDimensions = findField(primaryData.getClass(), "customDimensions");
        customDimensions.setAccessible(true);
        customDimensions.set(primaryData, completeStemRegistry);

        FoliaWorldBridge.invoke(primaryData, "checkName", name);
        Object console = FoliaWorldBridge.invoke(Bukkit.getServer(), "getServer");
        Object modCheck = FoliaWorldBridge.invoke(console, "getModdedStatus");
        FoliaWorldBridge.invoke(primaryData, "setModdedInfo",
                FoliaWorldBridge.invoke(console, "getServerModName"),
                FoliaWorldBridge.invoke(modCheck, "shouldReportAsModified"));
    }

    /**
     * Folia releases up to 1.21.8 leave {@code randomSpawnSelection} unset in the
     * constructor and assign it during startup loading from the biome sampler;
     * {@code initWorld} then dereferences it. Mirror that assignment here.
     */
    private static void assignRandomSpawnSelection(Object serverLevel) throws Exception {
        Object chunkSource = FoliaWorldBridge.invoke(serverLevel, "getChunkSource");
        Object sampler = FoliaWorldBridge.invoke(FoliaWorldBridge.invoke(chunkSource, "randomState"), "sampler");
        Object spawnPos = FoliaWorldBridge.invoke(sampler, "findSpawnPosition");
        Object chunkPos = FoliaWorldBridge.construct(
                FoliaWorldBridge.clazz("net.minecraft.world.level.ChunkPos"), spawnPos);
        java.lang.reflect.Field field = findField(serverLevel.getClass(), "randomSpawnSelection");
        field.setAccessible(true);
        field.set(serverLevel, chunkPos);
    }

    /** Mirrors Folia's startup spawn tickets (UNKNOWN radius around the selection) so spawn chunks load on region threads. */
    private static void addSpawnTickets(Object serverLevel) throws Exception {
        Object scheduler = FoliaWorldBridge.invoke(serverLevel, "moonrise$getChunkTaskScheduler");
        Object manager = FoliaWorldBridge.field(scheduler, "chunkHolderManager");
        Object unknown = FoliaWorldBridge.staticField(
                FoliaWorldBridge.clazz("net.minecraft.server.level.TicketType"), "UNKNOWN");
        int maxLevel = ((Number) FoliaWorldBridge.staticField(manager.getClass(), "MAX_TICKET_LEVEL")).intValue();
        Object selection = FoliaWorldBridge.field(serverLevel, "randomSpawnSelection");
        int centerX = ((Number) FoliaWorldBridge.field(selection, "x")).intValue();
        int centerZ = ((Number) FoliaWorldBridge.field(selection, "z")).intValue();
        Class<?> chunkPosClass = FoliaWorldBridge.clazz("net.minecraft.world.level.ChunkPos");
        // Resolve the constructor and the ticket method once: the 129x129 loop
        // below runs over 16k iterations and must not re-scan the class each time.
        java.lang.reflect.Constructor<?> chunkPos = FoliaWorldBridge.findConstructor(
                chunkPosClass, new Object[]{centerX, centerZ});
        chunkPos.setAccessible(true);
        Object sample = chunkPos.newInstance(centerX, centerZ);
        java.lang.reflect.Method addTicket = FoliaWorldBridge.findMethod(
                manager.getClass(), "addTicketAtLevel", new Object[]{unknown, sample, maxLevel, null}, false);
        addTicket.setAccessible(true);
        try {
            for (int dx = -64; dx <= 64; dx++) {
                for (int dz = -64; dz <= 64; dz++) {
                    Object pos = chunkPos.newInstance(centerX + dx, centerZ + dz);
                    addTicket.invoke(manager, unknown, pos, maxLevel, null);
                }
            }
        } catch (java.lang.reflect.InvocationTargetException failure) {
            throw FoliaWorldBridge.propagate(failure.getCause());
        }
    }

    private static Object createProgressListener(Object console, Object primaryData) throws Exception {
        Object factory = FoliaWorldBridge.field(console, "progressListenerFactory");
        Object gameRules = FoliaWorldBridge.invoke(primaryData, "getGameRules");
        Object spawnRadiusKey = FoliaWorldBridge.staticField(gameRulesClass(), "RULE_SPAWN_CHUNK_RADIUS");
        int radius = ((Number) FoliaWorldBridge.invoke(gameRules, "getInt", spawnRadiusKey)).intValue();
        return FoliaWorldBridge.invoke(factory, "create", radius);
    }

    private static java.lang.reflect.Field findField(Class<?> type, String name) throws NoSuchFieldException {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            try {
                return current.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) {
                // Continue up the hierarchy.
            }
        }
        return type.getField(name);
    }

    private static Class<?> spawnerClass(String... candidates) throws Exception {
        ReflectiveOperationException last = null;
        for (String candidate : candidates) {
            try {
                return FoliaWorldBridge.clazz(candidate);
            } catch (ReflectiveOperationException failure) {
                last = failure;
            }
        }
        throw last;
    }

    private static List<Object> createSpawners(Object primaryData) throws Exception {
        List<Object> spawners = new ArrayList<>(5);
        spawners.add(FoliaWorldBridge.construct(
                FoliaWorldBridge.clazz("net.minecraft.world.level.levelgen.PhantomSpawner")));
        spawners.add(FoliaWorldBridge.construct(
                FoliaWorldBridge.clazz("net.minecraft.world.level.levelgen.PatrolSpawner")));
        spawners.add(FoliaWorldBridge.construct(
                FoliaWorldBridge.clazz("net.minecraft.world.entity.npc.CatSpawner")));
        spawners.add(FoliaWorldBridge.construct(
                FoliaWorldBridge.clazz("net.minecraft.world.entity.ai.village.VillageSiege")));
        spawners.add(FoliaWorldBridge.construct(spawnerClass(
                "net.minecraft.world.entity.npc.wanderingtrader.WanderingTraderSpawner",
                "net.minecraft.world.entity.npc.WanderingTraderSpawner"), primaryData));
        return spawners;
    }

    /** 1.21.11+ exposes {@code worldLoaderContext}; older lines call it {@code worldLoader}. */
    private static Object worldLoaderContext(Object console) throws Exception {
        try {
            return FoliaWorldBridge.field(console, "worldLoaderContext");
        } catch (NoSuchFieldException missing) {
            return FoliaWorldBridge.field(console, "worldLoader");
        }
    }

    private static Object actualStemKey(World.Environment environment) throws Exception {
        Class<?> levelStem = FoliaWorldBridge.clazz("net.minecraft.world.level.dimension.LevelStem");
        return switch (environment) {
            case NETHER -> FoliaWorldBridge.staticField(levelStem, "NETHER");
            case THE_END -> FoliaWorldBridge.staticField(levelStem, "END");
            default -> FoliaWorldBridge.staticField(levelStem, "OVERWORLD");
        };
    }

    private static void closeQuietly(Object storageAccess) {
        if (storageAccess == null) {
            return;
        }
        try {
            FoliaWorldBridge.invoke(storageAccess, "close");
        } catch (Throwable ignored) {
            // Best-effort cleanup on an already-failed creation path.
        }
    }

    /** Unloads a bridge-created world on the global region thread (1.21.11 sequencing). */
    public static boolean unload(JavaPlugin plugin, World world, boolean save) {
        if (!isSupported()) {
            throw new WorldOperationException(WorldOperationException.Code.UNSUPPORTED,
                    "Experimental Folia 1.21.x world bridge is not available on this server.");
        }
        try {
            return unloadInternal(plugin, world, save);
        } catch (WorldOperationException failure) {
            throw failure;
        } catch (Throwable failure) {
            throw new WorldOperationException(WorldOperationException.Code.INITIALIZATION_FAILED,
                    "Experimental Folia 1.21.x world unload failed for '" + world.getName() + "'.",
                    FoliaWorldBridge.unwrap(failure));
        }
    }

    /** Whether the running server is the 1.21.11 line (synchronous unload sequencing differs there). */
    public static boolean isVersion12111() {
        return is12111();
    }

    /**
     * Asynchronous unload for pre-1.21.11 lines: region saves must not block the
     * global thread with a join, so the close/remove steps hop back to the
     * global scheduler once saving and flushing complete.
     */
    public static java.util.concurrent.CompletableFuture<Boolean> unloadAsync(JavaPlugin plugin, World world, boolean save) {
        if (!isSupported()) {
            throw new WorldOperationException(WorldOperationException.Code.UNSUPPORTED,
                    "Experimental Folia 1.21.x world bridge is not available on this server.");
        }
        java.util.concurrent.CompletableFuture<Boolean> outer = new java.util.concurrent.CompletableFuture<>();
        Object craftServer = Bukkit.getServer();
        Object handle;
        Object console;
        try {
            console = FoliaWorldBridge.invoke(craftServer, "getServer");
            handle = FoliaWorldBridge.invoke(world, "getHandle");
            Object dimensionKey = FoliaWorldBridge.invoke(handle, "dimension");
            Object dimensionIdentifier;
            try {
                dimensionIdentifier = FoliaWorldBridge.invoke(dimensionKey, "identifier");
            } catch (NoSuchMethodException missing) {
                dimensionIdentifier = FoliaWorldBridge.invoke(dimensionKey, "location");
            }
            if (String.valueOf(FoliaWorldBridge.invoke(dimensionIdentifier, "toString")).equals("minecraft:overworld")) {
                outer.complete(false);
                return outer;
            }
        } catch (Throwable failure) {
            outer.completeExceptionally(new WorldOperationException(
                    WorldOperationException.Code.INITIALIZATION_FAILED,
                    "Experimental Folia 1.21.x world unload failed for '" + world.getName() + "'.",
                    FoliaWorldBridge.unwrap(failure)));
            return outer;
        }

        org.bukkit.event.world.WorldUnloadEvent event = new org.bukkit.event.world.WorldUnloadEvent(world);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            outer.complete(false);
            return outer;
        }

        java.util.concurrent.CompletableFuture<Void> saving = save
                ? saveWorldAsync(plugin, world, handle)
                : java.util.concurrent.CompletableFuture.completedFuture(null);
        saving.whenComplete((ignored, error) -> Bukkit.getGlobalRegionScheduler().run(plugin, task -> {
            try {
                if (error != null) {
                    throw FoliaWorldBridge.unwrap(error);
                }
                if (save) {
                    FoliaWorldBridge.invoke(handle, "saveLevelData", true);
                }
                closeLevel(craftServer, console, handle, world, save);
                outer.complete(Bukkit.getWorld(world.getName()) == null);
            } catch (Throwable failure) {
                outer.completeExceptionally(new WorldOperationException(
                        WorldOperationException.Code.INITIALIZATION_FAILED,
                        "Experimental Folia 1.21.x world unload failed for '" + world.getName() + "'.",
                        FoliaWorldBridge.unwrap(failure)));
            }
        }));
        return outer;
    }

    private static java.util.concurrent.CompletableFuture<Void> saveWorldAsync(JavaPlugin plugin, World world, Object handle) {
        Object chunkSource;
        List<java.util.concurrent.CompletableFuture<?>> futures = new ArrayList<>();
        try {
            chunkSource = FoliaWorldBridge.invoke(handle, "getChunkSource");
            Object regioniser = FoliaWorldBridge.field(handle, "regioniser");
            FoliaWorldBridge.invoke(regioniser, "computeForAllRegionsUnsynchronised", (java.util.function.Consumer<Object>) region -> {
                java.util.concurrent.CompletableFuture<Void> future = new java.util.concurrent.CompletableFuture<>();
                futures.add(future);
                try {
                    Object center = FoliaWorldBridge.invoke(region, "getCenterChunk");
                    if (center == null) {
                        future.complete(null);
                        return;
                    }
                    int x = FoliaWorldBridge.chunkCoord(center, "x");
                    int z = FoliaWorldBridge.chunkCoord(center, "z");
                    Bukkit.getRegionScheduler().run(plugin, world, x, z, regionTask -> {
                        try {
                            FoliaWorldBridge.invoke(chunkSource, "save", false);
                            future.complete(null);
                        } catch (Throwable failure) {
                            future.completeExceptionally(FoliaWorldBridge.unwrap(failure));
                        }
                    });
                } catch (Throwable failure) {
                    future.completeExceptionally(FoliaWorldBridge.unwrap(failure));
                }
            });
        } catch (Throwable failure) {
            return java.util.concurrent.CompletableFuture.failedFuture(FoliaWorldBridge.unwrap(failure));
        }
        return java.util.concurrent.CompletableFuture.allOf(futures.toArray(new java.util.concurrent.CompletableFuture<?>[0]))
                .thenCompose(ignored -> {
                    java.util.concurrent.CompletableFuture<Void> flushed = new java.util.concurrent.CompletableFuture<>();
                    Bukkit.getAsyncScheduler().runNow(plugin, task -> {
                        try {
                            Class<?> io = FoliaWorldBridge.clazz(
                                    "ca.spottedleaf.moonrise.patches.chunk_system.io.MoonriseRegionFileIO");
                            FoliaWorldBridge.invokeStatic(io, "flush", handle);
                            FoliaWorldBridge.invokeStatic(io, "flushRegionStorages", handle);
                            flushed.complete(null);
                        } catch (Throwable failure) {
                            flushed.completeExceptionally(FoliaWorldBridge.unwrap(failure));
                        }
                    });
                    return flushed;
                });
    }

    private static void closeLevel(Object craftServer, Object console, Object handle, World world, boolean save) throws Exception {
        FoliaWorldBridge.markNonSchedulable(handle);
        Object chunkSource = FoliaWorldBridge.invoke(handle, "getChunkSource");
        FoliaWorldBridge.invoke(chunkSource, "close", false);
        FoliaWorldBridge.invokeStatic(FoliaWorldBridge.clazz("io.papermc.paper.FeatureHooks"),
                "closeEntityManager", handle, save);
        try {
            Object storageAccess = FoliaWorldBridge.field(handle, "levelStorageAccess");
            FoliaWorldBridge.invoke(storageAccess, "close");
        } catch (NoSuchFieldException ignored) {
            // Older/newer layouts without a per-level access field need no close.
        }
        Object worldsMap = FoliaWorldBridge.field(craftServer, "worlds");
        if (worldsMap instanceof Map<?, ?> map) {
            map.remove(world.getName().toLowerCase(Locale.ROOT));
        }
        FoliaWorldBridge.invoke(console, "removeLevel", handle);
        FoliaWorldBridge.markNonSchedulable(handle);
    }

    private static boolean unloadInternal(JavaPlugin plugin, World world, boolean save) throws Exception {
        Object craftServer = Bukkit.getServer();
        Object console = FoliaWorldBridge.invoke(craftServer, "getServer");
        Object handle = FoliaWorldBridge.invoke(world, "getHandle");

        Object dimensionKey = FoliaWorldBridge.invoke(handle, "dimension");
        Object dimensionIdentifier;
        try {
            dimensionIdentifier = FoliaWorldBridge.invoke(dimensionKey, "identifier");
        } catch (NoSuchMethodException missing) {
            dimensionIdentifier = FoliaWorldBridge.invoke(dimensionKey, "location");
        }
        String dimensionId = String.valueOf(FoliaWorldBridge.invoke(dimensionIdentifier, "toString"));
        if (dimensionId.equals("minecraft:overworld")) {
            return false;
        }

        org.bukkit.event.world.WorldUnloadEvent event = new org.bukkit.event.world.WorldUnloadEvent(world);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            return false;
        }

        if (save) {
            FoliaWorldBridge.saveWorld(plugin, world, handle);
            FoliaWorldBridge.invoke(handle, "saveLevelData", true);
        }

        closeLevel(craftServer, console, handle, world, save);
        return Bukkit.getWorld(world.getName()) == null;
    }
}
