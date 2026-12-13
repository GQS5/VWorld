package studio.vack.vworld;

import org.junit.jupiter.api.Test;
import studio.vack.vworld.util.WorldTimeParser;

import static org.junit.jupiter.api.Assertions.*;

class WorldTimeParserTest {
    @Test void parsesNamedTimes() {
        assertEquals(1000L, WorldTimeParser.parse("day"));
        assertEquals(6000L, WorldTimeParser.parse("NOON"));
        assertEquals(12000L, WorldTimeParser.parse("sunset"));
        assertEquals(13000L, WorldTimeParser.parse("night"));
        assertEquals(18000L, WorldTimeParser.parse("midnight"));
    }
    @Test void parsesTickValuesAtBoundaries() {
        assertEquals(0L, WorldTimeParser.parse("0"));
        assertEquals(23999L, WorldTimeParser.parse("23999"));
    }
    @Test void rejectsOutOfRangeAndInvalidValues() {
        assertThrows(IllegalArgumentException.class, () -> WorldTimeParser.parse("24000"));
        assertThrows(IllegalArgumentException.class, () -> WorldTimeParser.parse("-1"));
        assertThrows(IllegalArgumentException.class, () -> WorldTimeParser.parse("dawn-ish"));
    }
}
