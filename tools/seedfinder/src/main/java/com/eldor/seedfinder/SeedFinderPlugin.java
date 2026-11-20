package com.eldor.seedfinder;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Searches for seeds for the Speedrun Impostor game mode. It builds and throws away a world for
 * every candidate, so it belongs on a server of its own (find-seeds.bat), not on the one people
 * play on.
 */
public final class SeedFinderPlugin extends JavaPlugin {

    private Scanner scanner;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        scanner = new Scanner(this);
        scanner.cleanup();

        // find-seeds.bat starts the server with -Dseedfinder.auto=true: search, then shut down.
        if (Boolean.getBoolean("seedfinder.auto")) {
            int count = Integer.getInteger("seedfinder.count", getConfig().getInt("search.seeds", 10));
            Bukkit.getScheduler().runTaskLater(this,
                    () -> scanner.start(count, Bukkit.getConsoleSender(), Bukkit::shutdown), 40L);
        }
    }

    @Override
    public void onDisable() {
        if (scanner != null) {
            scanner.shutdown();
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String action = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        switch (action) {
            case "start" -> {
                int count = getConfig().getInt("search.seeds", 10);
                if (args.length > 1) {
                    try {
                        count = Integer.parseInt(args[1]);
                    } catch (NumberFormatException e) {
                        sender.sendMessage("'" + args[1] + "' is not a number.");
                        return true;
                    }
                }
                scanner.start(count, sender, null);
            }
            case "stop" -> {
                if (scanner.busy()) {
                    scanner.stop("Stopped.");
                } else {
                    sender.sendMessage("SeedFinder is not searching.");
                }
            }
            case "status" -> sender.sendMessage(scanner.status());
            case "check" -> {
                if (args.length < 2) {
                    sender.sendMessage("Usage: /seedfinder check <seed>");
                    return true;
                }
                scanner.check(parseSeed(args[1]), sender);
            }
            case "selftest" -> {
                int seeds = 5;
                if (args.length > 1) {
                    try {
                        seeds = Integer.parseInt(args[1]);
                    } catch (NumberFormatException e) {
                        sender.sendMessage("'" + args[1] + "' is not a number.");
                        return true;
                    }
                }
                scanner.selfTest(seeds, sender);
            }
            default -> {
                sender.sendMessage("/seedfinder start [count]  - search until that many seeds are found");
                sender.sendMessage("/seedfinder stop           - stop searching");
                sender.sendMessage("/seedfinder status         - progress so far");
                sender.sendMessage("/seedfinder check <seed>   - describe one seed");
                sender.sendMessage("Results: " + scanner.textFile().getAbsolutePath());
            }
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> options = new ArrayList<>();
        if (args.length == 1) {
            for (String option : List.of("start", "stop", "status", "check")) {
                if (option.startsWith(args[0].toLowerCase(Locale.ROOT))) {
                    options.add(option);
                }
            }
        }
        return options;
    }

    /** Vanilla's rule: a number is used as it is, any other text is hashed. */
    private static long parseSeed(String text) {
        try {
            return Long.parseLong(text.trim());
        } catch (NumberFormatException e) {
            return text.trim().hashCode();
        }
    }
}
