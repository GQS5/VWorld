package studio.vack.vworld.command;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TabSuggestionsTest {

    private static final TabSuggestions.Source SOURCE = new TabSuggestions.Source() {
        @Override
        public List<String> worldNames() {
            return List.of("lobby", "survival", "testvoid");
        }

        @Override
        public List<String> loadedWorldNames() {
            return List.of("lobby", "testvoid");
        }

        @Override
        public List<String> loadedManagedWorldNames() {
            return List.of("survival");
        }

        @Override
        public List<String> loadableManagedWorldNames() {
            return List.of("survival", "skyblock");
        }

        @Override
        public List<String> unmanagedLoadedWorldNames() {
            return List.of("lobby");
        }

        @Override
        public List<String> deletableManagedWorldNames() {
            return List.of("survival");
        }

        @Override
        public List<String> trashEntryIds() {
            return List.of("spawn-20261212-143000-123-111", "spawn-20261212-150000-456-222");
        }

        @Override
        public List<String> onlinePlayerNames() {
            return List.of("Alice", "Bob");
        }

        @Override
        public List<String> gameRuleKeys() {
            return List.of("keepInventory", "keep_inventory", "doDaylightCycle");
        }

        @Override
        public List<String> presetNames() {
            return List.of("smp", "skyblock");
        }

        @Override
        public List<String> gameRulePages() {
            return List.of("1", "2", "3", "4", "5");
        }

        @Override
        public List<String> gameRuleValueSuggestions(String rule) {
            return rule.equalsIgnoreCase("keepInventory")
                    ? List.of("true", "false")
                    : List.of("0", "1", "100");
        }
    };

    private static TabSuggestions.Source sourceWith(boolean lifecycle, boolean presets) {
        return new TabSuggestions.Source() {
            @Override
            public List<String> worldNames() {
                return SOURCE.worldNames();
            }

            @Override
            public List<String> loadedWorldNames() {
                return SOURCE.loadedWorldNames();
            }

            @Override
            public List<String> loadedManagedWorldNames() {
                return SOURCE.loadedManagedWorldNames();
            }

            @Override
            public List<String> loadableManagedWorldNames() {
                return SOURCE.loadableManagedWorldNames();
            }

            @Override
            public List<String> unmanagedLoadedWorldNames() {
                return SOURCE.unmanagedLoadedWorldNames();
            }

            @Override
            public List<String> deletableManagedWorldNames() {
                return SOURCE.deletableManagedWorldNames();
            }

            @Override
            public List<String> trashEntryIds() {
                return SOURCE.trashEntryIds();
            }

            @Override
            public List<String> gameRuleKeys() {
                return SOURCE.gameRuleKeys();
            }

            @Override
            public List<String> presetNames() {
                return SOURCE.presetNames();
            }

            @Override
            public boolean lifecycleSupported() {
                return lifecycle;
            }

            @Override
            public boolean presetsSupported() {
                return presets;
            }
        };
    }

    @Test
    void completesRootSubcommands() {
        assertTrue(TabSuggestions.complete(SOURCE, new String[]{""}).contains("gamerule"));
        assertEquals(List.of("time"), TabSuggestions.complete(SOURCE, new String[]{"ti"}));
        assertEquals(List.of("list", "load"), TabSuggestions.complete(SOURCE, new String[]{"l"}));
    }

    @Test
    void completesWorldArgumentPerSubcommand() {
        assertEquals(List.of("survival"), TabSuggestions.complete(SOURCE, new String[]{"unload", "sur"}));
        assertEquals(List.of("skyblock"), TabSuggestions.complete(SOURCE, new String[]{"load", "sk"}));
        assertEquals(List.of("lobby", "testvoid"),
                TabSuggestions.complete(SOURCE, new String[]{"difficulty", ""}));
        assertEquals(List.of("testvoid"), TabSuggestions.complete(SOURCE, new String[]{"info", "test"}));
    }

    @Test
    void completesNestedArguments() {
        assertEquals(List.of("list", "apply"), TabSuggestions.complete(SOURCE, new String[]{"preset", ""}));
        assertEquals(List.of("night"), TabSuggestions.complete(SOURCE, new String[]{"time", "set", "lobby", "ni"}));
        assertEquals(List.of("smp"), TabSuggestions.complete(SOURCE, new String[]{"preset", "apply", "lobby", "sm"}));
        assertEquals(List.of("keepInventory"),
                TabSuggestions.complete(SOURCE, new String[]{"gamerule", "get", "lobby", "keepI"}));
        assertEquals(List.of("keep_inventory"),
                TabSuggestions.complete(SOURCE, new String[]{"gamerule", "set", "lobby", "keep_i"}));
        assertEquals(List.of("true"), TabSuggestions.complete(
                SOURCE, new String[]{"gamerule", "set", "lobby", "keepInventory", "tr"}));
        assertEquals(List.of("list", "get", "set", "reset"),
                TabSuggestions.complete(SOURCE, new String[]{"rule", ""}));
    }

    @Test
    void returnsNothingForFreeTextPositions() {
        assertEquals(List.of(), TabSuggestions.complete(SOURCE, new String[]{"create", "new"}));
        assertEquals(List.of(), TabSuggestions.complete(SOURCE, new String[]{"time", "query", "lobby", "extra", "x"}));
        assertEquals(List.of(), TabSuggestions.complete(SOURCE, new String[]{"reload", ""}));
        assertEquals(List.of(), TabSuggestions.complete(SOURCE, new String[]{"list", ""}));
    }

    @Test
    void completesTeleportWorldAndPlayerArguments() {
        assertEquals(List.of("lobby", "testvoid"),
                TabSuggestions.complete(SOURCE, new String[]{"teleport", ""}));
        assertEquals(List.of("testvoid"),
                TabSuggestions.complete(SOURCE, new String[]{"teleport", "test"}));
        assertEquals(List.of("Alice"),
                TabSuggestions.complete(SOURCE, new String[]{"teleport", "lobby", "Al"}));
        assertEquals(List.of(),
                TabSuggestions.complete(SOURCE, new String[]{"teleport", "lobby", "Alice", ""}));
        assertEquals(List.of(),
                TabSuggestions.complete(SOURCE, new String[]{"teleport", "lobby", ""},
                        TabSuggestions.Access.READ_ONLY));
        List<String> manageOnly = TabSuggestions.complete(SOURCE, new String[]{""},
                new TabSuggestions.Access(true, false));
        assertTrue(manageOnly.contains("teleport"));
        assertTrue(!TabSuggestions.complete(SOURCE, new String[]{""},
                TabSuggestions.Access.READ_ONLY).contains("teleport"));
    }

    @Test
    void filterIsCaseInsensitiveAndKeepsOrder() {
        assertEquals(List.of("lobby", "testvoid"),
                TabSuggestions.filter("", List.of("lobby", "testvoid")));
        assertEquals(List.of("SMP", "skyblock"), TabSuggestions.filter("s", List.of("SMP", "skyblock")));
        assertEquals(List.of("minecraft:max_entity_cramming"),
                TabSuggestions.filter("max", List.of("minecraft:max_entity_cramming", "keepInventory")));
        assertEquals(List.of("minecraft:keep_inventory"),
                TabSuggestions.filter("minecraft:k", List.of("minecraft:keep_inventory", "minecraft:spawn_mobs")));
    }

    @Test
    void completesImportAndDeleteArguments() {
        assertEquals(List.of("lobby"),
                TabSuggestions.complete(SOURCE, new String[]{"import", "lob"}));
        assertEquals(List.of("void", "normal"),
                TabSuggestions.complete(SOURCE, new String[]{"import", "lobby", ""}));
        assertEquals(List.of("normal"),
                TabSuggestions.complete(SOURCE, new String[]{"import", "lobby", "no"}));
        assertEquals(List.of("survival"),
                TabSuggestions.complete(SOURCE, new String[]{"delete", "sur"}));
        assertEquals(List.of("confirm"),
                TabSuggestions.complete(SOURCE, new String[]{"delete", "survival", "con"}));
    }

    @Test
    void completesPortalArguments() {
        assertEquals(List.of("end", "nether", "both", "status"),
                TabSuggestions.complete(SOURCE, new String[]{"portal", ""}));
        assertEquals(List.of("open", "close"),
                TabSuggestions.complete(SOURCE, new String[]{"portal", "end", ""}));
        assertEquals(List.of("close"),
                TabSuggestions.complete(SOURCE, new String[]{"portal", "both", "cl"}));
        assertEquals(List.of(),
                TabSuggestions.complete(SOURCE, new String[]{"portal", "status", ""}));
    }

    @Test
    void completesTrashArguments() {
        assertEquals(List.of("list", "restore", "purge"),
                TabSuggestions.complete(SOURCE, new String[]{"trash", ""}));
        assertEquals(List.of("trash"),
                TabSuggestions.complete(SOURCE, new String[]{"tr"}));
        assertEquals(List.of("spawn-20261212-143000-123-111", "spawn-20261212-150000-456-222"),
                TabSuggestions.complete(SOURCE, new String[]{"trash", "restore", "spawn"}));
        assertEquals(List.of("spawn-20261212-150000-456-222"),
                TabSuggestions.complete(SOURCE, new String[]{"trash", "purge", "spawn-20261212-15"}));
        assertEquals(List.of("confirm"),
                TabSuggestions.complete(SOURCE, new String[]{"trash", "purge", "spawn-20261212-143000-123-111", "con"}));
        assertEquals(List.of(),
                TabSuggestions.complete(SOURCE, new String[]{"trash", "list", ""}));
        assertEquals(List.of(),
                TabSuggestions.complete(SOURCE, new String[]{"trash", "restore", "spawn-20261212-143000-123-111", ""}));
    }

    @Test
    void completesTimeAddSpawnCoordinatesGameRulePagesAndTypedValues() {
        assertTrue(TabSuggestions.complete(SOURCE, new String[]{"time", "add", "lobby", ""})
                .containsAll(List.of("1000", "-1000", "6000", "-6000")));
        assertTrue(TabSuggestions.complete(SOURCE, new String[]{"time", "set", "lobby", "6"})
                .contains("6000"));
        assertEquals(List.of("1", "2", "3", "4", "5"),
                TabSuggestions.complete(SOURCE, new String[]{"gamerule", "list", "lobby", ""}));
        assertEquals(List.of("4"),
                TabSuggestions.complete(SOURCE, new String[]{"gamerule", "list", "lobby", "4"}));
        assertEquals(List.of("true", "false"),
                TabSuggestions.complete(SOURCE, new String[]{"gamerule", "set", "lobby", "keepInventory", ""}));
        assertEquals(List.of("0", "1", "100"),
                TabSuggestions.complete(SOURCE, new String[]{"gamerule", "set", "lobby", "keep_inventory", ""}));
        assertEquals(List.of("0"),
                TabSuggestions.complete(SOURCE, new String[]{"spawn", "set", "lobby", ""}));
        assertEquals(List.of("0"),
                TabSuggestions.complete(SOURCE, new String[]{"spawn", "set", "lobby", "0", ""}));
        assertEquals(List.of("0"),
                TabSuggestions.complete(SOURCE, new String[]{"spawn", "set", "lobby", "0", "64", ""}));
    }

    @Test
    void rejectsUnknownActionsAtDepth() {
        assertEquals(List.of(), TabSuggestions.complete(SOURCE, new String[]{"time", "foo", ""}));
        assertEquals(List.of(), TabSuggestions.complete(SOURCE, new String[]{"spawn", "foo", ""}));
        assertEquals(List.of(), TabSuggestions.complete(SOURCE, new String[]{"gamerule", "foo", ""}));
        assertEquals(List.of(), TabSuggestions.complete(SOURCE, new String[]{"portal", "foo", ""}));
        assertEquals(List.of(), TabSuggestions.complete(SOURCE, new String[]{"portal", "status", ""}));
    }

    @Test
    void hidesLifecycleRootsAndCandidatesWhereUnsupported() {
        TabSuggestions.Source noLifecycle = sourceWith(false, true);
        List<String> roots = TabSuggestions.complete(noLifecycle, new String[]{""});
        assertTrue(!roots.contains("create") && !roots.contains("import") && !roots.contains("load")
                && !roots.contains("unload") && !roots.contains("delete"));
        assertTrue(roots.contains("trash") && roots.contains("difficulty") && roots.contains("time"));
        assertEquals(List.of(), TabSuggestions.complete(noLifecycle, new String[]{"load", ""}));
        assertEquals(List.of(), TabSuggestions.complete(noLifecycle, new String[]{"delete", ""}));
        assertEquals(List.of(), TabSuggestions.complete(noLifecycle, new String[]{"import", ""}));

        TabSuggestions.Source noPresets = sourceWith(true, false);
        assertTrue(!TabSuggestions.complete(noPresets, new String[]{""}).contains("preset"));
        assertEquals(List.of(), TabSuggestions.complete(noPresets, new String[]{"preset", ""}));
        assertEquals(List.of(), TabSuggestions.complete(noPresets, new String[]{"preset", "apply", "lobby", ""}));
    }

    @Test
    void hidesSuggestionsAboveTheSendersAccess() {
        assertEquals(List.of("help", "list", "info", "time", "spawn", "gamerule", "rule", "preset"),
                TabSuggestions.complete(SOURCE, new String[]{""}, TabSuggestions.Access.READ_ONLY));
        assertEquals(List.of("rule", "reload"),
                TabSuggestions.complete(SOURCE, new String[]{"r"}));
        assertEquals(List.of("query"),
                TabSuggestions.complete(SOURCE, new String[]{"time", ""}, TabSuggestions.Access.READ_ONLY));
        assertEquals(List.of("get"),
                TabSuggestions.complete(SOURCE, new String[]{"spawn", ""}, TabSuggestions.Access.READ_ONLY));
        assertEquals(List.of("list", "get"),
                TabSuggestions.complete(SOURCE, new String[]{"gamerule", ""}, TabSuggestions.Access.READ_ONLY));
        assertEquals(List.of("list"),
                TabSuggestions.complete(SOURCE, new String[]{"preset", ""}, TabSuggestions.Access.READ_ONLY));
        assertEquals(List.of(),
                TabSuggestions.complete(SOURCE, new String[]{"portal", ""}, TabSuggestions.Access.READ_ONLY));
        assertEquals(List.of(),
                TabSuggestions.complete(SOURCE, new String[]{"trash", ""}, TabSuggestions.Access.READ_ONLY));
        assertEquals(List.of(),
                TabSuggestions.complete(SOURCE, new String[]{"trash", "restore", ""}, TabSuggestions.Access.READ_ONLY));
        // Write actions stay hidden at every depth, not only at the root action.
        assertEquals(List.of(),
                TabSuggestions.complete(SOURCE, new String[]{"time", "set", ""}, TabSuggestions.Access.READ_ONLY));
        assertEquals(List.of(),
                TabSuggestions.complete(SOURCE, new String[]{"time", "set", "lobby", ""}, TabSuggestions.Access.READ_ONLY));
        assertEquals(List.of(),
                TabSuggestions.complete(SOURCE, new String[]{"spawn", "set", ""}, TabSuggestions.Access.READ_ONLY));
        assertEquals(List.of(),
                TabSuggestions.complete(SOURCE, new String[]{"spawn", "set", "lobby", ""}, TabSuggestions.Access.READ_ONLY));
        assertEquals(List.of(),
                TabSuggestions.complete(SOURCE, new String[]{"gamerule", "set", ""}, TabSuggestions.Access.READ_ONLY));
        assertEquals(List.of(),
                TabSuggestions.complete(SOURCE, new String[]{"gamerule", "set", "lobby", ""}, TabSuggestions.Access.READ_ONLY));
        assertEquals(List.of(),
                TabSuggestions.complete(SOURCE, new String[]{"gamerule", "set", "lobby", "keepInventory", ""}, TabSuggestions.Access.READ_ONLY));
        assertEquals(List.of(),
                TabSuggestions.complete(SOURCE, new String[]{"preset", "apply", ""}, TabSuggestions.Access.READ_ONLY));
        assertEquals(List.of(),
                TabSuggestions.complete(SOURCE, new String[]{"preset", "apply", "lobby", ""}, TabSuggestions.Access.READ_ONLY));
        assertEquals(List.of(),
                TabSuggestions.complete(SOURCE, new String[]{"difficulty", ""}, TabSuggestions.Access.READ_ONLY));
        assertEquals(List.of(),
                TabSuggestions.complete(SOURCE, new String[]{"difficulty", "lobby", ""}, TabSuggestions.Access.READ_ONLY));
        assertEquals(List.of(),
                TabSuggestions.complete(SOURCE, new String[]{"import", ""}, TabSuggestions.Access.READ_ONLY));
        assertEquals(List.of(),
                TabSuggestions.complete(SOURCE, new String[]{"delete", ""}, TabSuggestions.Access.READ_ONLY));
        assertEquals(List.of(),
                TabSuggestions.complete(SOURCE, new String[]{"portal", "end", ""}, TabSuggestions.Access.READ_ONLY));

        List<String> manageOnly = TabSuggestions.complete(SOURCE, new String[]{""},
                new TabSuggestions.Access(true, false));
        assertTrue(manageOnly.contains("time"));
        assertTrue(!manageOnly.contains("create") && !manageOnly.contains("import")
                && !manageOnly.contains("delete") && !manageOnly.contains("reload")
                && !manageOnly.contains("portal") && !manageOnly.contains("trash"));
    }
}
