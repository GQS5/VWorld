package studio.vack.vworld;

import org.bukkit.World;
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
    void everyKindKnowsItsDimension() {
        assertEquals(World.Environment.NORMAL, WorldKind.parse("flat").environment());
        assertEquals(World.Environment.NETHER, WorldKind.parse("nether").environment());
        assertEquals(World.Environment.THE_END, WorldKind.parse("End").environment());
    }

    @Test
    void rejectsUnknownKinds() {
        assertThrows(IllegalArgumentException.class, () -> WorldKind.parse("amplified"));
        assertThrows(IllegalArgumentException.class, () -> WorldKind.parse(null));
    }
}
