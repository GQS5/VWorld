package studio.vack.vworld.world;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.WorldType;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import studio.vack.vworld.messages.MessageService;
import studio.vack.vworld.api.WorldKind;
import studio.vack.vworld.util.WorldNameValidator;
import studio.vack.vworld.world.folia.Folia12111WorldBridge;
import studio.vack.vworld.world.folia.FoliaWorldBridge;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentSkipListSet;
import java.util.concurrent.ExecutionException;
import java.util.function.Supplier;
import java.util.logging.Level;

public final class WorldManager {

    private static final int DELETE_ATTEMPTS = 10;
    private static final long DELETE_RETRY_TICKS = 5L;
    private static final int INITIALISE_TIMEOUT_TICKS = 20 * 60;

    private final JavaPlugin plugin;
    private final WorldRegistry registry;
    private final TrashService trashService;
    private final Set<String> loadedWorldNames = new ConcurrentSkipListSet<>(String.CASE_INSENSITIVE_ORDER);
    /** Cached first world name so tab completion never touches the live world map. */
    private volatile String primaryWorldName;
    /** Region-scheduled platform tasks, cancelled when the plugin shuts down. */
    private final Set<ScheduledTask> platformTasks =
            java.util.concurrent.ConcurrentHashMap.newKeySet();
    /** Keeps teleports into a world and unloads of that world apart. */
    private final WorldTransitGuard transit = new WorldTransitGuard();
    private volatile Boolean folia;

    public WorldManager(JavaPlugin plugin, WorldRegistry registry) {
        this.plugin = plugin;
        this.registry = registry;
        this.trashService = new TrashService(plugin, registry);
        Bukkit.getWorlds().forEach(world -> loadedWorldNames.add(world.getName()));
        this.primaryWorldName = primaryWorldNameFromServer();
    }

    /** Listener that keeps a world open while someone is logging in to it. */
    public LoginGuard createLoginGuard(MessageService messages) {
        return new LoginGuard(plugin, transit, messages);
    }

    /** Name of the server's first world, cached on the server thread. */
    public String getPrimaryWorldName() {
        return primaryWorldName;
    }

    private static String primaryWorldNameFromServer() {
        List<World> worlds = Bukkit.getWorlds();
        return worlds.isEmpty() ? null : worlds.get(0).getName();
    }

    public boolean isFolia() {
        Boolean cached = folia;
        if (cached != null) {
            return cached;
        }
        boolean detected = detectFolia();
        folia = detected;
        return detected;
    }

    private boolean detectFolia() {
        // Preferred detection from Paper's build metadata. Reflection keeps the
        // plugin binary compatible with the 1.21.1 API baseline.
        try {
            ClassLoader loader = Bukkit.getServer().getClass().getClassLoader();
            Class<?> buildInfoType = Class.forName("io.papermc.paper.ServerBuildInfo", false, loader);
            Object buildInfo = buildInfoType.getMethod("buildInfo").invoke(null);
            Class<?> keyType = Class.forName("net.kyori.adventure.key.Key", false, loader);
            Object foliaKey = keyType.getMethod("key", String.class, String.class)
                    .invoke(null, "papermc", "folia");
            return Boolean.TRUE.equals(buildInfoType.getMethod("isBrandCompatible", keyType)
                    .invoke(buildInfo, foliaKey));
        } catch (ReflectiveOperationException | LinkageError ignored) {
            // Older Paper builds may not expose ServerBuildInfo. Use conservative
            // server identity fallbacks rather than relying on the name alone.
        }
        String serverName = Bukkit.getName();
        String serverVersion = Bukkit.getVersion();
        return (serverName != null && serverName.equalsIgnoreCase("Folia"))
                || (serverVersion != null && serverVersion.toLowerCase(Locale.ROOT).contains("folia"));
    }

    /**
     * Whether the built-in reflective Folia bridge may be used. It is a core
     * part of VWorld on Folia because Folia's public API deliberately does not
     * expose a world lifecycle; it is version-locked to the builds the bridge
     * has been verified against and cannot be disabled from configuration.
     */
    public boolean isFoliaBridgeSupported() {
        return isFolia()
                && (FoliaWorldBridge.isSupported() || Folia12111WorldBridge.isSupported());
    }

    private World createOnFolia(String name, WorldKind kind, World.Environment environment,
                                boolean mustCreate, VoidPlatform platform, Long seed) {
        return FoliaWorldBridge.isSupported()
                ? FoliaWorldBridge.createOrLoad(name, kind, environment, mustCreate, platform, seed)
                : Folia12111WorldBridge.createOrLoad(name, kind, environment, mustCreate, platform, seed);
    }

    /** Discards a world that was just created; it is not saved. */
    private boolean discardOnFolia(World world) {
        return FoliaWorldBridge.isSupported()
                ? FoliaWorldBridge.discard(world)
                : Folia12111WorldBridge.discard(world);
    }

    /** Whether runtime world lifecycle is usable at all (Paper, or Folia through the built-in bridge). */
    public boolean isLifecycleSupported() {
        return !isFolia() || isFoliaBridgeSupported();
    }

    public Set<String> getManagedWorldNames() {
        // Keep the case-insensitive comparator: containing "TestVoid" must match
        // a world stored as "testvoid" (Bukkit world lookup is case-insensitive).
        Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        registry.all().forEach(record -> names.add(record.name()));
        return Collections.unmodifiableSet(names);
    }

    public Collection<WorldRecord> getRecords() {
        return registry.all();
    }

    public Optional<WorldRecord> getRecord(String name) {
        return registry.get(name);
    }

    public boolean isManaged(String name) {
        return registry.contains(name);
    }

    public Set<String> getLoadedWorldNames() {
        return Collections.unmodifiableSet(new TreeSet<>(loadedWorldNames));
    }

    public boolean isLoadCandidate(String name) {
        WorldRecord record = registry.get(name).orElse(null);
        if (record == null || loadedWorldNames.contains(record.name())) return false;
        return WorldFolders.resolve(record.name()) != null;
    }

    public World getLoadedWorld(String name) {
        return Bukkit.getWorld(name);
    }

    public void noteWorldLoaded(World world) {
        loadedWorldNames.add(world.getName());
    }

    public void noteWorldUnloaded(World world) {
        loadedWorldNames.remove(world.getName());
    }

    public CompletableFuture<World> createWorldAsync(String name, WorldKind kind) {
        return createWorldAsync(name, kind, null);
    }

    /**
     * Creates a world and completes once its spawn is safe to stand on.
     *
     * @param seed the world seed, or {@code null} for a random one
     */
    public CompletableFuture<World> createWorldAsync(String name, WorldKind kind, Long seed) {
        return runLifecycle(() -> createWorldNow(name, kind, seed))
                .thenCompose(this::awaitInitialised)
                .thenCompose(world -> prepareSpawn(world, kind));
    }

    private CompletableFuture<World> prepareSpawn(World world, WorldKind kind) {
        if (kind != WorldKind.VOID) {
            return WorldSpawns.prepare(plugin, world, kind).thenApply(ignored -> world);
        }
        // The server's own setup may have replaced the spawn set at creation.
        Location spawn = world.getSpawnLocation();
        int y = voidSpawnY(world, VoidPlatform.from(plugin.getConfig()));
        if (spawn.getBlockX() != 0 || spawn.getBlockY() != y || spawn.getBlockZ() != 0) {
            world.setSpawnLocation(0, y, 0, 0.0f);
        }
        return CompletableFuture.completedFuture(world);
    }

    private int voidSpawnY(World world, VoidPlatform platform) {
        int spawnY = platform.enabled()
                ? platform.spawnY()
                : plugin.getConfig().getInt("settings.void-spawn-y", 80);
        return Math.max(world.getMinHeight() + 1, Math.min(spawnY, world.getMaxHeight() - 2));
    }

    /** Completes on the global region once the server has finished setting the new world up. */
    private CompletableFuture<World> awaitInitialised(World world) {
        if (!isFoliaBridgeSupported() || Folia12111WorldBridge.isInitialised(world)) {
            return CompletableFuture.completedFuture(world);
        }
        CompletableFuture<World> ready = new CompletableFuture<>();
        int[] remaining = {INITIALISE_TIMEOUT_TICKS};
        Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin, task -> {
            try {
                boolean initialised = Folia12111WorldBridge.isInitialised(world);
                if (!initialised && --remaining[0] > 0) {
                    return;
                }
                if (!initialised) {
                    plugin.getLogger().warning("World '" + world.getName()
                            + "' is taking long to initialise; check its spawn before sending players there.");
                }
                task.cancel();
                ready.complete(world);
            } catch (Throwable failure) {
                task.cancel();
                ready.completeExceptionally(failure);
            }
        }, 1L, 1L);
        return ready;
    }

    public CompletableFuture<World> loadWorldAsync(String name) {
        return runLifecycle(() -> loadWorldNow(name));
    }

    /**
     * Adopts a loaded world, or loads and adopts an existing world folder, on
     * the platform lifecycle thread. The
     * synchronous {@link #importWorld(String, WorldKind)} touches the live
     * Bukkit world map, so API callers must use this asynchronous form instead
     * of running it on an arbitrary thread.
     */
    public CompletableFuture<WorldRecord> importWorldAsync(String name, WorldKind kind) {
        return runLifecycle(() -> importWorld(name, kind));
    }

    /** Outcome of a full managed-world deletion. */
    public record DeleteOutcome(int evictedPlayers, Path trashFolder) {
    }

    /**
     * Deletes a managed world like the command: occupants are moved to the
     * primary world, the world is unloaded (with retries), and its folder is
     * moved to the trash. The whole sequence runs on the platform lifecycle
     * thread; only the asynchronous player teleports hop off it.
     */
    public CompletableFuture<DeleteOutcome> deleteManagedWorldAsync(String name) {
        CompletableFuture<DeleteOutcome> future = new CompletableFuture<>();
        runLifecycle(() -> {
            startDelete(new DeleteJob(name, future), 0);
            return null;
        }).whenComplete((ignored, error) -> {
            // A lifecycle rejection (for example Folia without the bridge) never
            // runs the supplier, so forward it instead of leaving the caller hanging.
            if (error != null) {
                future.completeExceptionally(unwrapCompletion(error));
            }
        });
        return future;
    }

    /** One running deletion. Everything but the result is only used on the lifecycle thread. */
    private static final class DeleteJob {
        private final String name;
        private final CompletableFuture<DeleteOutcome> result;
        private final Set<UUID> evicted = new HashSet<>();
        private Path folder;

        private DeleteJob(String name, CompletableFuture<DeleteOutcome> result) {
            this.name = name;
            this.result = result;
        }
    }

    /** Runs on the lifecycle thread: moves the players out, then unloads. */
    private void startDelete(DeleteJob job, int attempt) {
        if (job.result.isDone()) {
            return;
        }
        try {
            World world = Bukkit.getWorld(job.name);
            if (world == null) {
                finishDelete(job);
                return;
            }
            requireManagedAndNotPrimary(job.name, world);
            // Remember the real folder while the world can still name it: another
            // folder of the same name may exist in the other storage layout.
            job.folder = world.getWorldFolder().toPath();
            List<Player> players = new ArrayList<>(world.getPlayers());
            if (players.isEmpty()) {
                unloadForDelete(job, attempt);
                return;
            }
            World primary = Bukkit.getWorlds().get(0);
            if (primary.getUID().equals(world.getUID())) {
                throw new WorldOperationException(WorldOperationException.Code.WORLD_HAS_PLAYERS,
                        "Players cannot be moved out of the primary world.");
            }
            Location destination = primary.getSpawnLocation();
            List<CompletableFuture<Boolean>> moves = new ArrayList<>(players.size());
            for (Player player : players) {
                job.evicted.add(player.getUniqueId());
                moves.add(player.teleportAsync(destination));
            }
            CompletableFuture.allOf(moves.toArray(CompletableFuture[]::new))
                    .whenComplete((ignored, error) -> {
                        if (error != null) {
                            job.result.completeExceptionally(new WorldOperationException(
                                    WorldOperationException.Code.WORLD_HAS_PLAYERS,
                                    "Players could not be moved out of the world.", unwrapCompletion(error)));
                            return;
                        }
                        scheduleLifecycle(() -> unloadForDelete(job, attempt));
                    });
        } catch (Throwable failure) {
            job.result.completeExceptionally(failure);
        }
    }

    private void unloadForDelete(DeleteJob job, int attempt) {
        if (job.result.isDone()) {
            return;
        }
        unloadWorldAsync(job.name).whenComplete((unloaded, error) -> {
            if (error == null && Boolean.TRUE.equals(unloaded)) {
                scheduleLifecycle(() -> finishDelete(job));
                return;
            }
            Throwable root = unwrapCompletion(error);
            WorldOperationException.Code code = root instanceof WorldOperationException operation
                    ? operation.code() : null;
            if (code == WorldOperationException.Code.NOT_LOADED) {
                scheduleLifecycle(() -> finishDelete(job));
                return;
            }
            boolean occupied = code == WorldOperationException.Code.WORLD_HAS_PLAYERS
                    || code == WorldOperationException.Code.WORLD_BUSY;
            if (occupied && attempt < DELETE_ATTEMPTS) {
                // Someone entered meanwhile, a finished teleport is still listed
                // for a tick, or another unload is running: start over shortly.
                Bukkit.getGlobalRegionScheduler().runDelayed(plugin,
                        task -> startDelete(job, attempt + 1), DELETE_RETRY_TICKS);
                return;
            }
            job.result.completeExceptionally(root != null
                    ? root
                    : new WorldOperationException(WorldOperationException.Code.WORLD_STILL_LOADED,
                            "The server refused to unload the world."));
        });
    }

    /**
     * Runs on the lifecycle thread: hands the unloaded world to the trash. The
     * trash runs one operation at a time, so while another one is busy the
     * delete is retried on the next ticks instead of blocking.
     */
    private void finishDelete(DeleteJob job) {
        if (job.result.isDone()) {
            return;
        }
        if (!trashService.tryLock()) {
            Bukkit.getGlobalRegionScheduler().runDelayed(plugin, task -> finishDelete(job), 2L);
            return;
        }
        WorldRecord record;
        Path folder;
        try {
            record = requireDeletable(job.name);
            folder = job.folder != null ? job.folder : WorldFolders.resolve(record.name());
        } catch (Throwable refused) {
            trashService.unlock();
            job.result.completeExceptionally(refused);
            return;
        }
        trashService.moveToTrash(record, folder).whenComplete((trash, error) -> {
            if (error != null) {
                job.result.completeExceptionally(unwrapCompletion(error));
                return;
            }
            loadedWorldNames.remove(record.name());
            job.result.complete(new DeleteOutcome(job.evicted.size(), trash));
        });
    }

    private void scheduleLifecycle(Runnable runnable) {
        runLifecycle(() -> {
            runnable.run();
            return null;
        });
    }

    private static Throwable unwrapCompletion(Throwable failure) {
        Throwable current = failure;
        while ((current instanceof CompletionException || current instanceof ExecutionException)
                && current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }

    public CompletableFuture<Boolean> unloadWorldAsync(String name) {
        if (!isFoliaBridgeSupported()) {
            return runLifecycle(() -> unloadWorldNow(name));
        }
        // Every Folia unload saves its regions without blocking the global
        // thread: joining region-save futures on a tick thread can deadlock.
        CompletableFuture<Boolean> outer = new CompletableFuture<>();
        Bukkit.getGlobalRegionScheduler().run(plugin, task -> {
            try {
                World world = checkedWorldForUnload(name);
                String worldName = world.getName();
                transit.beginUnload(worldName);
                CompletableFuture<Boolean> unloading;
                try {
                    unloading = FoliaWorldBridge.isSupported()
                            ? FoliaWorldBridge.unloadAsync(plugin, world, true)
                            : Folia12111WorldBridge.unloadAsync(plugin, world, true);
                } catch (Throwable failure) {
                    unloading = CompletableFuture.failedFuture(failure);
                }
                unloading.whenComplete((ok, error) -> {
                    transit.endUnload(worldName);
                    if (error == null && Boolean.TRUE.equals(ok)) {
                        loadedWorldNames.remove(worldName);
                    } else {
                        // The unload event already dropped the name, but the
                        // world was kept.
                        loadedWorldNames.add(worldName);
                    }
                    if (error != null) {
                        outer.completeExceptionally(error);
                    } else {
                        outer.complete(ok);
                    }
                });
            } catch (Throwable failure) {
                outer.completeExceptionally(failure);
            }
        });
        return outer;
    }

    /**
     * Teleports a player to the spawn of a loaded world. The result is
     * {@code false} when the server refused the teleport or the player left.
     *
     * <p>Fails with {@code NOT_LOADED} when the world is not loaded and with
     * {@code WORLD_BUSY} when it is being unloaded. While the teleport runs, the
     * world cannot be unloaded. May be called from any thread.</p>
     */
    public CompletableFuture<Boolean> teleportToSpawn(Player player, String worldName) {
        CompletableFuture<Boolean> result = new CompletableFuture<>();
        // The world and its spawn belong to the global region; the teleport
        // itself runs on the player's own entity scheduler.
        Bukkit.getGlobalRegionScheduler().run(plugin, task -> {
            World world = Bukkit.getWorld(worldName);
            if (world == null) {
                result.completeExceptionally(new WorldOperationException(
                        WorldOperationException.Code.NOT_LOADED, "World is not loaded."));
                return;
            }
            WorldTransitGuard.Arrival arrival = transit.beginArrival(world.getName());
            if (arrival == null) {
                result.completeExceptionally(new WorldOperationException(
                        WorldOperationException.Code.WORLD_BUSY, "World is being unloaded."));
                return;
            }
            result.whenComplete((moved, error) -> transit.endArrival(arrival));
            try {
                Location destination = world.getSpawnLocation();
                ScheduledTask scheduled = player.getScheduler().run(plugin, entityTask -> {
                    try {
                        player.teleportAsync(destination).whenComplete((moved, error) -> {
                            if (error != null) {
                                result.completeExceptionally(error);
                            } else {
                                result.complete(Boolean.TRUE.equals(moved));
                            }
                        });
                    } catch (Throwable failure) {
                        result.completeExceptionally(failure);
                    }
                }, () -> result.complete(false));
                if (scheduled == null) {
                    result.complete(false);
                }
            } catch (Throwable failure) {
                result.completeExceptionally(failure);
            }
        });
        return result;
    }

    /**
     * Adopts a world into the registry. A loaded world is only registered; an
     * unloaded folder is registered and then loaded, and unregistered again if
     * it does not load. Existing files are never moved.
     *
     * <p>The operator supplies the kind because a Void world cannot be told from
     * a normal one once chunks exist.</p>
     */
    public WorldRecord importWorld(String name, WorldKind kind) {
        String validation = WorldNameValidator.validate(name);
        if (validation != null) {
            throw new WorldOperationException(WorldOperationException.Code.INVALID_NAME, validation);
        }
        if (kind == null) {
            throw new IllegalArgumentException("World type is required.");
        }
        if (isFolia() && !isFoliaBridgeSupported()) {
            throw new WorldOperationException(WorldOperationException.Code.UNSUPPORTED,
                    "Runtime world lifecycle operations are not supported on Folia.");
        }
        if (registry.contains(name)) {
            throw new WorldOperationException(WorldOperationException.Code.ALREADY_MANAGED,
                    "World is already registered.");
        }
        requireNotMoving(name);
        World world = Bukkit.getWorld(name);
        return world != null ? importLoaded(world, kind) : importFolder(name, kind);
    }

    private WorldRecord importLoaded(World world, WorldKind kind) {
        // "normal" has always meant "server terrain" for any loaded dimension,
        // so only an explicitly wrong nether/end type is refused.
        if (kind.environment() != World.Environment.NORMAL && kind.environment() != world.getEnvironment()) {
            throw new WorldOperationException(WorldOperationException.Code.TYPE_MISMATCH,
                    "World is a " + world.getEnvironment() + " world.");
        }
        WorldRecord record = new WorldRecord(
                world.getName(), kind, world.getEnvironment(), true, System.currentTimeMillis());
        registerImport(record);
        loadedWorldNames.add(world.getName());
        return record;
    }

    private WorldRecord importFolder(String name, WorldKind kind) {
        Path folder = WorldFolders.resolve(name);
        if (folder == null) {
            throw new WorldOperationException(WorldOperationException.Code.FOLDER_MISSING,
                    "World folder does not exist.");
        }
        if (!ImportableFolder.isWorld(folder)) {
            throw new WorldOperationException(WorldOperationException.Code.NOT_A_WORLD_FOLDER,
                    "The folder does not contain a world.");
        }
        if (!ImportableFolder.matches(folder, kind.environment())) {
            throw new WorldOperationException(WorldOperationException.Code.TYPE_MISMATCH,
                    "The folder holds another dimension.");
        }
        if (ImportableFolder.storedId(folder).map(Bukkit::getWorld).isPresent()) {
            throw new WorldOperationException(WorldOperationException.Code.DUPLICATE_WORLD_ID,
                    "The folder is a copy of a loaded world and still has its id.");
        }
        WorldRecord record = new WorldRecord(folder.getFileName().toString(), kind, kind.environment(),
                true, System.currentTimeMillis());
        registerImport(record);
        try {
            loadWorldNow(record.name());
            return record;
        } catch (RuntimeException loadFailure) {
            try {
                registry.unregister(record.name());
            } catch (IOException | RuntimeException cleanupFailure) {
                loadFailure.addSuppressed(cleanupFailure);
            }
            throw loadFailure;
        }
    }

    /** Unloaded, unmanaged world folders that {@code import} would accept by name. */
    public List<String> findImportableFolders() {
        List<String> names = new ArrayList<>();
        try (var folders = Files.list(Bukkit.getWorldContainer().toPath())) {
            folders.filter(ImportableFolder::isWorld)
                    .map(folder -> folder.getFileName().toString())
                    .filter(name -> WorldNameValidator.validate(name) == null)
                    .filter(name -> !registry.contains(name) && !loadedWorldNames.contains(name))
                    .forEach(names::add);
        } catch (IOException | java.io.UncheckedIOException unreadable) {
            return List.of();
        }
        return names;
    }

    private void registerImport(WorldRecord record) {
        try {
            registry.register(record);
        } catch (IllegalStateException alreadyRegistered) {
            throw new WorldOperationException(WorldOperationException.Code.ALREADY_MANAGED,
                    "World is already registered.", alreadyRegistered);
        } catch (IOException persistenceFailure) {
            throw new WorldOperationException(WorldOperationException.Code.REGISTRY_SAVE_FAILED,
                    "World import could not be persisted.", persistenceFailure);
        }
    }

    /** The record of an unloaded world that may be moved to the trash. */
    private WorldRecord requireDeletable(String name) {
        WorldRecord record = registry.get(name)
                .orElseThrow(() -> new WorldOperationException(WorldOperationException.Code.NOT_MANAGED,
                        "World is not registered by VWorld."));
        if (Bukkit.getWorld(record.name()) != null) {
            throw new WorldOperationException(WorldOperationException.Code.WORLD_STILL_LOADED,
                    "World must be unloaded before it can be deleted.");
        }
        World primary = Bukkit.getWorlds().isEmpty() ? null : Bukkit.getWorlds().get(0);
        if (primary != null && plugin.getConfig().getBoolean("settings.protect-primary-world", true)
                && primary.getName().equalsIgnoreCase(record.name())) {
            throw new WorldOperationException(WorldOperationException.Code.PRIMARY_WORLD_PROTECTED,
                    "The primary world is protected.");
        }
        return record;
    }

    /** Refuses to create or load a world while its folder is moving into or out of the trash. */
    private void requireNotMoving(String name) {
        if (trashService.isMoving(name)) {
            throw new WorldOperationException(WorldOperationException.Code.WORLD_BUSY,
                    "The world folder is being moved.");
        }
    }

    /** Lists every entry currently in the trash, newest deletion first. */
    public List<TrashEntry> listTrashEntries() throws IOException {
        return trashService.list();
    }

    /** Restores one trash entry and registers it again; the world is not loaded. */
    public TrashEntry restoreTrashEntry(String selector) {
        return trashService.restore(selector);
    }

    /** Restores one trash entry; the file work runs on the async scheduler. */
    public CompletableFuture<TrashEntry> restoreTrashEntryAsync(String selector) {
        CompletableFuture<TrashEntry> result = new CompletableFuture<>();
        Bukkit.getGlobalRegionScheduler().run(plugin, task ->
                trashService.restoreAsync(selector).whenComplete((restored, error) -> {
                    if (error != null) {
                        result.completeExceptionally(unwrapCompletion(error));
                    } else {
                        result.complete(restored);
                    }
                }));
        return result;
    }

    /** Permanently deletes one trash entry on the calling thread. */
    public TrashEntry purgeTrashEntry(String selector) {
        return trashService.purge(selector);
    }

    /** Permanently deletes one trash entry on the async scheduler. */
    public CompletableFuture<TrashEntry> purgeTrashEntryAsync(String selector) {
        return trashService.purgeAsync(selector);
    }

    private World createWorldNow(String name, WorldKind kind, Long seed) {
        String validation = WorldNameValidator.validate(name);
        if (validation != null) {
            throw new WorldOperationException(WorldOperationException.Code.INVALID_NAME, validation);
        }
        if (kind == null) {
            throw new IllegalArgumentException("World type is required.");
        }
        if (Bukkit.getWorld(name) != null) {
            throw new WorldOperationException(WorldOperationException.Code.ALREADY_LOADED, "World is already loaded.");
        }
        if (registry.contains(name)) {
            throw new WorldOperationException(WorldOperationException.Code.ALREADY_MANAGED, "World is already registered.");
        }

        requireNotMoving(name);

        Path container = Bukkit.getWorldContainer().toPath().toAbsolutePath().normalize();
        Path worldFolder = container.resolve(name).normalize();
        if (!worldFolder.startsWith(container)) {
            throw new WorldOperationException(WorldOperationException.Code.INVALID_NAME, "World path is not valid.");
        }
        if (WorldFolders.resolve(name) != null) {
            throw new WorldOperationException(WorldOperationException.Code.FOLDER_EXISTS, "World folder already exists.");
        }

        World world;
        VoidPlatform platform = kind == WorldKind.VOID
                ? VoidPlatform.from(plugin.getConfig()) : VoidPlatform.disabled();
        if (isFoliaBridgeSupported()) {
            world = createOnFolia(name, kind, kind.environment(), true, platform, seed);
        } else {
            world = createOnPaper(name, kind, kind.environment(), platform, seed);
        }
        if (world == null) {
            throw new IllegalStateException("The server returned no World after creation.");
        }
        // The server owns the storage layout (1.21.x uses <container>/<name>,
        // Paper 26.x uses <primary>/dimensions/minecraft/<name>), so rollback
        // must operate on the folder the created world actually reports.
        Path createdFolder = world.getWorldFolder().toPath().toAbsolutePath().normalize();

        try {
            if (kind == WorldKind.VOID) {
                if (!world.setSpawnLocation(0, voidSpawnY(world, platform), 0, 0.0f)) {
                    throw new IllegalStateException("The server rejected the initial Void world spawn location.");
                }
            }
        } catch (RuntimeException initializationFailure) {
            IOException rollbackFailure = rollbackNewWorld(world, createdFolder);
            if (rollbackFailure != null) initializationFailure.addSuppressed(rollbackFailure);
            throw new WorldOperationException(rollbackFailure == null
                    ? WorldOperationException.Code.INITIALIZATION_FAILED
                    : WorldOperationException.Code.ROLLBACK_FAILED,
                    "World initialization failed after creation; rollback was "
                            + (rollbackFailure == null ? "completed." : "incomplete."), initializationFailure);
        }

        try {
            registry.register(new WorldRecord(
                    name,
                    kind,
                    kind.environment(),
                    true,
                    System.currentTimeMillis()
            ));
        } catch (IOException | RuntimeException persistenceFailure) {
            IOException rollbackFailure = rollbackNewWorld(world, createdFolder);
            if (rollbackFailure != null) {
                persistenceFailure.addSuppressed(rollbackFailure);
                plugin.getLogger().log(Level.SEVERE,
                        "World creation failed and the newly created world could not be fully rolled back: " + name,
                        rollbackFailure);
                throw new WorldOperationException(WorldOperationException.Code.ROLLBACK_FAILED,
                        "World creation failed and rollback was incomplete. Inspect the world folder before retrying.",
                        persistenceFailure);
            }
            throw new WorldOperationException(WorldOperationException.Code.REGISTRY_SAVE_FAILED,
                    "World creation was rolled back because worlds.yml could not be saved.", persistenceFailure);
        }

        loadedWorldNames.add(world.getName());
        schedulePlatformWork(world, platform);
        return world;
    }

    private static World createOnPaper(String name, WorldKind kind, World.Environment environment,
                                       VoidPlatform platform, Long seed) {
        WorldCreator creator = new WorldCreator(name)
                .environment(environment)
                .generateStructures(kind.generatesStructures());
        if (seed != null) {
            creator.seed(seed);
        }
        if (kind == WorldKind.VOID) {
            creator.generator(new VoidWorldGenerator(platform));
        } else if (kind == WorldKind.FLAT) {
            creator.type(WorldType.FLAT).generatorSettings(FlatWorldSettings.JSON);
        }
        return creator.createWorld();
    }

    private World loadWorldNow(String name) {
        WorldRecord record = registry.get(name)
                .orElseThrow(() -> new WorldOperationException(WorldOperationException.Code.NOT_MANAGED,
                        "World is not registered by VWorld."));
        requireNotMoving(record.name());
        World alreadyLoaded = Bukkit.getWorld(record.name());
        if (alreadyLoaded != null) {
            throw new WorldOperationException(WorldOperationException.Code.ALREADY_LOADED, "World is already loaded.");
        }

        if (!isFoliaBridgeSupported() && WorldFolders.resolve(record.name()) == null) {
            throw new WorldOperationException(WorldOperationException.Code.FOLDER_MISSING, "World folder does not exist.");
        }

        World world;
        VoidPlatform platform = record.kind() == WorldKind.VOID
                ? VoidPlatform.from(plugin.getConfig()) : VoidPlatform.disabled();
        if (isFoliaBridgeSupported()) {
            world = createOnFolia(record.name(), record.kind(), record.environment(), false, platform, null);
        } else {
            world = createOnPaper(record.name(), record.kind(), record.environment(), platform, null);
        }
        if (world == null) {
            throw new IllegalStateException("The server returned no World after loading.");
        }
        loadedWorldNames.add(world.getName());
        schedulePlatformWork(world, platform);
        return world;
    }

    /**
     * Draws/repairs the starter platform and lowers a floating spawn. Failure
     * here must never turn an already created or loaded world into a reported
     * failure, so it is logged instead of propagated.
     */
    private void schedulePlatformWork(World world, VoidPlatform platform) {
        if (!platform.enabled()) {
            return;
        }
        try {
            platform.ensure(plugin, world, this::trackPlatformTask);
            platform.ensureSpawn(plugin, world, this::trackPlatformTask);
        } catch (RuntimeException failure) {
            plugin.getLogger().log(Level.WARNING,
                    "Could not schedule the Void starter platform for '" + world.getName() + "'.", failure);
        }
    }

    /** Remembers a task for {@link #shutdown()} and forgets the ones that already ran. */
    private void trackPlatformTask(ScheduledTask task) {
        platformTasks.removeIf(known -> switch (known.getExecutionState()) {
            case FINISHED, CANCELLED -> true;
            default -> false;
        });
        platformTasks.add(task);
    }

    /**
     * Cancels region-scheduled platform work. Region tasks have no plugin-wide
     * cancel in the 1.21.1 scheduler API, so each one is tracked and cancelled
     * individually; must be called before the plugin is disabled.
     */
    public void shutdown() {
        for (ScheduledTask task : platformTasks) {
            task.cancel();
        }
        platformTasks.clear();
    }

    /** Refuses the protected primary world first, so it reports the real reason, then unmanaged worlds. */
    private void requireManagedAndNotPrimary(String name, World world) {
        if (world != null && plugin.getConfig().getBoolean("settings.protect-primary-world", true)
                && Bukkit.getWorlds().get(0).getUID().equals(world.getUID())) {
            throw new WorldOperationException(WorldOperationException.Code.PRIMARY_WORLD_PROTECTED,
                    "The primary world is protected.");
        }
        if (!registry.contains(name)) {
            throw new WorldOperationException(WorldOperationException.Code.NOT_MANAGED,
                    "World is not registered by VWorld.");
        }
    }

    private World checkedWorldForUnload(String name) {
        World world = Bukkit.getWorld(name);
        requireManagedAndNotPrimary(name, world);
        if (world == null) {
            throw new WorldOperationException(WorldOperationException.Code.NOT_LOADED, "World is not loaded.");
        }
        if (!world.getPlayers().isEmpty()) {
            throw new WorldOperationException(WorldOperationException.Code.WORLD_HAS_PLAYERS,
                    "World still contains players.");
        }
        return world;
    }

    private boolean unloadWorldNow(String name) {
        World world = checkedWorldForUnload(name);
        transit.beginUnload(world.getName());
        try {
            boolean unloaded = Bukkit.unloadWorld(world, true);
            if (unloaded) {
                loadedWorldNames.remove(world.getName());
            } else {
                loadedWorldNames.add(world.getName());
            }
            return unloaded;
        } finally {
            transit.endUnload(world.getName());
        }
    }

    /** Rolls back a world folder created by the immediately preceding create operation. */
    private IOException rollbackNewWorld(World world, Path worldFolder) {
        try {
            boolean unloaded;
            if (isFoliaBridgeSupported()) {
                unloaded = discardOnFolia(world);
            } else {
                unloaded = Bukkit.unloadWorld(world, false);
                if (!unloaded) {
                    unloaded = Bukkit.unloadWorld(world, true);
                }
            }
            if (!unloaded) {
                return new IOException("The server refused to unload the newly created world; its folder was left untouched.");
            }
            loadedWorldNames.remove(world.getName());

            Path container = Bukkit.getWorldContainer().toPath().toAbsolutePath().normalize();
            Path normalized = worldFolder.toAbsolutePath().normalize();
            if (!normalized.startsWith(container) || normalized.equals(container)) {
                return new IOException("Refusing to delete a world path outside the server world container.");
            }
            if (Files.exists(normalized)) {
                TrashStore.deleteRecursively(normalized);
            }
            return null;
        } catch (IOException | RuntimeException exception) {
            return new IOException("Failed to completely roll back the newly created world.", exception);
        }
    }

    public void autoLoadManagedWorlds() {
        if (isFolia() && !isFoliaBridgeSupported()) {
            plugin.getLogger().warning("Managed-world auto-loading is disabled on Folia because runtime world loading is not supported by this build/config.");
            return;
        }
        if (!plugin.getConfig().getBoolean("settings.auto-load-managed-worlds", true)) {
            return;
        }

        for (WorldRecord record : registry.all()) {
            if (!record.autoLoad() || Bukkit.getWorld(record.name()) != null) {
                continue;
            }
            if (!isFoliaBridgeSupported() && WorldFolders.resolve(record.name()) == null) {
                // A registered world whose folder was removed by hand must not
                // produce a full stack trace on every startup.
                plugin.getLogger().warning("Skipping auto-load of managed world '" + record.name()
                        + "': its world folder is missing.");
                continue;
            }
            loadWorldAsync(record.name()).whenComplete((world, error) -> {
                if (error != null) {
                    plugin.getLogger().log(Level.SEVERE,
                            "Could not auto-load managed world '" + record.name() + "'.", error);
                } else {
                    plugin.getLogger().info("Auto-loaded managed world '" + world.getName() + "'.");
                }
            });
        }
    }

    private <T> CompletableFuture<T> runLifecycle(Supplier<T> operation) {
        CompletableFuture<T> future = new CompletableFuture<>();
        if (isFolia()) {
            if (!isFoliaBridgeSupported()) {
                future.completeExceptionally(new WorldOperationException(WorldOperationException.Code.UNSUPPORTED,
                        "Runtime world creation/loading/unloading is not supported on this Folia version."));
                return future;
            }
            // The bridge rebuilds a ServerLevel, so it must run on
            // Folia's global region thread (the console/command context).
            Bukkit.getGlobalRegionScheduler().run(plugin, task -> {
                if (future.isDone()) {
                    return;
                }
                try {
                    future.complete(operation.get());
                } catch (Throwable throwable) {
                    future.completeExceptionally(throwable);
                }
            });
            return future;
        }

        // Paper lifecycle uses the supported main-thread Bukkit scheduler.
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (future.isDone()) {
                return;
            }
            try {
                future.complete(operation.get());
            } catch (Throwable throwable) {
                future.completeExceptionally(throwable);
            }
        });
        return future;
    }
}
