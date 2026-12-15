package studio.vack.vworld.api;

import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Player;
import studio.vack.vworld.VWorldPlugin;
import studio.vack.vworld.command.sub.PortalCommand;
import studio.vack.vworld.portal.PortalGate;
import studio.vack.vworld.world.TrashEntry;
import studio.vack.vworld.world.WorldManager;
import studio.vack.vworld.world.WorldRecord;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;

/**
 * ServicesManager implementation of {@link VWorldApi}. Lifecycle calls delegate
 * to {@link WorldManager}'s asynchronous operations, so Folia scheduling and
 * the experimental bridge behave exactly as they do for commands.
 */
public final class VWorldApiImpl implements VWorldApi {

    private final WorldManager worldManager;
    private final VWorldPlugin plugin;
    private final String version;

    public VWorldApiImpl(WorldManager worldManager, VWorldPlugin plugin, String version) {
        this.worldManager = worldManager;
        this.plugin = plugin;
        this.version = version;
    }

    @Override
    public String getVersion() {
        return version;
    }

    @Override
    public Set<String> getManagedWorldNames() {
        return worldManager.getManagedWorldNames();
    }

    @Override
    public boolean isManaged(String worldName) {
        return worldManager.isManaged(worldName);
    }

    @Override
    public Set<String> getLoadedWorldNames() {
        return worldManager.getLoadedWorldNames();
    }

    @Override
    public Optional<WorldInfo> getWorldInfo(String worldName) {
        if (worldName == null) {
            return Optional.empty();
        }
        Optional<WorldRecord> record = worldManager.getRecord(worldName);
        World loaded = Bukkit.getWorld(worldName);
        if (record.isEmpty() && loaded == null) {
            return Optional.empty();
        }
        WorldRecord managed = record.orElse(null);
        String name = managed != null ? managed.name() : loaded.getName();
        return Optional.of(new WorldInfo(
                name,
                managed != null ? managed.kind() : null,
                managed != null ? managed.environment() : loaded.getEnvironment(),
                loaded != null,
                managed != null,
                managed != null && managed.autoLoad(),
                loaded != null ? loaded.getSpawnLocation() : null,
                loaded != null ? loaded.getDifficulty() : null));
    }

    @Override
    public boolean isFolia() {
        return worldManager.isFolia();
    }

    @Override
    public boolean isFoliaBridgeEnabled() {
        return worldManager.isFoliaBridgeSupported();
    }

    @Override
    public boolean isLifecycleSupported() {
        return worldManager.isLifecycleSupported();
    }

    @Override
    public CompletableFuture<World> createWorld(String worldName, WorldKind kind) {
        return worldManager.createWorldAsync(worldName, kind);
    }

    @Override
    public CompletableFuture<World> createVoidWorld(String worldName) {
        return createWorld(worldName, WorldKind.VOID);
    }

    @Override
    public CompletableFuture<World> createNormalWorld(String worldName) {
        return createWorld(worldName, WorldKind.NORMAL);
    }

    @Override
    public CompletableFuture<World> loadWorld(String worldName) {
        return worldManager.loadWorldAsync(worldName);
    }

    @Override
    public CompletableFuture<Boolean> unloadWorld(String worldName) {
        return worldManager.unloadWorldAsync(worldName);
    }

    @Override
    public CompletableFuture<WorldInfo> importWorld(String worldName, WorldKind kind) {
        return worldManager.importWorldAsync(worldName, kind)
                .thenApply(record -> getWorldInfo(record.name()).orElseThrow(() ->
                        new IllegalStateException("Imported world '" + record.name() + "' has no info snapshot.")));
    }

    @Override
    public CompletableFuture<Boolean> deleteWorld(String worldName) {
        return worldManager.deleteManagedWorldAsync(worldName).thenApply(outcome -> true);
    }

    @Override
    public boolean isEndBlocked() {
        return plugin.isEndPortalBlocked();
    }

    @Override
    public boolean isNetherBlocked() {
        return plugin.isNetherPortalBlocked();
    }

    @Override
    public void setEndBlocked(boolean blocked) {
        setPortalBlocked(PortalGate.BLOCK_END_KEY, blocked);
    }

    @Override
    public void setNetherBlocked(boolean blocked) {
        setPortalBlocked(PortalGate.BLOCK_NETHER_KEY, blocked);
    }

    private void setPortalBlocked(String key, boolean blocked) {
        boolean previous = plugin.getConfig().getBoolean(key, false);
        plugin.getConfig().set(key, blocked);
        try {
            PortalCommand.persistPortalSettings(plugin);
        } catch (IOException failure) {
            plugin.getConfig().set(key, previous);
            plugin.getLogger().log(Level.SEVERE, "Could not save config.yml after changing portal access via the API.", failure);
            throw new IllegalStateException("Could not persist portal setting to config.yml; previous value restored.", failure);
        }
        plugin.refreshPortalSettings();
    }

    @Override
    public List<TrashEntry> getTrashEntries() {
        try {
            return worldManager.listTrashEntries();
        } catch (IOException failure) {
            plugin.getLogger().log(Level.WARNING, "Could not list the VWorld trash directory via the API.", failure);
            return List.of();
        }
    }

    @Override
    public boolean restoreTrashEntry(String selector) {
        worldManager.restoreTrashEntry(selector);
        return true;
    }

    @Override
    public CompletableFuture<Boolean> restoreTrashEntryAsync(String selector) {
        CompletableFuture<Boolean> result = new CompletableFuture<>();
        // Restore reads the world map and writes worlds.yml, so it belongs on
        // the server lifecycle thread, never on the caller's thread.
        Bukkit.getGlobalRegionScheduler().run(plugin, task -> {
            try {
                result.complete(restoreTrashEntry(selector));
            } catch (Throwable failure) {
                result.completeExceptionally(failure);
            }
        });
        return result;
    }

    @Override
    public boolean purgeTrashEntry(String selector) {
        worldManager.purgeTrashEntry(selector);
        return true;
    }

    @Override
    public CompletableFuture<Boolean> purgeTrashEntryAsync(String selector) {
        return worldManager.purgeTrashEntryAsync(selector).thenApply(entry -> true);
    }

    @Override
    public CompletableFuture<Boolean> teleportPlayer(Player player, String worldName) {
        if (player == null) {
            return CompletableFuture.completedFuture(false);
        }
        CompletableFuture<Boolean> result = new CompletableFuture<>();
        // Resolve and read the spawn on the thread that owns them, then let
        // teleportAsync load the destination chunk. This is safe from any
        // caller thread on both Paper and Folia.
        Bukkit.getGlobalRegionScheduler().run(plugin, task -> {
            World world = worldManager.getLoadedWorld(worldName);
            if (world == null) {
                result.complete(false);
                return;
            }
            try {
                Bukkit.getRegionScheduler().run(plugin, world, 0, 0, regionTask ->
                        player.teleportAsync(world.getSpawnLocation()).whenComplete((moved, error) -> {
                            if (error != null) {
                                result.completeExceptionally(error);
                            } else {
                                result.complete(Boolean.TRUE.equals(moved));
                            }
                        }));
            } catch (RuntimeException failure) {
                // The world may have unloaded between the two scheduler hops.
                result.completeExceptionally(failure);
            }
        });
        return result;
    }

    @Override
    public boolean reload() {
        return plugin.reloadVWorld();
    }
}
