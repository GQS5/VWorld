package studio.vack.vworld.world;

import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.plugin.java.JavaPlugin;
import studio.vack.vworld.api.WorldKind;
import studio.vack.vworld.util.WorldNameValidator;
import studio.vack.vworld.world.folia.Folia12111WorldBridge;
import studio.vack.vworld.world.folia.FoliaWorldBridge;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentSkipListSet;
import java.util.concurrent.ExecutionException;
import java.util.function.Supplier;
import java.util.logging.Level;

public final class WorldManager {

    private static final DateTimeFormatter DELETE_STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");

    private final JavaPlugin plugin;
    private final WorldRegistry registry;
    private final TrashStore trashStore;
    private final Set<String> loadedWorldNames = new ConcurrentSkipListSet<>(String.CASE_INSENSITIVE_ORDER);
    /** Cached first world name so tab completion never touches the live world map. */
    private volatile String primaryWorldName;
    /** Serialises trash mutations: the purge deletion can now run off the main thread. */
    private final java.util.concurrent.atomic.AtomicBoolean trashMutation =
            new java.util.concurrent.atomic.AtomicBoolean();
    /** Region-scheduled platform tasks, cancelled when the plugin shuts down. */
    private final Set<io.papermc.paper.threadedregions.scheduler.ScheduledTask> platformTasks =
            java.util.concurrent.ConcurrentHashMap.newKeySet();
    private volatile Boolean folia;

    public WorldManager(JavaPlugin plugin, WorldRegistry registry) {
        this.plugin = plugin;
        this.registry = registry;
        this.trashStore = new TrashStore(plugin.getDataFolder().toPath().resolve("trash"));
        Bukkit.getWorlds().forEach(world -> loadedWorldNames.add(world.getName()));
        this.primaryWorldName = primaryWorldNameFromServer();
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
                                boolean generateStructures, boolean mustCreate, VoidPlatform platform) {
        return FoliaWorldBridge.isSupported()
                ? FoliaWorldBridge.createOrLoad(name, kind, environment, generateStructures, mustCreate, platform)
                : Folia12111WorldBridge.createOrLoad(name, kind, environment, generateStructures, mustCreate, platform);
    }

    private boolean unloadOnFolia(World world, boolean save) {
        return FoliaWorldBridge.isSupported()
                ? FoliaWorldBridge.unload(plugin, world, save)
                : Folia12111WorldBridge.unload(plugin, world, save);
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
        return resolveWorldFolder(record.name()) != null;
    }

    /**
     * Resolves the on-disk folder for a world on both storage layouts used by
     * supported servers.
     *
     * <p>Paper 26.x stores every world as a dimension below the primary world
     * folder ({@code world/dimensions/minecraft/<name>}), while the 1.21.x line
     * keeps {@code <container>/<name>}. A loaded world always reports its real
     * folder, which is preferred.</p>
     *
     * @return the normalized folder, or {@code null} when it does not exist.
     */
    public Path resolveWorldFolder(String name) {
        World loaded = Bukkit.getWorld(name);
        if (loaded != null) {
            return loaded.getWorldFolder().toPath().toAbsolutePath().normalize();
        }
        Path container = Bukkit.getWorldContainer().toPath().toAbsolutePath().normalize();
        Path legacy = findDirectoryIgnoringCase(container, name);
        if (legacy != null && legacy.startsWith(container) && !legacy.equals(container)) {
            return legacy;
        }
        World primary = Bukkit.getWorlds().isEmpty() ? null : Bukkit.getWorlds().get(0);
        if (primary != null) {
            Path stem = modernDimensionStem(container, primary);
            if (stem != null) {
                Path modern = findDirectoryIgnoringCase(
                        stem.resolve("dimensions").resolve("minecraft"), name);
                if (modern != null) {
                    return modern;
                }
            }
        }
        return null;
    }

    /**
     * Resolves a direct child directory, falling back to a unique
     * case-insensitive match. Folia lowercases dimension path names, so a world
     * registered as {@code MyWorld} can live in {@code myworld} on a
     * case-sensitive file system.
     */
    static Path findDirectoryIgnoringCase(Path parent, String name) {
        if (parent == null || name == null || !Files.isDirectory(parent)) {
            return null;
        }
        Path exact = parent.resolve(name);
        if (Files.isDirectory(exact)) {
            return exact;
        }
        List<Path> matches = new ArrayList<>();
        try (var stream = Files.list(parent)) {
            stream.filter(Files::isDirectory)
                    .filter(path -> path.getFileName().toString().equalsIgnoreCase(name))
                    .forEach(matches::add);
        } catch (IOException exception) {
            return null;
        }
        // Ambiguous names are rejected instead of guessing.
        return matches.size() == 1 ? matches.get(0) : null;
    }

    /**
     * Finds the directory that owns the Paper 26.x {@code dimensions/} tree, or
     * {@code null} on the legacy layout. On Paper 26.x the primary world reports
     * its dimension folder ({@code world/dimensions/minecraft/overworld}), so we
     * walk up until we find the stem that actually owns {@code dimensions/}.
     */
    private Path modernDimensionStem(Path container, World primary) {
        Path stem = primary.getWorldFolder().toPath().toAbsolutePath().normalize();
        while (stem != null && stem.startsWith(container)
                && !Files.isDirectory(stem.resolve("dimensions"))) {
            if (stem.equals(container)) {
                stem = null;
            } else {
                stem = stem.getParent();
            }
        }
        return stem;
    }

    /**
     * The folder a world would occupy if it existed now: its current folder when
     * present, otherwise the location implied by the active storage layout.
     */
    public Path expectedWorldFolder(String name) {
        Path existing = resolveWorldFolder(name);
        if (existing != null) {
            return existing;
        }
        Path container = Bukkit.getWorldContainer().toPath().toAbsolutePath().normalize();
        World primary = Bukkit.getWorlds().isEmpty() ? null : Bukkit.getWorlds().get(0);
        if (primary != null) {
            Path stem = modernDimensionStem(container, primary);
            if (stem != null) {
                return stem.resolve("dimensions").resolve("minecraft").resolve(name).normalize();
            }
        }
        return container.resolve(name).normalize();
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
        return runLifecycle(() -> createWorldNow(name, kind));
    }

    public CompletableFuture<World> loadWorldAsync(String name) {
        return runLifecycle(() -> loadWorldNow(name));
    }

    /**
     * Adopts an already loaded world on the platform lifecycle thread. The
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
            startDelete(name, future, 0, 0);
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

    private void startDelete(String name, CompletableFuture<DeleteOutcome> future, int attempt, int evicted) {
        if (future.isDone()) {
            return;
        }
        try {
            World world = Bukkit.getWorld(name);
            if (world == null) {
                finishDelete(name, future, evicted);
                return;
            }
            World primary = Bukkit.getWorlds().isEmpty() ? null : Bukkit.getWorlds().get(0);
            if (primary != null && primary.getUID().equals(world.getUID())
                    && plugin.getConfig().getBoolean("settings.protect-primary-world", true)) {
                future.completeExceptionally(new WorldOperationException(
                        WorldOperationException.Code.PRIMARY_WORLD_PROTECTED,
                        "The primary world is protected."));
                return;
            }
            List<org.bukkit.entity.Player> players = new ArrayList<>(world.getPlayers());
            if (players.isEmpty()) {
                unloadForDelete(name, future, attempt, evicted);
                return;
            }
            if (primary == null) {
                future.completeExceptionally(new WorldOperationException(
                        WorldOperationException.Code.WORLD_HAS_PLAYERS,
                        "Cannot move players out: there is no primary world."));
                return;
            }
            org.bukkit.Location destination = primary.getSpawnLocation();
            List<CompletableFuture<Boolean>> moves = new ArrayList<>(players.size());
            for (org.bukkit.entity.Player player : players) {
                moves.add(player.teleportAsync(destination));
            }
            CompletableFuture.allOf(moves.toArray(CompletableFuture[]::new))
                    .whenComplete((ignored, error) -> {
                        if (error != null) {
                            future.completeExceptionally(new WorldOperationException(
                                    WorldOperationException.Code.WORLD_HAS_PLAYERS,
                                    "Players could not be moved out of the world.", unwrapCompletion(error)));
                            return;
                        }
                        scheduleLifecycle(() -> unloadForDelete(name, future, 0, players.size()));
                    });
        } catch (Throwable failure) {
            future.completeExceptionally(failure);
        }
    }

    private void unloadForDelete(String name, CompletableFuture<DeleteOutcome> future, int attempt, int evicted) {
        if (future.isDone()) {
            return;
        }
        unloadWorldAsync(name).whenComplete((unloaded, error) -> {
            if (error == null && Boolean.TRUE.equals(unloaded)) {
                scheduleLifecycle(() -> finishDelete(name, future, evicted));
                return;
            }
            Throwable root = unwrapCompletion(error);
            if (root instanceof WorldOperationException operation
                    && operation.code() == WorldOperationException.Code.WORLD_HAS_PLAYERS
                    && attempt < 3) {
                // A just-finished async teleport can still be reflected in the
                // world's player list for a tick; retry briefly.
                Bukkit.getGlobalRegionScheduler().runDelayed(plugin,
                        task -> unloadForDelete(name, future, attempt + 1, evicted), 2L);
                return;
            }
            if (root instanceof WorldOperationException operation
                    && operation.code() == WorldOperationException.Code.NOT_LOADED) {
                scheduleLifecycle(() -> finishDelete(name, future, evicted));
                return;
            }
            future.completeExceptionally(root != null
                    ? root
                    : new WorldOperationException(WorldOperationException.Code.WORLD_STILL_LOADED,
                            "The server refused to unload the world."));
        });
    }

    /**
     * Runs on the lifecycle thread: moves the folder to the trash and
     * unregisters the world. Delete joins the same trash guard as restore and
     * purge, so an in-flight purge can never delete a world between the folder
     * move and the metadata write. The guard is only held briefly; if it is
     * busy, the delete is retried on the next ticks instead of blocking.
     */
    private void finishDelete(String name, CompletableFuture<DeleteOutcome> future, int evicted) {
        if (future.isDone()) {
            return;
        }
        if (!trashMutation.compareAndSet(false, true)) {
            Bukkit.getGlobalRegionScheduler().runDelayed(plugin,
                    task -> finishDelete(name, future, evicted), 2L);
            return;
        }
        try {
            Path trash = deleteWorld(name);
            future.complete(new DeleteOutcome(evicted, trash));
        } catch (Throwable failure) {
            future.completeExceptionally(failure);
        } finally {
            trashMutation.set(false);
        }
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
        if (isFoliaBridgeSupported()) {
            // Every Folia unload saves its regions without blocking the global
            // thread: joining region-save futures on a tick thread can deadlock.
            CompletableFuture<Boolean> outer = new CompletableFuture<>();
            Bukkit.getGlobalRegionScheduler().run(plugin, task -> {
                try {
                    World world = checkedWorldForUnload(name);
                    CompletableFuture<Boolean> unloading = FoliaWorldBridge.isSupported()
                            ? FoliaWorldBridge.unloadAsync(plugin, world, true)
                            : Folia12111WorldBridge.unloadAsync(plugin, world, true);
                    unloading.whenComplete((ok, error) -> {
                        if (error != null) {
                            outer.completeExceptionally(error);
                        } else {
                            if (Boolean.TRUE.equals(ok)) {
                                loadedWorldNames.remove(world.getName());
                            }
                            outer.complete(ok);
                        }
                    });
                } catch (Throwable failure) {
                    outer.completeExceptionally(failure);
                }
            });
            return outer;
        }
        return runLifecycle(() -> unloadWorldNow(name));
    }

    /**
     * Adopts an already loaded world into the registry without creating or
     * moving anything on disk.
     *
     * <p>The world must be loaded so the environment comes from the live world
     * rather than from a guessed {@code level.dat} parse. The kind is supplied by
     * the operator because a Void world is indistinguishable from a normal one
     * once chunks exist.</p>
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
        World world = Bukkit.getWorld(name);
        if (world == null) {
            throw new WorldOperationException(WorldOperationException.Code.NOT_LOADED,
                    "World must be loaded before it can be imported.");
        }
        if (registry.contains(world.getName())) {
            throw new WorldOperationException(WorldOperationException.Code.ALREADY_MANAGED,
                    "World is already registered.");
        }
        Path folder = world.getWorldFolder().toPath().toAbsolutePath().normalize();
        if (!Files.isDirectory(folder)) {
            throw new WorldOperationException(WorldOperationException.Code.FOLDER_MISSING,
                    "World folder does not exist.");
        }
        WorldRecord record = new WorldRecord(
                world.getName(), kind, world.getEnvironment(), true, System.currentTimeMillis());
        try {
            registry.register(record);
        } catch (IllegalStateException alreadyRegistered) {
            throw new WorldOperationException(WorldOperationException.Code.ALREADY_MANAGED,
                    "World is already registered.", alreadyRegistered);
        } catch (IOException persistenceFailure) {
            throw new WorldOperationException(WorldOperationException.Code.REGISTRY_SAVE_FAILED,
                    "World import could not be persisted.", persistenceFailure);
        }
        loadedWorldNames.add(world.getName());
        return record;
    }

    /**
     * Removes a managed world. The folder is first moved into
     * {@code plugins/VWorld/trash/} so the operator can restore it; only after
     * that move succeeds is the registry entry removed. A failed registry write
     * moves the folder back, and an incomplete restore is reported as critical.
     *
     * @return the trash folder, or {@code null} when the world had no folder.
     * @throws WorldOperationException when the world is loaded, protected, or a
     *                                 move/persistence step fails.
     */
    public Path deleteWorld(String name) {
        if (isFolia() && !isFoliaBridgeSupported()) {
            throw new WorldOperationException(WorldOperationException.Code.UNSUPPORTED,
                    "Runtime world lifecycle operations are not supported on Folia.");
        }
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

        Path folder = resolveWorldFolder(record.name());
        Path trash = null;
        if (folder != null) {
            Path container = Bukkit.getWorldContainer().toPath().toAbsolutePath().normalize();
            Path normalized = folder.toAbsolutePath().normalize();
            if (!normalized.startsWith(container) || normalized.equals(container)) {
                throw new WorldOperationException(WorldOperationException.Code.DELETE_FAILED,
                        "Refusing to touch a world folder outside the server container.");
            }
            Path trashRoot = trashStore.trashRoot();
            String stamp = LocalDateTime.now().format(DELETE_STAMP);
            Path target = trashRoot.resolve(record.name() + "-" + stamp + "-" + System.nanoTime());
            String originalPath = TrashStore.relativeToContainer(container, normalized).orElse(null);
            long deletedAt = System.currentTimeMillis();
            try {
                Files.createDirectories(trashRoot);
                Files.move(normalized, target);
            } catch (IOException moveFailure) {
                throw new WorldOperationException(WorldOperationException.Code.DELETE_FAILED,
                        "World folder could not be moved to the trash directory.", moveFailure);
            }
            trash = target;
            try {
                trashStore.writeMetadata(target, new TrashMetadata(
                        record.name(), record.kind(), record.environment(), record.autoLoad(),
                        record.createdAt(), deletedAt, originalPath));
            } catch (IOException metadataFailure) {
                try {
                    Files.move(target, normalized);
                    trash = null;
                    deleteTrashMetadataQuietly(target);
                } catch (IOException restoreFailure) {
                    metadataFailure.addSuppressed(restoreFailure);
                    throw new WorldOperationException(WorldOperationException.Code.ROLLBACK_FAILED,
                            "World folder was moved to trash but its restore metadata could not be written, and the folder could not be moved back.",
                            metadataFailure);
                }
                throw new WorldOperationException(WorldOperationException.Code.DELETE_FAILED,
                        "World folder was moved back because its trash restore metadata could not be written.",
                        metadataFailure);
            }
        }

        try {
            registry.unregister(record.name());
        } catch (IOException persistenceFailure) {
            if (trash != null) {
                try {
                    Files.move(trash, folder);
                    deleteTrashMetadataQuietly(trash);
                    trash = null;
                } catch (IOException restoreFailure) {
                    persistenceFailure.addSuppressed(restoreFailure);
                    throw new WorldOperationException(WorldOperationException.Code.ROLLBACK_FAILED,
                            "Registry save failed and the world folder could not be restored from trash.",
                            persistenceFailure);
                }
            }
            throw new WorldOperationException(WorldOperationException.Code.REGISTRY_SAVE_FAILED,
                    "World could not be removed from the registry.", persistenceFailure);
        }
        loadedWorldNames.remove(record.name());
        return trash;
    }

    /** The trash root directory ({@code plugins/VWorld/trash/}). */
    public Path getTrashRoot() {
        return trashStore.trashRoot();
    }

    /** Lists every entry currently in the trash, newest deletion first. */
    public List<TrashEntry> listTrashEntries() throws IOException {
        return trashStore.listEntries();
    }

    /**
     * Restores a trashed world folder to its original location. When readable
     * metadata is present the world is registered again with its original kind,
     * environment, auto-load flag and creation time; the world is <em>not</em>
     * loaded. Legacy entries without metadata have their folder restored but
     * are deliberately not guessed into the registry.
     *
     * @return the restored entry, with {@code folder} pointing at the restored location
     */
    public TrashEntry restoreTrashEntry(String selector) {
        if (!trashMutation.compareAndSet(false, true)) {
            throw new WorldOperationException(WorldOperationException.Code.TRASH_RESTORE_FAILED,
                    "Another trash operation is still running; try again when it finishes.");
        }
        try {
            return restoreTrashEntryNow(selector);
        } finally {
            trashMutation.set(false);
        }
    }

    private TrashEntry restoreTrashEntryNow(String selector) {
        TrashEntry entry = resolveTrashEntry(selector, WorldOperationException.Code.TRASH_RESTORE_FAILED);
        if (!trashStore.isTrashEntryFolder(entry.folder())) {
            throw new WorldOperationException(WorldOperationException.Code.TRASH_ENTRY_NOT_FOUND,
                    "Trash entry folder is missing.");
        }
        String invalid = WorldNameValidator.validate(entry.worldName());
        if (invalid != null) {
            throw new WorldOperationException(WorldOperationException.Code.TRASH_TARGET_INVALID, invalid);
        }
        if (Bukkit.getWorld(entry.worldName()) != null || loadedWorldNames.contains(entry.worldName())) {
            throw new WorldOperationException(WorldOperationException.Code.TRASH_WORLD_LOADED,
                    "World is already loaded.");
        }
        if (registry.contains(entry.worldName())) {
            throw new WorldOperationException(WorldOperationException.Code.TRASH_WORLD_MANAGED,
                    "World is already registered.");
        }
        Path target = resolveRestoreTarget(entry);
        if (Files.exists(target)) {
            throw new WorldOperationException(WorldOperationException.Code.TRASH_TARGET_EXISTS,
                    "The original world folder location already exists.");
        }
        try {
            Path parent = target.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.move(entry.folder(), target);
        } catch (IOException moveFailure) {
            throw new WorldOperationException(WorldOperationException.Code.TRASH_RESTORE_FAILED,
                    "Trash folder could not be moved back to its original location.", moveFailure);
        }
        TrashEntry restored = entry.withFolder(target);
        if (!entry.canRegister()) {
            plugin.getLogger().warning("Restored legacy trash entry '" + entry.id()
                    + "' without registering it because no readable trash metadata is present.");
            return restored;
        }
        try {
            registry.register(new WorldRecord(entry.worldName(), entry.kind(), entry.environment(),
                    entry.autoLoad(), entry.createdAt()));
        } catch (IllegalStateException alreadyRegistered) {
            moveTrashFolderBack(entry, target, alreadyRegistered);
            throw new WorldOperationException(WorldOperationException.Code.TRASH_WORLD_MANAGED,
                    "World is already registered.", alreadyRegistered);
        } catch (IOException | RuntimeException registrationFailure) {
            moveTrashFolderBack(entry, target, registrationFailure);
            throw new WorldOperationException(WorldOperationException.Code.REGISTRY_SAVE_FAILED,
                    "Restored world folder could not be registered.", registrationFailure);
        }
        deleteTrashMetadataQuietly(entry.folder());
        loadedWorldNames.remove(entry.worldName());
        return restored;
    }

    /**
     * Permanently deletes one trash entry. Only a verified direct child of the
     * trash root (and its sibling metadata file) can be removed; a live world
     * folder is never a valid target.
     */
    public TrashEntry purgeTrashEntry(String selector) {
        if (!trashMutation.compareAndSet(false, true)) {
            throw new WorldOperationException(WorldOperationException.Code.TRASH_PURGE_FAILED,
                    "Another trash operation is still running; try again when it finishes.");
        }
        try {
            return purgeTrashEntryNow(selector);
        } finally {
            trashMutation.set(false);
        }
    }

    /**
     * Purges a trash entry on the async scheduler. Deleting a large world tree
     * can take seconds, so it must not block a server tick. Restore and purge
     * are serialised by an internal guard because they move or delete the same
     * folders.
     */
    public CompletableFuture<TrashEntry> purgeTrashEntryAsync(String selector) {
        CompletableFuture<TrashEntry> future = new CompletableFuture<>();
        Bukkit.getAsyncScheduler().runNow(plugin, task -> {
            try {
                future.complete(purgeTrashEntry(selector));
            } catch (Throwable failure) {
                future.completeExceptionally(failure);
            }
        });
        return future;
    }

    private TrashEntry purgeTrashEntryNow(String selector) {
        TrashEntry entry = resolveTrashEntry(selector, WorldOperationException.Code.TRASH_PURGE_FAILED);
        if (!trashStore.isTrashEntryFolder(entry.folder())) {
            throw new WorldOperationException(WorldOperationException.Code.TRASH_ENTRY_NOT_FOUND,
                    "Trash entry folder is missing.");
        }
        try {
            TrashStore.deleteRecursively(entry.folder());
        } catch (IOException deleteFailure) {
            throw new WorldOperationException(WorldOperationException.Code.TRASH_PURGE_FAILED,
                    "Trash entry could not be permanently deleted.", deleteFailure);
        }
        deleteTrashMetadataQuietly(entry.folder());
        return entry;
    }

    private TrashEntry resolveTrashEntry(String selector, WorldOperationException.Code ioFailureCode) {
        try {
            return trashStore.resolve(selector);
        } catch (IOException exception) {
            throw new WorldOperationException(ioFailureCode,
                    "Could not read the trash directory.", exception);
        }
    }

    private Path resolveRestoreTarget(TrashEntry entry) {
        Path container = Bukkit.getWorldContainer().toPath().toAbsolutePath().normalize();
        Path target;
        if (entry.originalPath() != null && !entry.originalPath().isBlank()) {
            target = TrashStore.resolveOriginalPath(container, entry)
                    .orElseThrow(() -> new WorldOperationException(
                            WorldOperationException.Code.TRASH_TARGET_INVALID,
                            "Recorded original folder path is invalid."));
        } else {
            target = expectedWorldFolder(entry.worldName());
        }
        Path normalized = target.toAbsolutePath().normalize();
        Path fileName = normalized.getFileName();
        if (!normalized.startsWith(container) || normalized.equals(container) || fileName == null
                || !fileName.toString().equalsIgnoreCase(entry.worldName())) {
            throw new WorldOperationException(WorldOperationException.Code.TRASH_TARGET_INVALID,
                    "Restore target is not a valid world folder inside the server container.");
        }
        return normalized;
    }

    private void moveTrashFolderBack(TrashEntry entry, Path restoredTarget, Throwable failure) {
        try {
            Files.move(restoredTarget, entry.folder());
        } catch (IOException rollbackFailure) {
            failure.addSuppressed(rollbackFailure);
            throw new WorldOperationException(WorldOperationException.Code.ROLLBACK_FAILED,
                    "Restored world folder could not be moved back to trash after registration failed.",
                    failure);
        }
    }

    private void deleteTrashMetadataQuietly(Path trashFolder) {
        try {
            trashStore.deleteMetadata(trashFolder);
        } catch (IOException exception) {
            plugin.getLogger().log(Level.WARNING,
                    "Could not delete trash metadata beside '" + trashFolder.getFileName() + "'.", exception);
        }
    }

    private World createWorldNow(String name, WorldKind kind) {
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

        Path container = Bukkit.getWorldContainer().toPath().toAbsolutePath().normalize();
        Path worldFolder = container.resolve(name).normalize();
        if (!worldFolder.startsWith(container)) {
            throw new WorldOperationException(WorldOperationException.Code.INVALID_NAME, "World path is not valid.");
        }
        if (resolveWorldFolder(name) != null) {
            throw new WorldOperationException(WorldOperationException.Code.FOLDER_EXISTS, "World folder already exists.");
        }

        World world;
        VoidPlatform platform = kind == WorldKind.VOID
                ? VoidPlatform.from(plugin.getConfig()) : VoidPlatform.disabled();
        if (isFoliaBridgeSupported()) {
            world = createOnFolia(name, kind, World.Environment.NORMAL, kind == WorldKind.NORMAL, true, platform);
        } else {
            WorldCreator creator = new WorldCreator(name)
                    .environment(World.Environment.NORMAL)
                    .generateStructures(kind == WorldKind.NORMAL);
            if (kind == WorldKind.VOID) {
                creator.generator(new VoidWorldGenerator(platform));
            }
            world = creator.createWorld();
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
                int spawnY = platform.enabled()
                        ? platform.spawnY()
                        : plugin.getConfig().getInt("settings.void-spawn-y", 80);
                spawnY = Math.max(world.getMinHeight() + 1,
                        Math.min(spawnY, world.getMaxHeight() - 2));
                if (!world.setSpawnLocation(0, spawnY, 0, 0.0f)) {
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
                    World.Environment.NORMAL,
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

    private World loadWorldNow(String name) {
        WorldRecord record = registry.get(name)
                .orElseThrow(() -> new WorldOperationException(WorldOperationException.Code.NOT_MANAGED,
                        "World is not registered by VWorld."));
        World alreadyLoaded = Bukkit.getWorld(record.name());
        if (alreadyLoaded != null) {
            throw new WorldOperationException(WorldOperationException.Code.ALREADY_LOADED, "World is already loaded.");
        }

        if (!isFoliaBridgeSupported() && resolveWorldFolder(record.name()) == null) {
            throw new WorldOperationException(WorldOperationException.Code.FOLDER_MISSING, "World folder does not exist.");
        }

        World world;
        VoidPlatform platform = record.kind() == WorldKind.VOID
                ? VoidPlatform.from(plugin.getConfig()) : VoidPlatform.disabled();
        if (isFoliaBridgeSupported()) {
            world = createOnFolia(record.name(), record.kind(), record.environment(),
                    record.kind() == WorldKind.NORMAL, false, platform);
        } else {
            WorldCreator creator = new WorldCreator(record.name())
                    .environment(record.environment())
                    .generateStructures(record.kind() == WorldKind.NORMAL);
            if (record.kind() == WorldKind.VOID) {
                creator.generator(new VoidWorldGenerator(platform));
            }
            world = creator.createWorld();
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
            platform.ensure(plugin, world, platformTasks::add);
            platform.ensureSpawn(plugin, world, platformTasks::add);
        } catch (RuntimeException failure) {
            plugin.getLogger().log(Level.WARNING,
                    "Could not schedule the Void starter platform for '" + world.getName() + "'.", failure);
        }
    }

    /**
     * Cancels region-scheduled platform work. Region tasks have no plugin-wide
     * cancel in the 1.21.1 scheduler API, so each one is tracked and cancelled
     * individually; must be called before the plugin is disabled.
     */
    public void shutdown() {
        for (io.papermc.paper.threadedregions.scheduler.ScheduledTask task : platformTasks) {
            task.cancel();
        }
        platformTasks.clear();
    }

    private World checkedWorldForUnload(String name) {
        World world = Bukkit.getWorld(name);
        // Protect the primary world before the registry check so an explicit
        // unload of the server's main world reports the real reason.
        if (world != null && plugin.getConfig().getBoolean("settings.protect-primary-world", true)) {
            World primary = Bukkit.getWorlds().isEmpty() ? null : Bukkit.getWorlds().get(0);
            if (primary != null && primary.getUID().equals(world.getUID())) {
                throw new WorldOperationException(WorldOperationException.Code.PRIMARY_WORLD_PROTECTED,
                        "The primary world is protected.");
            }
        }
        if (!registry.contains(name)) {
            throw new WorldOperationException(WorldOperationException.Code.NOT_MANAGED, "World is not registered by VWorld.");
        }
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
        boolean unloaded = isFoliaBridgeSupported()
                ? unloadOnFolia(world, true)
                : Bukkit.unloadWorld(world, true);
        if (unloaded) {
            loadedWorldNames.remove(world.getName());
        }
        return unloaded;
    }

    /** Rolls back a world folder created by the immediately preceding create operation. */
    private IOException rollbackNewWorld(World world, Path worldFolder) {
        try {
            boolean unloaded;
            if (isFoliaBridgeSupported()) {
                unloaded = unloadOnFolia(world, false);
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
            if (!isFoliaBridgeSupported() && resolveWorldFolder(record.name()) == null) {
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
