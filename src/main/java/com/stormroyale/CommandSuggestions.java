package com.stormroyale;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class CommandSuggestions {
    private CommandSuggestions() {}

    static List<String> complete(String command, String[] args, boolean queuePermission,
                                 boolean adminPermission, boolean testModePermission) {
        if (command.equalsIgnoreCase("queue")) {
            if (!queuePermission) return List.of();
            if (args.length == 0) return List.of("vote");
            if (args.length == 1) return startsWith(List.of("vote"), args[0]);
            return List.of();
        }
        if (!command.equalsIgnoreCase("stormadmin")) return List.of();

        if (args.length == 0) {
            List<String> suggestions = new ArrayList<>();
            if (adminPermission) suggestions.addAll(List.of("status", "reload", "reset", "arena"));
            if (testModePermission) suggestions.add("testmode");
            return List.copyOf(suggestions);
        }
        if (args.length == 1) {
            List<String> suggestions = new ArrayList<>();
            if (adminPermission) suggestions.addAll(List.of("status", "reload", "reset", "arena"));
            if (testModePermission) suggestions.add("testmode");
            return startsWith(suggestions, args[0]);
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("arena") && adminPermission) {
            return startsWith(List.of("addspawn", "addchest", "list"), args[1]);
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("testmode")
                && testModePermission) {
            return startsWith(List.of("on", "off"), args[1]);
        }
        return List.of();
    }

    private static List<String> startsWith(List<String> choices, String prefix) {
        String normalized = prefix.toLowerCase(Locale.ROOT);
        List<String> matches = new ArrayList<>();
        for (String choice : choices) {
            if (choice.toLowerCase(Locale.ROOT).startsWith(normalized)) matches.add(choice);
        }
        return List.copyOf(matches);
    }
}
