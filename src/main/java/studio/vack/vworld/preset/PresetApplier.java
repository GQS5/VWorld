package studio.vack.vworld.preset;

import org.bukkit.Difficulty;
import org.bukkit.GameRule;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Applies a validated preset atomically.
 *
 * <p>Every value that will be touched is snapshotted first. If the server
 * rejects any GameRule or the difficulty change, all previously applied values
 * and the previous difficulty are written back before the failure is reported.
 * This class has no Bukkit server dependency beyond the API types, so the
 * rollback path can be exercised by unit tests.</p>
 */
public final class PresetApplier {

    /** Narrow view of a world so tests can supply a fake without a live server. */
    public interface Access {
        Object read(GameRule<?> rule);

        boolean write(GameRule<?> rule, Object value);

        Difficulty getDifficulty();

        void setDifficulty(Difficulty difficulty);
    }

    private PresetApplier() {
    }

    /**
     * @return the number of GameRules that were written.
     * @throws ApplyException when a write failed; the world has been restored as
     *                        far as possible and the exception reports whether
     *                        the rollback itself completed.
     */
    public static int apply(Map<GameRule<?>, Object> updates, Difficulty difficulty, Access access)
            throws ApplyException {
        Map<GameRule<?>, Object> previous = new LinkedHashMap<>();
        for (GameRule<?> rule : updates.keySet()) {
            previous.put(rule, access.read(rule));
        }
        Difficulty previousDifficulty = access.getDifficulty();

        List<GameRule<?>> applied = new ArrayList<>();
        try {
            for (Map.Entry<GameRule<?>, Object> entry : updates.entrySet()) {
                if (!access.write(entry.getKey(), entry.getValue())) {
                    throw new IllegalStateException("The server rejected GameRule '"
                            + entry.getKey() + "'.");
                }
                applied.add(entry.getKey());
            }
            access.setDifficulty(difficulty);
            return applied.size();
        } catch (Throwable failure) {
            boolean rollbackComplete = true;
            // Undo only the rules that were actually written, newest first. A
            // rule the server rejected still has its original value and must
            // not be written again during the rollback.
            for (int index = applied.size() - 1; index >= 0; index--) {
                GameRule<?> rule = applied.get(index);
                Object value = previous.get(rule);
                if (value == null) {
                    // The previous value could not be read, so it cannot be
                    // proven restored: report an incomplete rollback instead of
                    // claiming success.
                    rollbackComplete = false;
                    continue;
                }
                try {
                    if (!access.write(rule, value)) {
                        rollbackComplete = false;
                    }
                } catch (Throwable rollbackFailure) {
                    failure.addSuppressed(rollbackFailure);
                    rollbackComplete = false;
                }
            }
            try {
                access.setDifficulty(previousDifficulty);
            } catch (Throwable rollbackFailure) {
                failure.addSuppressed(rollbackFailure);
                rollbackComplete = false;
            }
            throw new ApplyException(failure, rollbackComplete, applied.size());
        }
    }

    /** Thrown after a partially applied preset has been rolled back. */
    public static final class ApplyException extends Exception {

        private static final long serialVersionUID = 1L;

        private final boolean rollbackComplete;
        private final int appliedRules;

        ApplyException(Throwable cause, boolean rollbackComplete, int appliedRules) {
            super(cause.getMessage(), cause);
            this.rollbackComplete = rollbackComplete;
            this.appliedRules = appliedRules;
        }

        public boolean isRollbackComplete() {
            return rollbackComplete;
        }

        /** Rules that had been written before the failure; all were restored when rollback completed. */
        public int getAppliedRules() {
            return appliedRules;
        }
    }
}
