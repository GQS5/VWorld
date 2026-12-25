package studio.vack.vworld.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SeedParserTest {

    @Test
    void numbersAreKeptAndTextIsHashedLikeVanilla() {
        assertEquals(-4172144997902289642L, SeedParser.parse("-4172144997902289642"));
        assertEquals(42L, SeedParser.parse(" 42 "));
        assertEquals("glacier".hashCode(), SeedParser.parse("glacier"));
        assertEquals("99999999999999999999".hashCode(), SeedParser.parse("99999999999999999999"));
    }
}
