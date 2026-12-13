package studio.vack.vworld.util;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;

/**
 * Best-effort pruning of timestamped backup files. VWorld creates a backup
 * before rewriting an operator file (messages upgrade, corrupt-registry
 * preservation); without pruning those accumulate forever. Only the newest
 * {@code keepNewest} files with the given prefix survive.
 */
public final class BackupFiles {

    private BackupFiles() {
    }

    public static void prune(Path directory, String prefix, int keepNewest) {
        if (directory == null || prefix == null || !Files.isDirectory(directory)) {
            return;
        }
        int keep = Math.max(0, keepNewest);
        List<Path> backups;
        try (var stream = Files.list(directory)) {
            backups = stream
                    .filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().startsWith(prefix))
                    .sorted(Comparator
                            .comparingLong((Path path) -> lastModified(path)).reversed()
                            .thenComparing(path -> path.getFileName().toString(), Comparator.reverseOrder()))
                    .toList();
        } catch (IOException failure) {
            return;
        }
        for (int index = keep; index < backups.size(); index++) {
            try {
                Files.deleteIfExists(backups.get(index));
            } catch (IOException ignored) {
                // Cleanup is best-effort; a locked old backup must never fail the caller.
            }
        }
    }

    private static long lastModified(Path path) {
        try {
            return Files.getLastModifiedTime(path).toMillis();
        } catch (IOException failure) {
            return 0L;
        }
    }
}
