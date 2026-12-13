package studio.vack.vworld.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class LegacyColorsTest {

    @Test
    void translatesStandardCodes() {
        assertEquals("\u00A7aYes", LegacyColors.translate("&aYes"));
        assertEquals("\u00A77Loaded: \u00A7aYes", LegacyColors.translate("&7Loaded: &aYes"));
    }

    @Test
    void lowercasesUppercaseCodes() {
        assertEquals("\u00A7aYes", LegacyColors.translate("&AYes"));
    }

    @Test
    void translatesHexColours() {
        assertEquals("\u00A7x\u00A7f\u00A7f\u00A70\u00A70\u00A70\u00A70Red",
                LegacyColors.translate("&#FF0000Red"));
    }

    @Test
    void leavesNonColourAmpersandsAlone() {
        assertEquals("R&X", LegacyColors.translate("R&X"));
        assertEquals("&&", LegacyColors.translate("&&"));
        assertEquals("ends with &", LegacyColors.translate("ends with &"));
        assertEquals("#12345", LegacyColors.translate("#12345"));
    }

    @Test
    void handlesNullAndEmptyInput() {
        assertNull(LegacyColors.translate(null));
        assertEquals("", LegacyColors.translate(""));
    }
}
