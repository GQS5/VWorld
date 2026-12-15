package studio.vack.vworld;

import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.event.world.WorldUnloadEvent;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;
import studio.vack.vworld.api.VWorldApi;
import studio.vack.vworld.api.VWorldApiImpl;
import studio.vack.vworld.command.VWorldCommand;
import studio.vack.vworld.config.ConfigMigrations;
import studio.vack.vworld.messages.MessageService;
import studio.vack.vworld.portal.PortalGate;
import studio.vack.vworld.preset.PresetSchema;
import studio.vack.vworld.world.WorldManager;
import studio.vack.vworld.world.WorldRegistry;

import java.io.File;
import java.io.IOException;
import java.util.Objects;

public final class VWorldPlugin extends JavaPlugin implements Listener {

    private WorldRegistry worldRegistry;
    private WorldManager worldManager;
    private MessageService messageService;
    private File presetsFile;
    private volatile YamlConfiguration presets = new YamlConfiguration();
    private volatile boolean presetsSupported = true;
    private boolean foliaAutoLoadScheduled;
    /**
     * Portal gates are read from region threads on Folia, while config.yml is
     * only ever written from the global/server thread. These volatile copies
     * keep the hot event path free of unsynchronised config reads.
     */
    private volatile boolean endPortalBlocked;
    private volatile boolean netherPortalBlocked;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        ConfigMigrations.ensureVoidPlatform(this);
        refreshPortalSettings();
        saveResourceIfMissing("messages.yml");
        saveResourceIfMissing("presets.yml");
        presetsFile = new File(getDataFolder(), "presets.yml");
        loadPresets();

        worldRegistry = new WorldRegistry(this);
        try {
            worldRegistry.load();
        } catch (IOException exception) {
            getLogger().severe("VWorld cannot start because worlds.yml could not be loaded safely: "
                    + describe(exception)
                    + " The original file was preserved; repair it or restore the generated backup. VWorld is being disabled to prevent data loss.");
            getLogger().log(java.util.logging.Level.FINE, "World registry load failure details.", exception);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        worldManager = new WorldManager(this, worldRegistry);
        messageService = new MessageService(this);

        VWorldCommand command = new VWorldCommand(this, worldManager, messageService);
        Objects.requireNonNull(getCommand("vworld"), "vworld command is missing from plugin.yml")
                .setExecutor(command);
        getCommand("vworld").setTabCompleter(command);

        getServer().getPluginManager().registerEvents(this, this);
        getServer().getPluginManager().registerEvents(new PortalGate(this, messageService), this);
        if (getServer().getServicesManager().getRegistration(VWorldApi.class) == null) {
            getServer().getServicesManager().register(
                    VWorldApi.class,
                    new VWorldApiImpl(worldManager, this, getPluginMeta().getVersion()),
                    this,
                    ServicePriority.Normal
            );
        } else {
            getLogger().warning("Another plugin already registered the VWorld API service; keeping the existing provider.");
        }

        if (worldManager.isFolia()) {
            if (worldManager.isFoliaBridgeSupported()) {
                getLogger().warning("Folia detected. VWorld's built-in world bridge is active for this verified build (supported builds: Folia 1.21.4, 1.21.5, 1.21.6, 1.21.8, 1.21.11, 26.1.2, 26.2 and 26.3). "
                        + "World create/load/unload use Folia-internal APIs and are not covered by the normal Paper support guarantee; test on a copy first.");
                foliaAutoLoadScheduled = true;
                getServer().getGlobalRegionScheduler().run(this, task -> worldManager.autoLoadManagedWorlds());
            } else {
                getLogger().warning("Folia detected. World create/load/unload are disabled on this Folia version; the built-in bridge supports 1.21.4-1.21.11 and 26.1.2-26.3. World settings and GameRules remain available.");
            }
        } else {
            getServer().getGlobalRegionScheduler().run(this, task -> worldManager.autoLoadManagedWorlds());
        }

        getLogger().info("VWorld " + getPluginMeta().getVersion()
                + " enabled. API baseline: 1.21.1. Managed worlds: " + worldRegistry.all().size());
    }

    @Override
    public void onDisable() {
        getServer().getServicesManager().unregisterAll(this);
        // Pending lifecycle retries, platform draws and trash deletions must not
        // run against a disabled plugin. Cancellation is idempotent when the
        // platform already cancels plugin tasks during disable. The region
        // scheduler exposes no cancelTasks; the platform owns those tasks.
        getServer().getGlobalRegionScheduler().cancelTasks(this);
        getServer().getAsyncScheduler().cancelTasks(this);
        getLogger().info("VWorld disabled. World folders and generated chunks are not deleted.");
    }

    @EventHandler
    public void onWorldLoad(WorldLoadEvent event) {
        if (worldManager != null) {
            worldManager.noteWorldLoaded(event.getWorld());
            // The bridge needs the main level to exist before it can rebuild
            // managed dimensions, so auto-load is scheduled from its load event
            // (the same phase Worlds-style bridges use) instead of onEnable.
            if (!foliaAutoLoadScheduled && worldManager.isFoliaBridgeSupported()
                    && isOverworld(event.getWorld())) {
                foliaAutoLoadScheduled = true;
                getServer().getGlobalRegionScheduler().run(this, task -> worldManager.autoLoadManagedWorlds());
            }
        }
    }

    private static boolean isOverworld(org.bukkit.World world) {
        return world.getKey().toString().equals("minecraft:overworld")
                || (!Bukkit.getWorlds().isEmpty() && Bukkit.getWorlds().get(0).getUID().equals(world.getUID()));
    }

    @EventHandler
    public void onWorldUnload(WorldUnloadEvent event) {
        if (worldManager != null) {
            worldManager.noteWorldUnloaded(event.getWorld());
        }
    }

    /**
     * Reloads configuration, messages, presets and the registry.
     *
     * @return {@code true} when every component reloaded; {@code false} when the
     *         registry failed and its previous in-memory records were retained.
     */
    public boolean reloadVWorld() {
        reloadConfig();
        refreshPortalSettings();
        messageService.reload();
        loadPresets();
        try {
            worldRegistry.load();
            return true;
        } catch (IOException exception) {
            getLogger().severe("World registry reload failed: " + describe(exception)
                    + " Current in-memory records were retained and registry writes remain disabled.");
            getLogger().log(java.util.logging.Level.FINE, "World registry reload failure details.", exception);
            return false;
        }
    }

    /** Loads presets and applies the schema gate; never rewrites the operator's file. */
    private void loadPresets() {
        presets = YamlConfiguration.loadConfiguration(presetsFile);
        try {
            int version = PresetSchema.readVersion(presets);
            presetsSupported = PresetSchema.isSupported(version);
            if (!presetsSupported) {
                getLogger().severe("presets.yml declares " + PresetSchema.VERSION_KEY + " " + version
                        + ", but this VWorld build supports up to " + PresetSchema.CURRENT_VERSION
                        + ". Preset commands are disabled; restore an older presets.yml or upgrade VWorld.");
            }
        } catch (IllegalArgumentException invalidStamp) {
            presetsSupported = false;
            getLogger().severe("presets.yml has an invalid " + PresetSchema.VERSION_KEY + ": "
                    + invalidStamp.getMessage() + " Preset commands are disabled until it is fixed.");
        }
    }

    /** Concise cause chain for operator-facing logs; the full stack is logged at FINE. */
    private static String describe(Throwable failure) {
        StringBuilder message = new StringBuilder(String.valueOf(failure.getMessage()));
        Throwable cause = failure.getCause();
        while (cause != null && cause != failure) {
            if (cause.getMessage() != null
                    && message.indexOf(cause.getMessage()) < 0) {
                message.append(" Cause: ").append(cause.getMessage());
            }
            failure = cause;
            cause = cause.getCause();
        }
        return message.toString();
    }

    public File getPresetsFile() {
        return presetsFile;
    }

    /** Cached, read-only-in-practice snapshot loaded at enable and on /vworld reload. */
    public YamlConfiguration getPresets() {
        return presets;
    }

    /** {@code false} when presets.yml declares a schema this build must not read. */
    public boolean arePresetsSupported() {
        return presetsSupported;
    }

    public WorldManager getWorldManager() {
        return worldManager;
    }

    /** Whether End portal entry is blocked. Safe to read from any thread. */
    public boolean isEndPortalBlocked() {
        return endPortalBlocked;
    }

    /** Whether Nether portal entry is blocked. Safe to read from any thread. */
    public boolean isNetherPortalBlocked() {
        return netherPortalBlocked;
    }

    /**
     * Republishes the portal gates from config.yml. Must run on the thread that
     * owns config.yml (global region thread on Folia, main thread on Paper).
     */
    public void refreshPortalSettings() {
        endPortalBlocked = getConfig().getBoolean(PortalGate.BLOCK_END_KEY, false);
        netherPortalBlocked = getConfig().getBoolean(PortalGate.BLOCK_NETHER_KEY, false);
    }

    public MessageService getMessageService() {
        return messageService;
    }

    private void saveResourceIfMissing(String resource) {
        File file = new File(getDataFolder(), resource);
        if (!file.exists()) {
            saveResource(resource, false);
        }
    }
}
