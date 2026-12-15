package studio.vack.vworld.preset;

import org.bukkit.Difficulty;
import org.bukkit.GameRule;
import org.junit.jupiter.api.Test;

import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PresetApplierTest {

    private static final GameRule<Boolean> FIRST = GameRule.KEEP_INVENTORY;
    private static final GameRule<Boolean> SECOND = GameRule.DO_MOB_SPAWNING;
    private static final GameRule<Boolean> THIRD = GameRule.MOB_GRIEFING;

    @Test
    void appliesEveryRuleAndDifficultyOnSuccess() throws Exception {
        FakeAccess access = new FakeAccess();
        access.values.put(FIRST, Boolean.FALSE);
        access.values.put(SECOND, Boolean.TRUE);
        access.values.put(THIRD, Boolean.FALSE);

        int applied = PresetApplier.apply(updates(), Difficulty.HARD, access);

        assertEquals(3, applied);
        assertEquals(Boolean.TRUE, access.values.get(FIRST));
        assertEquals(Boolean.FALSE, access.values.get(SECOND));
        assertEquals(Boolean.TRUE, access.values.get(THIRD));
        assertEquals(Difficulty.HARD, access.difficulty);
    }

    @Test
    void restoresEveryTouchedValueWhenAWriteFailsMidway() {
        FakeAccess access = new FakeAccess();
        access.values.put(FIRST, Boolean.FALSE);
        access.values.put(SECOND, Boolean.TRUE);
        access.values.put(THIRD, Boolean.FALSE);
        access.reject.add(SECOND);

        PresetApplier.ApplyException failure = assertThrows(PresetApplier.ApplyException.class,
                () -> PresetApplier.apply(updates(), Difficulty.HARD, access));

        assertTrue(failure.isRollbackComplete());
        assertEquals(1, failure.getAppliedRules());
        assertEquals(Boolean.FALSE, access.values.get(FIRST), "first rule must be restored");
        assertEquals(Boolean.TRUE, access.values.get(SECOND), "rejected rule keeps its old value");
        assertEquals(Boolean.FALSE, access.values.get(THIRD), "untouched rule keeps its old value");
        assertEquals(Difficulty.NORMAL, access.difficulty, "difficulty must be restored");
    }

    @Test
    void reportsIncompleteRollbackInsteadOfHidingIt() {
        FakeAccess access = new FakeAccess();
        access.values.put(FIRST, Boolean.FALSE);
        access.values.put(SECOND, Boolean.TRUE);
        access.reject.add(SECOND);
        access.failEveryWriteAfterRejection = true;

        PresetApplier.ApplyException failure = assertThrows(PresetApplier.ApplyException.class,
                () -> PresetApplier.apply(updates(), Difficulty.HARD, access));

        assertFalse(failure.isRollbackComplete());
        assertTrue(failure.getCause().getSuppressed().length > 0,
                "rollback failures must stay attached to the cause");
    }

    @Test
    void skipsRollbackForRulesWithoutAPreviousValue() throws Exception {
        FakeAccess access = new FakeAccess();
        access.values.put(SECOND, Boolean.TRUE);
        Map<GameRule<?>, Object> updates = new LinkedHashMap<>();
        updates.put(FIRST, Boolean.TRUE);
        updates.put(SECOND, Boolean.FALSE);

        int applied = PresetApplier.apply(updates, Difficulty.EASY, access);

        assertEquals(2, applied);
        assertEquals(Boolean.TRUE, access.values.get(FIRST));
        assertEquals(Boolean.FALSE, access.values.get(SECOND));
    }

    @Test
    void reportsIncompleteRollbackWhenAPreviousValueWasUnreadable() {
        FakeAccess access = new FakeAccess();
        // FIRST has no readable previous value; SECOND is rejected.
        access.values.put(SECOND, Boolean.TRUE);
        access.reject.add(SECOND);
        Map<GameRule<?>, Object> updates = new LinkedHashMap<>();
        updates.put(FIRST, Boolean.TRUE);
        updates.put(SECOND, Boolean.FALSE);

        PresetApplier.ApplyException failure = assertThrows(PresetApplier.ApplyException.class,
                () -> PresetApplier.apply(updates, Difficulty.HARD, access));

        assertFalse(failure.isRollbackComplete(),
                "an unreadable previous value cannot be proven restored");
        assertEquals(Boolean.TRUE, access.values.get(FIRST), "the written rule keeps its new value");
    }

    private static Map<GameRule<?>, Object> updates() {
        Map<GameRule<?>, Object> updates = new LinkedHashMap<>();
        updates.put(FIRST, Boolean.TRUE);
        updates.put(SECOND, Boolean.FALSE);
        updates.put(THIRD, Boolean.TRUE);
        return updates;
    }

    /** In-memory world stand-in that can reject specific rules. */
    private static final class FakeAccess implements PresetApplier.Access {

        private final Map<GameRule<?>, Object> values = new IdentityHashMap<>();
        private final Set<GameRule<?>> reject = ConcurrentHashMap.newKeySet();
        private boolean failEveryWriteAfterRejection;
        private boolean rejected;
        private Difficulty difficulty = Difficulty.NORMAL;

        @Override
        public Object read(GameRule<?> rule) {
            return values.get(rule);
        }

        @Override
        public boolean write(GameRule<?> rule, Object value) {
            if (reject.contains(rule)) {
                rejected = true;
                return false;
            }
            if (rejected && failEveryWriteAfterRejection) {
                throw new IllegalStateException("simulated rollback failure for " + rule);
            }
            values.put(rule, value);
            return true;
        }

        @Override
        public Difficulty getDifficulty() {
            return difficulty;
        }

        @Override
        public void setDifficulty(Difficulty difficulty) {
            this.difficulty = difficulty;
        }
    }
}
