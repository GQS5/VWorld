package studio.vack.vworld.world;

import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;
import studio.vack.vworld.util.WorldNameValidator;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.logging.Level;

/**
 * Moves unloaded world folders into the trash, back out of it, or deletes them
 * for good. Every step that touches both the folder and the registry rolls the
 * folder back when the registry write fails.
 */
final class TrashService {

    private static final DateTimeFormatter DELETE_STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");

    private final JavaPlugin plugin;
    private final WorldRegistry registry;
    private final TrashStore trashStore;
    /** Serialises trash mutations: the purge deletion runs off the main thread. */
    private final AtomicBoolean trashMutation = new AtomicBoolean();
    /** Worlds whose folder must not be loaded or created meanwhile. */
    private final Set<String> moving = ConcurrentHashMap.newKeySet();

    TrashService(JavaPlugin plugin, WorldRegistry registry) {
        this.plugin = plugin;
        this.registry = registry;
        this.trashStore = new TrashStore(plugin.getDataFolder().toPath().resolve("trash"));
    }

    /** Claims the trash for one mutation; {@code false} while another one runs. */
    boolean tryLock() {
        return trashMutation.compareAndSet(false, true);
    }

    void unlock() {
        trashMutation.set(false);
    }

    /** Whether this world's folder is on its way into or out of the trash. */
    boolean isMoving(String worldName) {
        return moving.contains(key(worldName));
    }

    private static String key(String worldName) {
        return worldName.toLowerCase(Locale.ROOT);
    }

    /**
     * Moves an unloaded managed world into the trash and unregisters it. Must
     * start on the global region, with the trash {@linkplain #tryLock claimed}
     * and after checking that the world may be deleted; the claim is released
     * when the result completes. Files are only touched off the server threads,
     * because a trash on another disk needs a full copy.
     *
     * <p>Order matters for a crash: the trash entry is complete and described
     * before the world is unregistered, and only then is a copied source
     * deleted.</p>
     *
     * @param folder the world's folder, or {@code null} when it has none
     * @return the trash folder, or {@code null} when the world had no folder
     */
    CompletableFuture<Path> moveToTrash(WorldRecord record, Path folder) {
        moving.add(key(record.name()));
        return async(() -> folder == null ? null : moveFolderToTrash(record, folder))
                .thenCompose(moved -> global(() -> tryUnregister(record))
                        .thenCompose(failure -> async(() -> finishDelete(moved, failure))))
                .whenComplete((trash, error) -> {
                    moving.remove(key(record.name()));
                    unlock();
                });
    }

    private record Moved(Path source, Path target, boolean copied) {
    }

    private Moved moveFolderToTrash(WorldRecord record, Path folder) {
        Path container = Bukkit.getWorldContainer().toPath().toAbsolutePath().normalize();
        Path source = folder.toAbsolutePath().normalize();
        if (!source.startsWith(container) || source.equals(container)) {
            throw new WorldOperationException(WorldOperationException.Code.DELETE_FAILED,
                    "Refusing to touch a world folder outside the server container.");
        }
        Path trashRoot = trashStore.trashRoot();
        String stamp = LocalDateTime.now().format(DELETE_STAMP);
        Path target = trashRoot.resolve(record.name() + "-" + stamp + "-" + System.nanoTime());
        long deletedAt = System.currentTimeMillis();
        Moved moved;
        try {
            Files.createDirectories(trashRoot);
            trashStore.deletePartialCopies();
            moved = new Moved(source, target, TrashStore.transfer(source, target));
        } catch (IOException moveFailure) {
            throw new WorldOperationException(WorldOperationException.Code.DELETE_FAILED,
                    "World folder could not be moved to the trash directory.", moveFailure);
        }
        try {
            trashStore.writeMetadata(target, new TrashMetadata(
                    record.name(), record.kind(), record.environment(), record.autoLoad(),
                    record.createdAt(), deletedAt,
                    TrashStore.relativeToContainer(container, source).orElse(null)));
        } catch (IOException metadataFailure) {
            undo(moved, metadataFailure, "World folder was moved to trash but its restore metadata could not "
                    + "be written, and the folder could not be moved back.");
            deleteTrashMetadataQuietly(target);
            throw new WorldOperationException(WorldOperationException.Code.DELETE_FAILED,
                    "World folder was moved back because its trash restore metadata could not be written.",
                    metadataFailure);
        }
        return moved;
    }

    private Exception tryUnregister(WorldRecord record) {
        try {
            registry.unregister(record.name());
            return null;
        } catch (IOException | RuntimeException failure) {
            return failure;
        }
    }

    private Path finishDelete(Moved moved, Exception registryFailure) {
        if (registryFailure != null) {
            if (moved != null) {
                undo(moved, registryFailure,
                        "Registry save failed and the world folder could not be restored from trash.");
                deleteTrashMetadataQuietly(moved.target());
            }
            throw new WorldOperationException(WorldOperationException.Code.REGISTRY_SAVE_FAILED,
                    "World could not be removed from the registry.", registryFailure);
        }
        if (moved == null) {
            return null;
        }
        discardSource(moved);
        return moved.target();
    }

    private static void undo(Moved moved, Exception reason, String message) {
        try {
            TrashStore.undoTransfer(moved.source(), moved.target(), moved.copied());
        } catch (IOException rollbackFailure) {
            reason.addSuppressed(rollbackFailure);
            throw new WorldOperationException(WorldOperationException.Code.ROLLBACK_FAILED, message, reason);
        }
    }

    private void discardSource(Moved moved) {
        if (!moved.copied()) {
            return;
        }
        try {
            TrashStore.deleteRecursively(moved.source());
        } catch (IOException leftover) {
            // The copy is complete and recorded, so the move did succeed.
            plugin.getLogger().log(Level.WARNING, "World folder was moved, but leftovers remain at "
                    + moved.source() + ". Delete them by hand.", leftover);
        }
    }

    private <T> CompletableFuture<T> async(Supplier<T> step) {
        return submit(task -> Bukkit.getAsyncScheduler().runNow(plugin, ignored -> task.run()), step);
    }

    private <T> CompletableFuture<T> global(Supplier<T> step) {
        return submit(task -> Bukkit.getGlobalRegionScheduler().run(plugin, ignored -> task.run()), step);
    }

    private static <T> CompletableFuture<T> submit(Consumer<Runnable> scheduler, Supplier<T> step) {
        CompletableFuture<T> result = new CompletableFuture<>();
        try {
            scheduler.accept(() -> {
                try {
                    result.complete(step.get());
                } catch (Throwable failure) {
                    result.completeExceptionally(failure);
                }
            });
        } catch (RuntimeException rejected) {
            result.completeExceptionally(rejected);
        }
        return result;
    }

    /** The trash root directory ({@code plugins/VWorld/trash/}). */
    Path root() {
        return trashStore.trashRoot();
    }

    /** Lists every entry currently in the trash, newest deletion first. */
    List<TrashEntry> list() throws IOException {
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
    TrashEntry restore(String selector) {
        claimForRestore();
        RestorePlan plan = null;
        try {
            plan = planRestore(selector);
            Moved moved = moveOutOfTrash(plan);
            return finishRestore(plan, moved, tryRegister(plan.entry()));
        } finally {
            releaseRestore(plan);
        }
    }

    /**
     * Same as {@link #restore}, without touching files on a server thread. Must
     * start on the global region.
     */
    CompletableFuture<TrashEntry> restoreAsync(String selector) {
        RestorePlan plan = null;
        try {
            claimForRestore();
            try {
                plan = planRestore(selector);
            } finally {
                if (plan == null) {
                    unlock();
                }
            }
        } catch (RuntimeException refused) {
            return CompletableFuture.failedFuture(refused);
        }
        RestorePlan planned = plan;
        return async(() -> moveOutOfTrash(planned))
                .thenCompose(moved -> global(() -> tryRegister(planned.entry()))
                        .thenCompose(failure -> async(() -> finishRestore(planned, moved, failure))))
                .whenComplete((restored, error) -> releaseRestore(planned));
    }

    private record RestorePlan(TrashEntry entry, Path target) {
    }

    private void claimForRestore() {
        if (!tryLock()) {
            throw new WorldOperationException(WorldOperationException.Code.TRASH_RESTORE_FAILED,
                    "Another trash operation is still running; try again when it finishes.");
        }
    }

    private void releaseRestore(RestorePlan plan) {
        if (plan != null) {
            moving.remove(key(plan.entry().worldName()));
        }
        unlock();
    }

    private RestorePlan planRestore(String selector) {
        TrashEntry entry = resolve(selector, WorldOperationException.Code.TRASH_RESTORE_FAILED);
        if (!trashStore.isTrashEntryFolder(entry.folder())) {
            throw new WorldOperationException(WorldOperationException.Code.TRASH_ENTRY_NOT_FOUND,
                    "Trash entry folder is missing.");
        }
        String invalid = WorldNameValidator.validate(entry.worldName());
        if (invalid != null) {
            throw new WorldOperationException(WorldOperationException.Code.TRASH_TARGET_INVALID, invalid);
        }
        if (Bukkit.getWorld(entry.worldName()) != null) {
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
        moving.add(key(entry.worldName()));
        return new RestorePlan(entry, target);
    }

    private Moved moveOutOfTrash(RestorePlan plan) {
        Path source = plan.entry().folder();
        try {
            Path parent = plan.target().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            return new Moved(source, plan.target(), TrashStore.transfer(source, plan.target()));
        } catch (IOException moveFailure) {
            throw new WorldOperationException(WorldOperationException.Code.TRASH_RESTORE_FAILED,
                    "Trash folder could not be moved back to its original location.", moveFailure);
        }
    }

    private Exception tryRegister(TrashEntry entry) {
        if (!entry.canRegister()) {
            return null;
        }
        try {
            registry.register(new WorldRecord(entry.worldName(), entry.kind(), entry.environment(),
                    entry.autoLoad(), entry.createdAt()));
            return null;
        } catch (IOException | RuntimeException failure) {
            return failure;
        }
    }

    private TrashEntry finishRestore(RestorePlan plan, Moved moved, Exception registryFailure) {
        TrashEntry entry = plan.entry();
        if (registryFailure != null) {
            undo(moved, registryFailure,
                    "Restored world folder could not be moved back to trash after registration failed.");
            throw registryFailure instanceof IllegalStateException
                    ? new WorldOperationException(WorldOperationException.Code.TRASH_WORLD_MANAGED,
                            "World is already registered.", registryFailure)
                    : new WorldOperationException(WorldOperationException.Code.REGISTRY_SAVE_FAILED,
                            "Restored world folder could not be registered.", registryFailure);
        }
        discardSource(moved);
        if (entry.canRegister()) {
            deleteTrashMetadataQuietly(entry.folder());
        } else {
            plugin.getLogger().warning("Restored legacy trash entry '" + entry.id()
                    + "' without registering it because no readable trash metadata is present.");
        }
        return entry.withFolder(plan.target());
    }

    /**
     * Permanently deletes one trash entry. Only a verified direct child of the
     * trash root (and its sibling metadata file) can be removed; a live world
     * folder is never a valid target.
     */
    TrashEntry purge(String selector) {
        if (!tryLock()) {
            throw new WorldOperationException(WorldOperationException.Code.TRASH_PURGE_FAILED,
                    "Another trash operation is still running; try again when it finishes.");
        }
        try {
            return purgeNow(selector);
        } finally {
            unlock();
        }
    }

    /**
     * Purges a trash entry on the async scheduler. Deleting a large world tree
     * can take seconds, so it must not block a server tick. Restore and purge
     * are serialised by an internal guard because they move or delete the same
     * folders.
     */
    CompletableFuture<TrashEntry> purgeAsync(String selector) {
        CompletableFuture<TrashEntry> future = new CompletableFuture<>();
        Bukkit.getAsyncScheduler().runNow(plugin, task -> {
            try {
                future.complete(purge(selector));
            } catch (Throwable failure) {
                future.completeExceptionally(failure);
            }
        });
        return future;
    }

    private TrashEntry purgeNow(String selector) {
        TrashEntry entry = resolve(selector, WorldOperationException.Code.TRASH_PURGE_FAILED);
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

    private TrashEntry resolve(String selector, WorldOperationException.Code ioFailureCode) {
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
            target = WorldFolders.expected(entry.worldName());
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

    private void deleteTrashMetadataQuietly(Path trashFolder) {
        try {
            trashStore.deleteMetadata(trashFolder);
        } catch (IOException exception) {
            plugin.getLogger().log(Level.WARNING,
                    "Could not delete trash metadata beside '" + trashFolder.getFileName() + "'.", exception);
        }
    }
}
