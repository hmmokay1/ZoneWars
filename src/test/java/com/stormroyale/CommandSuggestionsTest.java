package com.stormroyale;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CommandSuggestionsTest {
    @Test
    void queueSuggestsVoteForPermissionHolder() {
        assertEquals(List.of("vote"), CommandSuggestions.complete("queue", new String[]{""}, true, false, false));
        assertEquals(List.of("vote"), CommandSuggestions.complete("queue", new String[]{"v"}, true, false, false));
        assertEquals(List.of(), CommandSuggestions.complete("queue", new String[]{""}, false, false, false));
    }

    @Test
    void stormAdminFiltersTopLevelSuggestionsByPermission() {
        assertEquals(List.of("reload", "reset"),
                CommandSuggestions.complete("stormadmin", new String[]{"r"}, true, true, false));
        assertEquals(List.of("testmode"),
                CommandSuggestions.complete("stormadmin", new String[]{"t"}, true, false, true));
    }

    @Test
    void testModeSuggestsOnAndOff() {
        assertEquals(List.of("on", "off"),
                CommandSuggestions.complete("stormadmin", new String[]{"testmode", ""}, true, false, true));
        assertEquals(List.of("on", "off"),
                CommandSuggestions.complete("stormadmin", new String[]{"testmode", "o"}, true, false, true));
        assertEquals(List.of(),
                CommandSuggestions.complete("stormadmin", new String[]{"testmode", "o"}, true, false, false));
    }

    @Test
    void arenaSetupCommandsAreAdminOnlyAndSuggested() {
        assertEquals(List.of("arena"),
                CommandSuggestions.complete("stormadmin", new String[]{"a"}, true, true, false));
        assertEquals(List.of("addspawn", "addchest", "list"),
                CommandSuggestions.complete("stormadmin", new String[]{"arena", ""}, true, true, false));
        assertEquals(List.of(),
                CommandSuggestions.complete("stormadmin", new String[]{"arena", ""}, true, false, false));
    }

    @Test
    void suggestionsDoNotExceedSupportedArgumentDepth() {
        assertEquals(List.of(),
                CommandSuggestions.complete("stormadmin", new String[]{"status", ""}, true, true, true));
        assertEquals(List.of(),
                CommandSuggestions.complete("unknown", new String[]{""}, true, true, true));
    }
}
