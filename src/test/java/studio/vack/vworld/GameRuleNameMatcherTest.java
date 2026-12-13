package studio.vack.vworld;

import org.junit.jupiter.api.Test;
import studio.vack.vworld.util.GameRuleNameMatcher;

import static org.junit.jupiter.api.Assertions.*;

class GameRuleNameMatcherTest {

    @Test
    void matchesCaseInsensitivelyAndAcceptsMinecraftNamespace() {
        assertTrue(GameRuleNameMatcher.matches("KEEP_INVENTORY", "keep_inventory"));
        assertTrue(GameRuleNameMatcher.matches("minecraft:keep_inventory", "keep_inventory"));
    }

    @Test
    void doesNotCollapseDistinctIdentifiers() {
        assertFalse(GameRuleNameMatcher.matches("keep_inventory", "keepinventory"));
        assertFalse(GameRuleNameMatcher.matches("doMobSpawning", "do_mob_spawning"));
    }
}
