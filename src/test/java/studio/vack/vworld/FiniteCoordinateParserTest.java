package studio.vack.vworld;

import org.junit.jupiter.api.Test;
import studio.vack.vworld.util.FiniteCoordinateParser;

import static org.junit.jupiter.api.Assertions.*;

class FiniteCoordinateParserTest {

    @Test
    void acceptsFiniteCoordinates() {
        assertEquals(12.5, FiniteCoordinateParser.parse("12.5"));
        assertEquals(-64.0, FiniteCoordinateParser.parse("-64"));
    }

    @Test
    void rejectsNanAndInfinities() {
        assertThrows(NumberFormatException.class, () -> FiniteCoordinateParser.parse("NaN"));
        assertThrows(NumberFormatException.class, () -> FiniteCoordinateParser.parse("Infinity"));
        assertThrows(NumberFormatException.class, () -> FiniteCoordinateParser.parse("-Infinity"));
    }
}
