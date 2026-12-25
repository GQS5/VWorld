package studio.vack.vworld.world;

import org.bukkit.World;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import studio.vack.vworld.api.WorldKind;
import studio.vack.vworld.util.WorldNameValidator;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Filesystem view of {@code plugins/VWorld/trash/}.
 *
 * <p>Every entry is a directory named {@code <world>-<timestamp>-<nano>} with a
 * sibling metadata file {@code <entry-id>.vworld-trash.yml}. The metadata is
 * stored beside the world folder, never inside it, so restoring a world does
 * not leave plugin files behind in the world directory.</p>
 */
public final class TrashStore {

    public static final String METADATA_SUFFIX = ".vworld-trash.yml";
    public static final int METADATA_VERSION = 1;
    /** Marks a copy that is still running, or was cut short by a crash. */
    static final String PARTIAL_SUFFIX = ".vworld-partial";

    private static final Pattern LEGACY_ID = Pattern.compile("^(.+)-(\\d{8}-\\d{6}-\\d{3})-(\\d+)$");
    private static final DateTimeFormatter LEGACY_STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");

    private final Path trashRoot;

    public TrashStore(Path trashRoot) {
        this.trashRoot = trashRoot.toAbsolutePath().normalize();
    }

    public Path trashRoot() {
        return trashRoot;
    }

    /** The metadata file belonging to a trash folder. */
    public Path metadataPath(Path trashFolder) {
        Path normalized = trashFolder.toAbsolutePath().normalize();
        return normalized.resolveSibling(normalized.getFileName().toString() + METADATA_SUFFIX);
    }

    /** Whether {@code folder} is a direct child directory of the trash root. */
    public boolean isTrashEntryFolder(Path folder) {
        Path normalized = folder.toAbsolutePath().normalize();
        return trashRoot.equals(normalized.getParent()) && Files.isDirectory(normalized);
    }

    /**
     * Writes the metadata sibling for a folder already moved into the trash.
     * The write goes through a temporary file and an atomic replacement so a
     * crash cannot leave a half-written metadata file behind.
     */
    public void writeMetadata(Path trashFolder, TrashMetadata metadata) throws IOException {
        Files.createDirectories(trashRoot);
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("trash-version", METADATA_VERSION);
        yaml.set("world-name", metadata.worldName());
        yaml.set("type", metadata.kind() == null ? null : metadata.kind().name());
        yaml.set("environment", metadata.environment() == null ? null : metadata.environment().name());
        yaml.set("auto-load", metadata.autoLoad());
        yaml.set("created-at", metadata.createdAt());
        yaml.set("deleted-at", metadata.deletedAt());
        yaml.set("original-path", metadata.originalPath());

        Path destination = metadataPath(trashFolder);
        Path temporary = Files.createTempFile(trashRoot, ".vworld-trash-", ".tmp");
        try {
            yaml.save(temporary.toFile());
            try {
                Files.move(temporary, destination,
                        StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    /** Reads metadata for a folder, returning empty for a missing or invalid file. */
    public Optional<TrashMetadata> readMetadata(Path trashFolder) {
        Path metadataFile = metadataPath(trashFolder);
        if (!Files.isRegularFile(metadataFile)) {
            return Optional.empty();
        }
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.load(metadataFile.toFile());
        } catch (IOException | InvalidConfigurationException exception) {
            return Optional.empty();
        }
        Object rawVersion = yaml.get("trash-version");
        if (rawVersion != null) {
            // A metadata file from a newer VWorld may mean something different;
            // treat it as a legacy entry instead of guessing.
            if (!(rawVersion instanceof Number version) || version.intValue() < 1
                    || version.intValue() > METADATA_VERSION) {
                return Optional.empty();
            }
        }
        Object rawName = yaml.get("world-name");
        Object rawType = yaml.get("type");
        Object rawEnvironment = yaml.get("environment");
        if (!(rawName instanceof String name) || !(rawType instanceof String type)
                || !(rawEnvironment instanceof String environment)) {
            return Optional.empty();
        }
        if (WorldNameValidator.validate(name) != null) {
            return Optional.empty();
        }
        WorldKind kind;
        World.Environment parsedEnvironment;
        try {
            kind = WorldKind.parse(type);
            parsedEnvironment = World.Environment.valueOf(environment.trim().toUpperCase(Locale.ROOT));
        } catch (RuntimeException exception) {
            return Optional.empty();
        }
        Object rawAutoLoad = yaml.get("auto-load");
        if (rawAutoLoad != null && !(rawAutoLoad instanceof Boolean)) {
            return Optional.empty();
        }
        Object rawCreatedAt = yaml.get("created-at");
        Object rawDeletedAt = yaml.get("deleted-at");
        if ((rawCreatedAt != null && !(rawCreatedAt instanceof Number))
                || (rawDeletedAt != null && !(rawDeletedAt instanceof Number))) {
            return Optional.empty();
        }
        Object rawOriginalPath = yaml.get("original-path");
        String originalPath = null;
        if (rawOriginalPath != null) {
            if (!(rawOriginalPath instanceof String path)) {
                return Optional.empty();
            }
            originalPath = path.isBlank() ? null : path;
        }
        boolean autoLoad = rawAutoLoad == null || (Boolean) rawAutoLoad;
        long createdAt = rawCreatedAt == null ? 0L : ((Number) rawCreatedAt).longValue();
        long deletedAt = rawDeletedAt == null ? 0L : ((Number) rawDeletedAt).longValue();
        return Optional.of(new TrashMetadata(name, kind, parsedEnvironment, autoLoad, createdAt, deletedAt, originalPath));
    }

    /** Deletes the metadata sibling of a trash folder, if one exists. */
    public void deleteMetadata(Path trashFolder) throws IOException {
        Files.deleteIfExists(metadataPath(trashFolder));
    }

    /**
     * Lists every trash entry, newest deletion first. Entries without readable
     * metadata (created before metadata existed, or with a damaged file) are
     * still listed with the world name recovered from the folder name.
     */
    public List<TrashEntry> listEntries() throws IOException {
        if (!Files.isDirectory(trashRoot)) {
            return List.of();
        }
        List<TrashEntry> entries = new ArrayList<>();
        try (var stream = Files.list(trashRoot)) {
            stream.filter(Files::isDirectory)
                    .filter(folder -> !isPartial(folder))
                    .forEach(folder -> entries.add(readEntry(folder)));
        }
        entries.sort(Comparator.comparingLong(TrashEntry::deletedAt).reversed()
                .thenComparing(TrashEntry::id, String.CASE_INSENSITIVE_ORDER));
        return entries;
    }

    private TrashEntry readEntry(Path folder) {
        String id = folder.getFileName().toString();
        Optional<TrashMetadata> metadata = readMetadata(folder);
        if (metadata.isPresent()) {
            TrashMetadata data = metadata.get();
            return new TrashEntry(id, data.worldName(), data.kind(), data.environment(),
                    data.autoLoad(), data.createdAt(), data.deletedAt(), data.originalPath(), folder, true);
        }
        return new TrashEntry(id, parseLegacyWorldName(id), null, null, true, 0L,
                parseLegacyDeletedAt(id, folder), null, folder, false);
    }

    /**
     * Resolves a selector typed by an operator or offered by tab completion.
     * An exact entry id wins, then an exact world name, then a unique id
     * prefix. Anything else is rejected instead of guessing.
     */
    public TrashEntry resolve(String selector) throws IOException {
        if (selector == null || selector.isBlank()) {
            throw new WorldOperationException(WorldOperationException.Code.TRASH_ENTRY_NOT_FOUND,
                    "No trash entry was selected.");
        }
        String wanted = selector.trim();
        List<TrashEntry> entries = listEntries();

        // The number shown by `trash list` is the primary selector. Ids always
        // contain a timestamp, so a purely numeric value can only be an index
        // (a world literally named "1" is still selectable by its full id).
        if (wanted.chars().allMatch(Character::isDigit)) {
            int index;
            try {
                index = Integer.parseInt(wanted);
            } catch (NumberFormatException overflow) {
                throw new WorldOperationException(WorldOperationException.Code.TRASH_ENTRY_NOT_FOUND,
                        "Trash entry number '" + wanted + "' is out of range.");
            }
            if (index < 1 || index > entries.size()) {
                throw new WorldOperationException(WorldOperationException.Code.TRASH_ENTRY_NOT_FOUND,
                        "Trash entry number '" + wanted + "' is out of range.");
            }
            return entries.get(index - 1);
        }

        List<TrashEntry> exactId = entries.stream()
                .filter(entry -> entry.id().equalsIgnoreCase(wanted)).toList();
        if (exactId.size() == 1) {
            return exactId.get(0);
        }
        if (exactId.size() > 1) {
            throw ambiguous(wanted);
        }

        List<TrashEntry> exactWorld = entries.stream()
                .filter(entry -> entry.worldName() != null && entry.worldName().equalsIgnoreCase(wanted)).toList();
        if (exactWorld.size() == 1) {
            return exactWorld.get(0);
        }
        if (exactWorld.size() > 1) {
            throw ambiguous(wanted);
        }

        String lowered = wanted.toLowerCase(Locale.ROOT);
        List<TrashEntry> prefix = entries.stream()
                .filter(entry -> entry.id().toLowerCase(Locale.ROOT).startsWith(lowered)).toList();
        if (prefix.size() == 1) {
            return prefix.get(0);
        }
        if (prefix.size() > 1) {
            throw ambiguous(wanted);
        }
        throw new WorldOperationException(WorldOperationException.Code.TRASH_ENTRY_NOT_FOUND,
                "No trash entry matches '" + wanted + "'.");
    }

    private static WorldOperationException ambiguous(String selector) {
        return new WorldOperationException(WorldOperationException.Code.TRASH_ENTRY_AMBIGUOUS,
                "Trash entry selector '" + selector + "' matches more than one entry.");
    }

    /** Recovers the world name from a legacy entry id such as {@code my-world-20261212-143000-123-456}. */
    static String parseLegacyWorldName(String id) {
        Matcher matcher = LEGACY_ID.matcher(id);
        return matcher.matches() ? matcher.group(1) : id;
    }

    private static long parseLegacyDeletedAt(String id, Path folder) {
        Matcher matcher = LEGACY_ID.matcher(id);
        if (matcher.matches()) {
            try {
                return LocalDateTime.parse(matcher.group(2), LEGACY_STAMP)
                        .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
            } catch (RuntimeException ignored) {
                // Fall through to the folder modification time below.
            }
        }
        try {
            return Files.getLastModifiedTime(folder).toMillis();
        } catch (IOException exception) {
            return 0L;
        }
    }

    /**
     * Returns {@code folder} relative to {@code container} with forward slashes,
     * or empty when the folder is not strictly inside the container.
     */
    public static Optional<String> relativeToContainer(Path container, Path folder) {
        Path normalizedContainer = container.toAbsolutePath().normalize();
        Path normalizedFolder = folder.toAbsolutePath().normalize();
        if (!normalizedFolder.startsWith(normalizedContainer) || normalizedFolder.equals(normalizedContainer)) {
            return Optional.empty();
        }
        return Optional.of(normalizedContainer.relativize(normalizedFolder).toString().replace('\\', '/'));
    }

    /**
     * Resolves the recorded original location of a trash entry inside
     * {@code container}. Absolute values, parent traversals and values whose
     * final element is not the world name are treated as invalid.
     */
    public static Optional<Path> resolveOriginalPath(Path container, TrashEntry entry) {
        if (entry.originalPath() == null || entry.originalPath().isBlank() || entry.worldName() == null) {
            return Optional.empty();
        }
        Path relative;
        try {
            relative = Path.of(entry.originalPath());
        } catch (java.nio.file.InvalidPathException invalid) {
            return Optional.empty();
        }
        if (relative.isAbsolute()) {
            return Optional.empty();
        }
        Path normalizedContainer = container.toAbsolutePath().normalize();
        Path resolved = normalizedContainer.resolve(relative).normalize();
        if (!resolved.startsWith(normalizedContainer) || resolved.equals(normalizedContainer)) {
            return Optional.empty();
        }
        Path fileName = resolved.getFileName();
        if (fileName == null || !fileName.toString().equalsIgnoreCase(entry.worldName())) {
            return Optional.empty();
        }
        return Optional.of(resolved);
    }

    private static boolean isPartial(Path folder) {
        return folder.getFileName().toString().endsWith(PARTIAL_SUFFIX);
    }

    /** Removes copies a crash cut short. Their source folders are still complete. */
    void deletePartialCopies() throws IOException {
        if (!Files.isDirectory(trashRoot)) {
            return;
        }
        List<Path> partial;
        try (var stream = Files.list(trashRoot)) {
            partial = stream.filter(TrashStore::isPartial).toList();
        }
        for (Path folder : partial) {
            deleteRecursively(folder);
        }
    }

    /**
     * Puts a world folder at {@code target}. A rename cannot cross file systems,
     * so when the trash is on another disk than the worlds, the tree is copied.
     * The copy only gets its final name once it is complete, and the source is
     * left alone: the caller deletes it after recording the move, so a crash at
     * any point leaves one complete, known copy.
     *
     * @return {@code true} when the tree was copied and the source still exists
     */
    static boolean transfer(Path source, Path target) throws IOException {
        try {
            Files.move(source, target);
            return false;
        } catch (java.nio.file.FileAlreadyExistsException | java.nio.file.NoSuchFileException failure) {
            throw failure;
        } catch (IOException renameFailure) {
            if (!Files.isDirectory(source) || sameFileStore(source, target.toAbsolutePath().getParent())) {
                throw renameFailure;
            }
            copyTree(source, target);
            return true;
        }
    }

    /** Takes back a {@link #transfer} whose result could not be recorded. */
    static void undoTransfer(Path source, Path target, boolean copied) throws IOException {
        if (copied) {
            deleteRecursively(target);
        } else {
            Files.move(target, source);
        }
    }

    private static boolean sameFileStore(Path source, Path targetParent) throws IOException {
        return Files.getFileStore(source).equals(Files.getFileStore(targetParent));
    }

    static void copyTree(Path source, Path target) throws IOException {
        // A cross-device Files.move may have left an empty target folder behind.
        Files.deleteIfExists(target);
        Path partial = target.resolveSibling(target.getFileName() + PARTIAL_SUFFIX);
        deleteRecursively(partial);
        try {
            Files.walkFileTree(source, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                    Files.createDirectory(partial.resolve(source.relativize(dir)));
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    // A linked folder must stay a link; following it would copy
                    // an empty directory and lose the way to the real chunks.
                    Files.copy(file, partial.resolve(source.relativize(file)),
                            StandardCopyOption.COPY_ATTRIBUTES, LinkOption.NOFOLLOW_LINKS);
                    return FileVisitResult.CONTINUE;
                }
            });
            Files.move(partial, target);
        } catch (IOException copyFailure) {
            try {
                deleteRecursively(partial);
            } catch (IOException cleanupFailure) {
                copyFailure.addSuppressed(cleanupFailure);
            }
            throw copyFailure;
        }
    }

    /** Deletes a file tree. Missing paths are accepted so callers stay idempotent. */
    public static void deleteRecursively(Path target) throws IOException {
        Path normalized = target.toAbsolutePath().normalize();
        if (!Files.exists(normalized)) {
            return;
        }
        Files.walkFileTree(normalized, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException exception) throws IOException {
                if (exception != null) {
                    throw exception;
                }
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
