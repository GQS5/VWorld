package studio.vack.vworld.command.sub;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TrashNumbersTest {

    private final TrashNumbers numbers = new TrashNumbers();

    @Test
    void repeatingANumberNeverReachesTheNextWorld() {
        numbers.remember("admin", List.of("a", "b"));
        assertEquals("a", numbers.resolve("admin", "1", List.of("a", "b")));
        assertNull(numbers.resolve("admin", "1", List.of("b")), "entry 1 was purged; b is still number 2");
        assertEquals("b", numbers.resolve("admin", "2", List.of("b")));
    }

    @Test
    void theOrderStaysFixedForASenderWhoNeverListed() {
        assertEquals("a", numbers.resolve("console", "1", List.of("a", "b")));
        assertNull(numbers.resolve("console", "1", List.of("b")));
        numbers.remember("console", List.of("b"));
        assertEquals("b", numbers.resolve("console", "1", List.of("b")));
    }

    @Test
    void sendersDoNotShareNumbers() {
        numbers.remember("one", List.of("a", "b"));
        numbers.remember("two", List.of("b"));
        assertEquals("a", numbers.resolve("one", "1", List.of("a", "b")));
        assertEquals("b", numbers.resolve("two", "1", List.of("a", "b")));
    }

    @Test
    void rejectsNumbersThatWereNeverListed() {
        numbers.remember("admin", List.of("a"));
        assertNull(numbers.resolve("admin", "0", List.of("a")));
        assertNull(numbers.resolve("admin", "2", List.of("a", "b")));
        assertNull(numbers.resolve("admin", "99999999999", List.of("a")));
        assertTrue(TrashNumbers.isNumber("12"));
        assertTrue(TrashNumbers.isNumber("\u0661"), "Arabic digits go through the remembered list too");
        assertFalse(TrashNumbers.isNumber("arena-2"));
        assertFalse(TrashNumbers.isNumber(""));
    }
}
