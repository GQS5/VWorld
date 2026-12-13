package studio.vack.vworld.messages;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MessageServiceTest {

    @Test
    void translatesColoursAfterPlaceholderSubstitution() {
        assertEquals("\u00A7aYes", MessageService.render("{loaded}", Map.of("loaded", "&aYes")));
    }

    @Test
    void translatesColoursAlreadyPresentInTheMessageBody() {
        assertEquals("\u00A77Loaded: \u00A7aYes",
                MessageService.render("&7Loaded: {loaded}", Map.of("loaded", "&aYes")));
    }

    @Test
    void stripsSectionSignsFromPlaceholderValues() {
        assertEquals("safe", MessageService.render("{value}", Map.of("value", "\u00A7csafe")));
    }

    @Test
    void leavesUnknownPlaceholdersUntouched() {
        assertEquals("{unknown}", MessageService.render("{unknown}", Map.of("world", "spawn")));
    }
}
