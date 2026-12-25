package studio.vack.vworld.command;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
        public List<String> importableWorldNames() {
            return List.of("lobby");
        }

        @Override
        public List<String> deletableManagedWorldNames() {
            return List.of("survival");
        }

        @Override
        public List<String> trashSelectors() {
            return List.of("1", "2", "spawn", "testvoid");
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
            public List<String> importableWorldNames() {
                return SOURCE.importableWorldNames();
            }

            @Override
            public List<String> deletableManagedWorldNames() {
                return SOURCE.deletableManagedWorldNames();
            }

            @Override
            public List<String> trashSelectors() {
                return SOURCE.trashSelectors();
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
    void completesOnlyTopLevelCommands() {
        assertEquals(List.of("help", "world", "list", "create", "import", "trash", "portal", "reload"),
                TabSuggestions.complete(SOURCE, new String[]{""}));
        assertEquals(List.of("world"), TabSuggestions.complete(SOURCE, new String[]{"w"}));
        assertEquals(List.of("list"), TabSuggestions.complete(SOURCE, new String[]{"l"}));
        assertEquals(List.of(), TabSuggestions.complete(SOURCE, new String[]{"ti"}));
        assertEquals(List.of(), TabSuggestions.complete(SOURCE, new String[]{"gamerule"}));
    }

    @Test
    void completesWorldNamesFirst() {
        assertEquals(List.of("lobby", "survival", "testvoid"),
                TabSuggestions.complete(SOURCE, new String[]{"world", ""}));
        assertEquals(List.of("lobby"), TabSuggestions.complete(SOURCE, new String[]{"world", "lob"}));
        assertEquals(List.of("testvoid"), TabSuggestions.complete(SOURCE, new String[]{"world", "test"}));
        // After a world name comes its action list.
        assertEquals(List.of("info", "teleport", "load", "unload", "difficulty",
                        "time", "spawn", "gamerule", "preset", "delete"),
                TabSuggestions.complete(SOURCE, new String[]{"world", "sur", ""}));
    }

    @Test
    void completesWorldActions() {
        assertEquals(List.of("info", "teleport", "load", "unload", "difficulty",
                        "time", "spawn", "gamerule", "preset", "delete"),
                TabSuggestions.complete(SOURCE, new String[]{"world", "lobby", ""}));
        assertEquals(List.of("teleport"),
                TabSuggestions.complete(SOURCE, new String[]{"world", "lobby", "tele"}));
        assertEquals(List.of("time"), TabSuggestions.complete(SOURCE, new String[]{"world", "lobby", "ti"}));
        assertEquals(List.of("Alice"),
                TabSuggestions.complete(SOURCE, new String[]{"world", "lobby", "teleport", "Al"}));
        assertEquals(List.of("peaceful", "easy", "normal", "hard"),
                TabSuggestions.complete(SOURCE, new String[]{"world", "lobby", "difficulty", ""}));
    }

    @Test
    void completesNestedWorldArguments() {
        assertEquals(List.of("set", "add", "query", "lock", "unlock"),
                TabSuggestions.complete(SOURCE, new String[]{"world", "lobby", "time", ""}));
        assertEquals(List.of("night"),
                TabSuggestions.complete(SOURCE, new String[]{"world", "lobby", "time", "set", "ni"}));
        assertEquals(List.of("smp"),
                TabSuggestions.complete(SOURCE, new String[]{"world", "lobby", "preset", "apply", "sm"}));
        assertEquals(List.of("keepInventory"),
                TabSuggestions.complete(SOURCE, new String[]{"world", "lobby", "gamerule", "get", "keepI"}));
        assertEquals(List.of("keep_inventory"),
                TabSuggestions.complete(SOURCE, new String[]{"world", "lobby", "rule", "set", "keep_i"}));
        assertEquals(List.of("true"), TabSuggestions.complete(
                SOURCE, new String[]{"world", "lobby", "gamerule", "set", "keepInventory", "tr"}));
    }

    @Test
    void returnsNothingForFreeTextPositions() {
        assertEquals(List.of(), TabSuggestions.complete(SOURCE, new String[]{"create", "new"}));
        assertEquals(List.of(), TabSuggestions.complete(
                SOURCE, new String[]{"world", "lobby", "time", "query", "extra"}));
        assertEquals(List.of(), TabSuggestions.complete(SOURCE, new String[]{"reload", ""}));
        assertEquals(List.of(), TabSuggestions.complete(SOURCE, new String[]{"list", ""}));
        assertEquals(List.of(), TabSuggestions.complete(SOURCE, new String[]{"world", "lobby", "info", "x"}));
    }

    @Test
    void completesImportArguments() {
        assertEquals(List.of("lobby"),
                TabSuggestions.complete(SOURCE, new String[]{"import", "lob"}));
        assertEquals(List.of("void", "normal", "flat", "nether", "end"),
                TabSuggestions.complete(SOURCE, new String[]{"import", "lobby", ""}));
        assertEquals(List.of("normal"),
                TabSuggestions.complete(SOURCE, new String[]{"import", "lobby", "no"}));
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
        assertEquals(List.of("1", "2", "spawn", "testvoid"),
                TabSuggestions.complete(SOURCE, new String[]{"trash", "restore", ""}));
        assertEquals(List.of("spawn"),
                TabSuggestions.complete(SOURCE, new String[]{"trash", "restore", "sp"}));
        assertEquals(List.of("2"),
                TabSuggestions.complete(SOURCE, new String[]{"trash", "purge", "2"}));
        assertEquals(List.of("confirm"),
                TabSuggestions.complete(SOURCE, new String[]{"trash", "purge", "1", "con"}));
        assertEquals(List.of(),
                TabSuggestions.complete(SOURCE, new String[]{"trash", "list", ""}));
        assertEquals(List.of(),
                TabSuggestions.complete(SOURCE, new String[]{"trash", "restore", "1", ""}));
    }

    @Test
    void completesWorldNamesForLegacyWorldFirstCommands() {
        assertEquals(List.of("lobby", "survival", "testvoid"),
                TabSuggestions.complete(SOURCE, new String[]{"info", ""}));
        assertEquals(List.of("survival", "skyblock"),
                TabSuggestions.complete(SOURCE, new String[]{"load", ""}));
        // unload, teleport and difficulty act on loaded worlds only.
        assertEquals(List.of("survival"),
                TabSuggestions.complete(SOURCE, new String[]{"unload", ""}));
        assertEquals(List.of("survival"),
                TabSuggestions.complete(SOURCE, new String[]{"delete", ""}));
        assertEquals(List.of("lobby", "testvoid"),
                TabSuggestions.complete(SOURCE, new String[]{"teleport", ""}));
        assertEquals(List.of("lobby", "testvoid"),
                TabSuggestions.complete(SOURCE, new String[]{"difficulty", ""}));
        // Load/unload/difficulty need manage; delete needs danger; teleport needs teleport.
        TabSuggestions.Access readOnly = new TabSuggestions.Access(false, false, false);
        assertEquals(List.of(),
                TabSuggestions.complete(SOURCE, new String[]{"load", ""}, readOnly));
        assertEquals(List.of(),
                TabSuggestions.complete(SOURCE, new String[]{"unload", ""}, readOnly));
        assertEquals(List.of(),
                TabSuggestions.complete(SOURCE, new String[]{"difficulty", ""}, readOnly));
        assertEquals(List.of(),
                TabSuggestions.complete(SOURCE, new String[]{"delete", ""}, readOnly));
        assertEquals(List.of(),
                TabSuggestions.complete(SOURCE, new String[]{"teleport", ""}, readOnly));
        // Reading a world still lists the managed worlds.
        assertEquals(List.of("lobby", "survival", "testvoid"),
                TabSuggestions.complete(SOURCE, new String[]{"info", ""}, readOnly));
    }

    @Test
    void completesLegacyActionFirstCommands() {
        assertEquals(List.of("set", "add", "query", "lock", "unlock"),
                TabSuggestions.complete(SOURCE, new String[]{"time", ""}));
        assertEquals(List.of("list", "get", "set", "reset"),
                TabSuggestions.complete(SOURCE, new String[]{"gamerule", ""}));
        assertEquals(List.of("set", "get"),
                TabSuggestions.complete(SOURCE, new String[]{"spawn", ""}));
        // The world name comes after the legacy action.
        assertEquals(List.of("lobby", "survival", "testvoid"),
                TabSuggestions.complete(SOURCE, new String[]{"time", "set", ""}));
        assertEquals(List.of("lobby", "survival", "testvoid"),
                TabSuggestions.complete(SOURCE, new String[]{"time", "query", ""}));
        assertEquals(List.of("lobby", "survival", "testvoid"),
                TabSuggestions.complete(SOURCE, new String[]{"gamerule", "set", ""}));
        assertEquals(List.of("lobby", "survival", "testvoid"),
                TabSuggestions.complete(SOURCE, new String[]{"gamerule", "list", ""}));
        assertEquals(List.of("lobby", "survival", "testvoid"),
                TabSuggestions.complete(SOURCE, new String[]{"spawn", "set", ""}));
        assertEquals(List.of("lobby", "survival", "testvoid"),
                TabSuggestions.complete(SOURCE, new String[]{"spawn", "get", ""}));
        assertEquals(List.of(),
                TabSuggestions.complete(SOURCE, new String[]{"time", "foo", ""}));
        assertEquals(List.of(),
                TabSuggestions.complete(SOURCE, new String[]{"gamerule", "foo", ""}));
        // Write actions of action-first commands need manage.
        TabSuggestions.Access readOnly = new TabSuggestions.Access(false, false, false);
        assertEquals(List.of("query"),
                TabSuggestions.complete(SOURCE, new String[]{"time", ""}, readOnly));
        assertEquals(List.of(),
                TabSuggestions.complete(SOURCE, new String[]{"time", "set", ""}, readOnly));
        assertEquals(List.of(),
                TabSuggestions.complete(SOURCE, new String[]{"gamerule", "set", ""}, readOnly));
        assertEquals(List.of("get"),
                TabSuggestions.complete(SOURCE, new String[]{"spawn", ""}, readOnly));
        assertEquals(List.of(),
                TabSuggestions.complete(SOURCE, new String[]{"spawn", "set", ""}, readOnly));
    }

    @Test
    void completesTeleportPlayerForLegacyCommand() {
        assertEquals(List.of("Alice", "Bob"),
                TabSuggestions.complete(SOURCE, new String[]{"teleport", "lobby", ""}));
        assertEquals(List.of("Bob"),
                TabSuggestions.complete(SOURCE, new String[]{"teleport", "lobby", "b"}));
    }

    @Test
    void completesLegacyDepthFourAndDeeperArguments() {
        assertEquals(List.of("6000"),
                TabSuggestions.complete(SOURCE, new String[]{"time", "set", "lobby", "6"}));
        assertEquals(List.of("true", "false"),
                TabSuggestions.complete(SOURCE, new String[]{"gamerule", "set", "lobby", "keepInventory", ""}));
        assertEquals(List.of("0"),
                TabSuggestions.complete(SOURCE, new String[]{"spawn", "set", "lobby", "0", "64", ""}));
        assertEquals(List.of("smp", "skyblock"),
                TabSuggestions.complete(SOURCE, new String[]{"preset", "apply", "lobby", ""}));
        assertEquals(List.of("confirm"),
                TabSuggestions.complete(SOURCE, new String[]{"trash", "purge", "1", "con"}));
    }

    @Test
    void completesTimeAddSpawnCoordinatesGameRulePagesAndTypedValues() {
        assertTrue(TabSuggestions.complete(SOURCE,
                        new String[]{"world", "lobby", "time", "add", ""})
                .containsAll(List.of("1000", "-1000", "6000", "-6000")));
        assertTrue(TabSuggestions.complete(SOURCE,
                        new String[]{"world", "lobby", "time", "set", "6"})
                .contains("6000"));
        assertEquals(List.of("1", "2", "3", "4", "5"),
                TabSuggestions.complete(SOURCE, new String[]{"world", "lobby", "gamerule", "list", ""}));
        assertEquals(List.of("4"),
                TabSuggestions.complete(SOURCE, new String[]{"world", "lobby", "gamerule", "list", "4"}));
        assertEquals(List.of("true", "false"),
                TabSuggestions.complete(SOURCE,
                        new String[]{"world", "lobby", "gamerule", "set", "keepInventory", ""}));
        assertEquals(List.of("0", "1", "100"),
                TabSuggestions.complete(SOURCE,
                        new String[]{"world", "lobby", "gamerule", "set", "keep_inventory", ""}));
        assertEquals(List.of("0"),
                TabSuggestions.complete(SOURCE, new String[]{"world", "lobby", "spawn", "set", ""}));
        assertEquals(List.of("0"),
                TabSuggestions.complete(SOURCE, new String[]{"world", "lobby", "spawn", "set", "0", ""}));
        assertEquals(List.of("0"),
                TabSuggestions.complete(SOURCE,
                        new String[]{"world", "lobby", "spawn", "set", "0", "64", ""}));
    }

    @Test
    void rejectsUnknownActionsAtDepth() {
        assertEquals(List.of(), TabSuggestions.complete(SOURCE, new String[]{"world", "lobby", "foo", ""}));
        assertEquals(List.of(), TabSuggestions.complete(SOURCE, new String[]{"world", "lobby", "spawn", "foo", ""}));
        assertEquals(List.of(), TabSuggestions.complete(SOURCE, new String[]{"world", "lobby", "time", "foo", ""}));
        assertEquals(List.of(), TabSuggestions.complete(SOURCE, new String[]{"world", "lobby", "gamerule", "foo", ""}));
        assertEquals(List.of(), TabSuggestions.complete(SOURCE, new String[]{"portal", "foo", ""}));
        assertEquals(List.of(), TabSuggestions.complete(SOURCE, new String[]{"portal", "status", ""}));
    }

    @Test
    void hidesLifecycleActionsWhereUnsupported() {
        TabSuggestions.Source noLifecycle = sourceWith(false, true);
        List<String> roots = TabSuggestions.complete(noLifecycle, new String[]{""});
        assertFalse(roots.contains("create"));
        assertFalse(roots.contains("import"));
        assertTrue(roots.contains("world") && roots.contains("trash"));

        List<String> actions = TabSuggestions.complete(noLifecycle, new String[]{"world", "lobby", ""});
        assertFalse(actions.contains("load"));
        assertFalse(actions.contains("unload"));
        assertFalse(actions.contains("delete"));
        assertTrue(actions.contains("teleport") && actions.contains("time"));

        assertEquals(List.of(), TabSuggestions.complete(noLifecycle, new String[]{"world", "lobby", "load", ""}));
        assertEquals(List.of(), TabSuggestions.complete(noLifecycle, new String[]{"world", "lobby", "delete", ""}));
        assertEquals(List.of(), TabSuggestions.complete(noLifecycle, new String[]{"import", ""}));
    }

    @Test
    void hidesPresetActionsWhenUnsupported() {
        TabSuggestions.Source noPresets = sourceWith(true, false);
        assertTrue(!TabSuggestions.complete(noPresets, new String[]{""}).contains("preset"));
        assertEquals(List.of(), TabSuggestions.complete(noPresets, new String[]{"world", "lobby", "preset", ""}));
        assertEquals(List.of(), TabSuggestions.complete(
                noPresets, new String[]{"world", "lobby", "preset", "apply", ""}));
    }

    @Test
    void hidesSuggestionsAboveTheSendersAccess() {
        assertEquals(List.of("help", "world", "list"),
                TabSuggestions.complete(SOURCE, new String[]{""}, TabSuggestions.Access.READ_ONLY));
        assertEquals(List.of("info", "time", "spawn", "gamerule", "preset"),
                TabSuggestions.complete(SOURCE, new String[]{"world", "lobby", ""},
                        new TabSuggestions.Access(false, false, false)));

        TabSuggestions.Access readOnly = TabSuggestions.Access.READ_ONLY;
        assertEquals(List.of("query"),
                TabSuggestions.complete(SOURCE, new String[]{"world", "lobby", "time", ""}, readOnly));
        assertEquals(List.of("get"),
                TabSuggestions.complete(SOURCE, new String[]{"world", "lobby", "spawn", ""}, readOnly));
        assertEquals(List.of("list", "get"),
                TabSuggestions.complete(SOURCE, new String[]{"world", "lobby", "gamerule", ""}, readOnly));
        assertEquals(List.of("list"),
                TabSuggestions.complete(SOURCE, new String[]{"world", "lobby", "preset", ""}, readOnly));

        // Write-only positions stay empty at every depth.
        assertEquals(List.of(), TabSuggestions.complete(
                SOURCE, new String[]{"world", "lobby", "time", "set", ""}, readOnly));
        assertEquals(List.of(), TabSuggestions.complete(
                SOURCE, new String[]{"world", "lobby", "time", "set", "lobby", ""}, readOnly));
        assertEquals(List.of(), TabSuggestions.complete(
                SOURCE, new String[]{"world", "lobby", "spawn", "set", ""}, readOnly));
        assertEquals(List.of(), TabSuggestions.complete(
                SOURCE, new String[]{"world", "lobby", "gamerule", "set", ""}, readOnly));
        assertEquals(List.of(), TabSuggestions.complete(
                SOURCE, new String[]{"world", "lobby", "preset", "apply", ""}, readOnly));
        assertEquals(List.of(), TabSuggestions.complete(
                SOURCE, new String[]{"world", "lobby", "difficulty", ""}, readOnly));
        assertEquals(List.of(), TabSuggestions.complete(
                SOURCE, new String[]{"world", "lobby", "teleport", ""}, readOnly));
        assertEquals(List.of(), TabSuggestions.complete(SOURCE, new String[]{"trash", ""}, readOnly));
        assertEquals(List.of(), TabSuggestions.complete(SOURCE, new String[]{"portal", ""}, readOnly));

        List<String> manageOnly = TabSuggestions.complete(SOURCE, new String[]{""},
                new TabSuggestions.Access(true, false));
        assertEquals(List.of("help", "world", "list"), manageOnly);
        assertTrue(TabSuggestions.complete(SOURCE, new String[]{"world", "lobby", ""},
                new TabSuggestions.Access(true, false)).contains("teleport"));
    }
}
