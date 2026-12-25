package studio.vack.vworld.api;

import org.bukkit.World;
import org.bukkit.entity.Player;
import studio.vack.vworld.world.TrashEntry;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * Public service API exposed through Bukkit's ServicesManager.
 *
 * <p>All lifecycle operations are asynchronous and complete exceptionally with
 * a {@link studio.vack.vworld.world.WorldOperationException} when the platform
 * cannot run them (for example a Folia build the built-in bridge does not support).
 * Implementations added after 1.0.0 are default methods so existing consumers
 * keep compiling and linking.</p>
 *
 * <p>Lifecycle methods ({@code create*}, {@code loadWorld}, {@code unloadWorld},
 * {@code importWorld}, {@code deleteWorld}, {@code teleportPlayer}) may be
 * called from any thread. The asynchronous trash methods
 * ({@code restoreTrashEntryAsync}, {@code purgeTrashEntryAsync}) are likewise
 * safe from any thread. The synchronous snapshot, trash and configuration
 * methods ({@code getWorldInfo}, {@code getTrashEntries},
 * {@code restoreTrashEntry}, {@code purgeTrashEntry}, {@code setEndBlocked},
 * {@code setNetherBlocked}, {@code reload}) read live server state and must be
 * called from the server thread (Paper) or the appropriate region thread
 * (Folia).</p>
 */
public interface VWorldApi {

    String getVersion();

    /** Names of every world registered as managed by VWorld. */
    Set<String> getManagedWorldNames();

    /** Whether VWorld manages the named world. */
    boolean isManaged(String worldName);

    /** Names of every currently loaded world. */
    default Set<String> getLoadedWorldNames() {
        return Set.of();
    }

    /** Whether the named world is currently loaded. */
    default boolean isLoaded(String worldName) {
        return worldName != null && getLoadedWorldNames().contains(worldName);
    }

    /** Snapshot for a managed or loaded world, or empty when neither applies. */
    default Optional<WorldInfo> getWorldInfo(String worldName) {
        return Optional.empty();
    }

    /** Whether this server is running Folia. */
    default boolean isFolia() {
        return false;
    }

    /** Whether the built-in Folia world bridge is available on this server. */
    default boolean isFoliaBridgeEnabled() {
        return false;
    }

    /** Whether runtime world create/load/unload/import/delete can run here. */
    default boolean isLifecycleSupported() {
        return !isFolia();
    }

    /** Creates a world of the given kind and completes with the loaded world. */
    CompletableFuture<World> createWorld(String worldName, WorldKind kind);

    /**
     * Creates a world with a fixed seed. The default keeps older implementations
     * linking and fails rather than silently using another seed.
     */
    default CompletableFuture<World> createWorld(String worldName, WorldKind kind, long seed) {
        return CompletableFuture.failedFuture(unsupported());
    }

    /** Creates an empty Void world. */
    CompletableFuture<World> createVoidWorld(String worldName);

    /** Creates a normal Overworld. */
    CompletableFuture<World> createNormalWorld(String worldName);

    /** Loads a managed, unloaded world. */
    default CompletableFuture<World> loadWorld(String worldName) {
        return CompletableFuture.failedFuture(unsupported());
    }

    /** Safely unloads a loaded managed world, saving it first. */
    default CompletableFuture<Boolean> unloadWorld(String worldName) {
        return CompletableFuture.failedFuture(unsupported());
    }

    /**
     * Adopts a loaded world into VWorld management, or loads and adopts an
     * existing world folder.
     */
    default CompletableFuture<WorldInfo> importWorld(String worldName, WorldKind kind) {
        return CompletableFuture.failedFuture(unsupported());
    }

    /**
     * Deletes a managed world exactly like the command: occupants are moved to
     * the primary world, the world is unloaded (with retries), and its folder is
     * moved to the VWorld trash (restorable); its registry entry is then removed.
     */
    default CompletableFuture<Boolean> deleteWorld(String worldName) {
        return CompletableFuture.failedFuture(unsupported());
    }

    /** Whether End portal travel is currently blocked for ordinary players. */
    default boolean isEndBlocked() {
        return false;
    }

    /** Whether Nether portal travel is currently blocked for ordinary players. */
    default boolean isNetherBlocked() {
        return false;
    }

    /** Blocks or allows End portal entry and persists the choice to config.yml. */
    default void setEndBlocked(boolean blocked) {
        throw unsupported();
    }

    /** Blocks or allows Nether portal entry and persists the choice to config.yml. */
    default void setNetherBlocked(boolean blocked) {
        throw unsupported();
    }

    /** Snapshot list of trash entries, newest deletion first. */
    default List<TrashEntry> getTrashEntries() {
        return List.of();
    }

    /** Restores one trash entry (full id, exact world name, or unique id prefix). */
    default boolean restoreTrashEntry(String selector) {
        throw unsupported();
    }

    /**
     * Asynchronous form of {@link #restoreTrashEntry(String)}. VWorld schedules
     * it on the thread that owns the registry; the default keeps older
     * implementations working by delegating to the synchronous method.
     */
    default CompletableFuture<Boolean> restoreTrashEntryAsync(String selector) {
        try {
            return CompletableFuture.completedFuture(restoreTrashEntry(selector));
        } catch (Throwable failure) {
            return CompletableFuture.failedFuture(failure);
        }
    }

    /** Permanently deletes one trash entry and its metadata. */
    default boolean purgeTrashEntry(String selector) {
        throw unsupported();
    }

    /**
     * Asynchronous form of {@link #purgeTrashEntry(String)}. In VWorld the
     * recursive folder deletion runs off the server thread; the default keeps
     * older implementations working by delegating to the synchronous method.
     */
    default CompletableFuture<Boolean> purgeTrashEntryAsync(String selector) {
        try {
            return CompletableFuture.completedFuture(purgeTrashEntry(selector));
        } catch (Throwable failure) {
            return CompletableFuture.failedFuture(failure);
        }
    }

    /**
     * Teleports a player to the named loaded world's spawn.
     * Completes with {@code false} when the world is not loaded or is being unloaded.
     */
    default CompletableFuture<Boolean> teleportPlayer(Player player, String worldName) {
        return CompletableFuture.failedFuture(unsupported());
    }

    /** Reloads configuration, messages, presets and the world registry. */
    default boolean reload() {
        return false;
    }

    private static UnsupportedOperationException unsupported() {
        return new UnsupportedOperationException("This VWorldApi implementation does not support that operation.");
    }
}
