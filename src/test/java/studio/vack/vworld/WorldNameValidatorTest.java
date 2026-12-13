package studio.vack.vworld;

import org.junit.jupiter.api.Test;
import studio.vack.vworld.util.WorldNameValidator;

import static org.junit.jupiter.api.Assertions.*;

class WorldNameValidatorTest {

    @Test
    void acceptsSafeNames() {
        assertNull(WorldNameValidator.validate("spawn"));
        assertNull(WorldNameValidator.validate("resource_world-2"));
        assertNull(WorldNameValidator.validate("World123"));
    }

    @Test
    void rejectsTraversalAndUnsafeNames() {
        assertNotNull(WorldNameValidator.validate("../world"));
        assertNotNull(WorldNameValidator.validate(".hidden"));
        assertNotNull(WorldNameValidator.validate("space name"));
        assertNotNull(WorldNameValidator.validate("world/name"));
        assertNotNull(WorldNameValidator.validate(""));
        assertNotNull(WorldNameValidator.validate(null));
    }

    @Test
    void rejectsWindowsReservedDeviceNamesCaseInsensitively() {
        assertNotNull(WorldNameValidator.validate("CON"));
        assertNotNull(WorldNameValidator.validate("nul"));
        assertNotNull(WorldNameValidator.validate("Com1"));
        assertNotNull(WorldNameValidator.validate("LPT9"));
    }
}
