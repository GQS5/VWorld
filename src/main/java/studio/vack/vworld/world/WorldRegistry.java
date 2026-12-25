package studio.vack.vworld.world;

import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import studio.vack.vworld.api.WorldKind;
import studio.vack.vworld.util.BackupFiles;
import studio.vack.vworld.util.WorldNameValidator;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.logging.Logger;

/** Persistent metadata for worlds created and managed by VWorld. */
public final class WorldRegistry {

    /**
     * Newest schema this build reads. Version 2 added the flat, nether and end
     * types. Files without a stamp are treated as version 1.
     */
    public static final int CURRENT_VERSION = 2;
    public static final String VERSION_KEY = "registry-version";

    private static final DateTimeFormatter BACKUP_TIME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");

    private final Path file;
    private final Logger logger;
    private volatile Map<String, WorldRecord> records = Map.of();
    private boolean loaded;
    private boolean filePresentOnDisk;
    /** Exact bytes of the last successfully committed registry file, used to skip redundant YAML parses. */
    private byte[] lastCommittedBytes;

    public WorldRegistry(JavaPlugin plugin) {
        this(plugin.getDataFolder().toPath().resolve("worlds.yml"), plugin.getLogger());
    }

    /** Package-independent constructor kept public to make persistence testable without a live server. */
    public WorldRegistry(Path file, Logger logger) {
        this.file = file.toAbsolutePath().normalize();
        this.logger = logger;
    }

    /**
     * Loads the registry strictly. A malformed registry is backed up and rejected;
     * it is never interpreted as an empty registry.
     */
    public synchronized void load() throws IOException {
        if (!Files.exists(file)) {
            if (loaded && filePresentOnDisk) {
                loaded = false;
                throw new IOException("worlds.yml was removed after it had been loaded. Existing in-memory records were retained and registry writes are disabled until the file is restored.");
            }
            records = Map.of();
            filePresentOnDisk = false;
            lastCommittedBytes = null;
            loaded = true;
            return;
        }

        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.load(file.toFile());
            Map<String, WorldRecord> candidate = parseRecords(yaml);
            records = Map.copyOf(candidate);
            filePresentOnDisk = true;
            lastCommittedBytes = Files.readAllBytes(file);
            loaded = true;
        } catch (IOException | InvalidConfigurationException | RegistryDataException exception) {
            Path backup = backupCorruptFile();
            loaded = false;
            IOException failure = new IOException(
                    "worlds.yml could not be loaded safely. The original was preserved"
                            + (backup == null ? " (backup failed)" : " at " + backup.getFileName())
                            + "; registry writes are disabled until the file is repaired.", exception);
            if (backup == null) {
                logger.severe("Could not create a backup of the invalid worlds.yml. No registry writes will be allowed.");
            } else {
                logger.severe("Invalid worlds.yml was preserved as " + backup.getFileName());
            }
            throw failure;
        }
    }

    public synchronized void register(WorldRecord record) throws IOException {
        ensureLoaded();
        String invalid = WorldNameValidator.validate(record.name());
        if (invalid != null) {
            throw new IllegalArgumentException(invalid);
        }
        Map<String, WorldRecord> candidate = new LinkedHashMap<>(records);
        String key = key(record.name());
        if (candidate.containsKey(key)) {
            throw new IllegalStateException("World is already registered.");
        }
        candidate.put(key, record);
        persist(candidate);
        records = Map.copyOf(candidate);
    }

    public synchronized void setAutoLoad(String name, boolean autoLoad) throws IOException {
        ensureLoaded();
        WorldRecord existing = get(name).orElseThrow(() -> new IllegalArgumentException("World is not managed."));
        Map<String, WorldRecord> candidate = new LinkedHashMap<>(records);
        candidate.put(key(name), new WorldRecord(
                existing.name(), existing.kind(), existing.environment(), autoLoad, existing.createdAt()
        ));
        persist(candidate);
        records = Map.copyOf(candidate);
    }

    /** Removes a managed world from the registry without touching its folder. */
    public synchronized void unregister(String name) throws IOException {
        ensureLoaded();
        String key = key(name);
        if (!records.containsKey(key)) {
            throw new IllegalArgumentException("World is not managed.");
        }
        Map<String, WorldRecord> candidate = new LinkedHashMap<>(records);
        candidate.remove(key);
        persist(candidate);
        records = Map.copyOf(candidate);
    }

    public Optional<WorldRecord> get(String name) {
        if (name == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(records.get(key(name)));
    }

    public boolean contains(String name) {
        return get(name).isPresent();
    }

    public Collection<WorldRecord> all() {
        return new ArrayList<>(records.values());
    }

    public synchronized void save() throws IOException {
        ensureLoaded();
        persist(records);
    }

    private Map<String, WorldRecord> parseRecords(YamlConfiguration yaml) throws RegistryDataException {
        requireSupportedVersion(yaml);
        Object rawWorlds = yaml.get("worlds");
        ConfigurationSection section = yaml.getConfigurationSection("worlds");
        if (rawWorlds != null && section == null) {
            throw new RegistryDataException("'worlds' must be a YAML section.");
        }
        if (section == null) {
            // A stamped file containing only the version key is the exact shape
            // written when the last world was unregistered before empty-section
            // persistence was explicit. Accept only that shape; an unstamped or
            // otherwise partial document may be truncated and stays rejected.
            boolean stampedOnly = yaml.contains(VERSION_KEY)
                    && yaml.getKeys(false).stream().allMatch(key -> key.equals(VERSION_KEY));
            if (stampedOnly) {
                return Map.of();
            }
            throw new RegistryDataException("The registry must contain a 'worlds' section; refusing to interpret an empty or incomplete file as an empty registry.");
        }
        if (section.getKeys(false).isEmpty()) {
            // Our writer stamps every file and writes an explicit empty section
            // for an empty candidate. An unstamped empty section is suspicious
            // (possibly truncated) and is still rejected above via the stamp check.
            if (yaml.contains(VERSION_KEY)) {
                return Map.of();
            }
            throw new RegistryDataException("The 'worlds' section is empty; refusing to interpret an empty registry as valid.");
        }

        Map<String, WorldRecord> parsed = new LinkedHashMap<>();
        for (String name : section.getKeys(false)) {
            String invalid = WorldNameValidator.validate(name);
            if (invalid != null) {
                throw new RegistryDataException("Invalid world name '" + name + "': " + invalid);
            }
            ConfigurationSection entry = section.getConfigurationSection(name);
            if (entry == null) {
                throw new RegistryDataException("World entry '" + name + "' must be a YAML section.");
            }

            Object rawType = entry.get("type");
            Object rawEnvironment = entry.get("environment");
            if (rawType == null || rawEnvironment == null) {
                throw new RegistryDataException("Both 'type' and 'environment' are required for world '" + name + "'.");
            }
            if ((rawType != null && !(rawType instanceof String))
                    || (rawEnvironment != null && !(rawEnvironment instanceof String))) {
                throw new RegistryDataException("'type' and 'environment' must be strings for world '" + name + "'.");
            }
            String typeValue = (String) rawType;
            String environmentValue = (String) rawEnvironment;
            WorldKind kind;
            World.Environment environment;
            try {
                kind = WorldKind.parse(typeValue);
                environment = World.Environment.valueOf(environmentValue.toUpperCase(Locale.ROOT));
            } catch (RuntimeException exception) {
                throw new RegistryDataException("Invalid type or environment for world '" + name + "'.", exception);
            }

            Object autoLoadValue = entry.get("auto-load");
            if (autoLoadValue != null && !(autoLoadValue instanceof Boolean)) {
                throw new RegistryDataException("'auto-load' must be true or false for world '" + name + "'.");
            }
            Object createdAtValue = entry.get("created-at");
            if (createdAtValue != null && !(createdAtValue instanceof Number)) {
                throw new RegistryDataException("'created-at' must be numeric for world '" + name + "'.");
            }

            boolean autoLoad = autoLoadValue == null || (Boolean) autoLoadValue;
            long createdAt = createdAtValue == null ? 0L : ((Number) createdAtValue).longValue();
            String key = key(name);
            if (parsed.containsKey(key)) {
                throw new RegistryDataException("Duplicate case-insensitive world name '" + name + "'.");
            }
            parsed.put(key, new WorldRecord(name, kind, environment, autoLoad, createdAt));
        }
        return parsed;
    }

    /**
     * Rejects registries written by a newer VWorld instead of silently dropping
     * fields this build does not understand. A missing stamp is a pre-versioned
     * file and is treated as version 1.
     */
    private void requireSupportedVersion(YamlConfiguration yaml) throws RegistryDataException {
        Object raw = yaml.get(VERSION_KEY);
        if (raw == null) {
            return;
        }
        if (!(raw instanceof Number number)) {
            throw new RegistryDataException("'" + VERSION_KEY + "' must be a number.");
        }
        int version = number.intValue();
        if (version < 1) {
            throw new RegistryDataException("'" + VERSION_KEY + "' must be at least 1.");
        }
        if (version > CURRENT_VERSION) {
            throw new RegistryDataException("worlds.yml declares " + VERSION_KEY + " " + version
                    + ", but this VWorld build supports up to " + CURRENT_VERSION
                    + ". Upgrade VWorld instead of downgrading its data.");
        }
    }

    /**
     * The oldest schema that can hold these records, so a server that uses no
     * new world type can still go back to an older VWorld.
     */
    private static int requiredVersion(Collection<WorldRecord> records) {
        boolean legacyOnly = records.stream().allMatch(record ->
                record.kind() == WorldKind.VOID || record.kind() == WorldKind.NORMAL);
        return legacyOnly ? 1 : CURRENT_VERSION;
    }

    private void persist(Map<String, WorldRecord> candidate) throws IOException {
        ensureLoaded();
        verifyExistingFileBeforeWrite();
        Path parent = file.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }

        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set(VERSION_KEY, requiredVersion(candidate.values()));
        if (candidate.isEmpty()) {
            // Write an explicit empty section so an emptied registry reloads as
            // empty instead of looking like a truncated file.
            yaml.set("worlds", new LinkedHashMap<>());
        }
        for (WorldRecord record : candidate.values()) {
            String path = "worlds." + record.name() + ".";
            yaml.set(path + "type", record.kind().name());
            yaml.set(path + "environment", record.environment().name());
            yaml.set(path + "auto-load", record.autoLoad());
            yaml.set(path + "created-at", record.createdAt());
        }

        Path temp = Files.createTempFile(parent, "worlds-", ".yml.tmp");
        try {
            yaml.save(temp.toFile());
            try (FileChannel channel = FileChannel.open(temp, StandardOpenOption.WRITE)) {
                channel.force(true);
            }
            byte[] committed = Files.readAllBytes(temp);
            try {
                Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException exception) {
                throw new IOException("The file system does not support atomic worlds.yml replacement; refusing a non-atomic write.", exception);
            }
            filePresentOnDisk = true;
            lastCommittedBytes = committed;
        } finally {
            Files.deleteIfExists(temp);
        }
    }


    /** Never overwrite a file that became corrupt or changed outside this registry after load(). */
    private void verifyExistingFileBeforeWrite() throws IOException {
        if (!Files.exists(file)) {
            if (filePresentOnDisk) {
                throw new IOException("worlds.yml was removed after it was loaded; refusing to recreate it implicitly.");
            }
            return;
        }
        if (!Files.isRegularFile(file)) {
            throw new IOException("worlds.yml is not a regular file; refusing to overwrite it.");
        }

        final byte[] diskBytes;
        try {
            diskBytes = Files.readAllBytes(file);
        } catch (IOException exception) {
            throw new IOException("Could not read worlds.yml before writing; refusing to overwrite it.", exception);
        }
        // Normal writes see exactly the bytes this registry last committed, so
        // there is no need to re-parse the whole YAML document on every write.
        if (lastCommittedBytes != null && Arrays.equals(diskBytes, lastCommittedBytes)) {
            return;
        }

        YamlConfiguration diskYaml = new YamlConfiguration();
        final Map<String, WorldRecord> diskRecords;
        try {
            diskYaml.load(file.toFile());
            diskRecords = parseRecords(diskYaml);
        } catch (IOException | InvalidConfigurationException | RegistryDataException exception) {
            Path backup = backupCorruptFile();
            loaded = false;
            throw new IOException("worlds.yml became invalid after it was loaded; refusing to overwrite it"
                    + (backup == null ? " and backup creation failed." : ". Preserved as " + backup.getFileName()), exception);
        }

        if (!diskRecords.equals(records)) {
            throw new IOException("worlds.yml changed outside VWorld after load. Reload the registry before making changes.");
        }
    }

    private Path backupCorruptFile() {
        if (!Files.exists(file)) {
            return null;
        }
        String timestamp = LocalDateTime.now().format(BACKUP_TIME);
        Path backup = file.resolveSibling(file.getFileName() + ".corrupt-" + timestamp + "-" + System.nanoTime() + ".bak");
        try {
            Files.copy(file, backup, StandardCopyOption.COPY_ATTRIBUTES);
            // A broken registry can produce one backup per restart; keep the
            // newest copy for recovery and drop the older ones automatically.
            BackupFiles.prune(file.getParent(), file.getFileName() + ".corrupt-", 1);
            return backup;
        } catch (IOException exception) {
            logger.severe("Failed to back up invalid worlds.yml: " + exception.getMessage());
            return null;
        }
    }

    private void ensureLoaded() throws IOException {
        if (!loaded) {
            throw new IOException("World registry is not in a successfully loaded state; refusing to write.");
        }
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    private static final class RegistryDataException extends Exception {

        private static final long serialVersionUID = 1L;

        private RegistryDataException(String message) {
            super(message);
        }

        private RegistryDataException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
