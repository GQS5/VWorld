package studio.vack.vworld.command.sub;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

class WorldCommandTest {

    @Test
    void keepsWorldFirstActionsInTheirExistingOrder() {
        assertArrayEquals(new String[]{"info", "spawn"},
                WorldCommand.legacyArguments("info", "spawn", new String[]{"world", "spawn", "info"}));
        assertArrayEquals(new String[]{"teleport", "lobby", "Alice"},
                WorldCommand.legacyArguments("teleport", "lobby",
                        new String[]{"world", "lobby", "teleport", "Alice"}));
        assertArrayEquals(new String[]{"difficulty", "lobby", "hard"},
                WorldCommand.legacyArguments("difficulty", "lobby",
                        new String[]{"world", "lobby", "difficulty", "hard"}));
    }

    @Test
    void movesTheSubActionInFrontOfTheWorldForActionFirstCommands() {
        assertArrayEquals(new String[]{"time", "set", "lobby", "night"},
                WorldCommand.legacyArguments("time", "lobby",
                        new String[]{"world", "lobby", "time", "set", "night"}));
        assertArrayEquals(new String[]{"gamerule", "set", "lobby", "keepInventory", "true"},
                WorldCommand.legacyArguments("gamerule", "lobby",
                        new String[]{"world", "lobby", "gamerule", "set", "keepInventory", "true"}));
        assertArrayEquals(new String[]{"spawn", "set", "lobby", "0", "64", "0"},
                WorldCommand.legacyArguments("spawn", "lobby",
                        new String[]{"world", "lobby", "spawn", "set", "0", "64", "0"}));
        assertArrayEquals(new String[]{"preset", "apply", "lobby", "smp"},
                WorldCommand.legacyArguments("preset", "lobby",
                        new String[]{"world", "lobby", "preset", "apply", "smp"}));
    }

    @Test
    void lowercasesTheSubActionOnly() {
        assertArrayEquals(new String[]{"time", "set", "MyWorld", "Day"},
                WorldCommand.legacyArguments("time", "MyWorld",
                        new String[]{"world", "MyWorld", "time", "SET", "Day"}));
    }
}
