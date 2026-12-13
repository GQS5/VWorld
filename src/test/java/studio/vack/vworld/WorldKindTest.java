package studio.vack.vworld;

import org.junit.jupiter.api.Test;
import studio.vack.vworld.api.WorldKind;

import static org.junit.jupiter.api.Assertions.*;

class WorldKindTest {

    @Test
    void parsesCaseInsensitively() {
        assertEquals(WorldKind.VOID, WorldKind.parse("void"));
        assertEquals(WorldKind.NORMAL, WorldKind.parse("NORMAL"));
    }

    @Test
    void rejectsUnknownKinds() {
        assertThrows(IllegalArgumentException.class, () -> WorldKind.parse("flat"));
        assertThrows(IllegalArgumentException.class, () -> WorldKind.parse(null));
    }
}
