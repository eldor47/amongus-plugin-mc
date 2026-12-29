package com.eldor.speedrunimpostor.commands;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.game.BarterManager;
import com.eldor.speedrunimpostor.game.GameManager;
import com.eldor.speedrunimpostor.game.PlayerData;
import com.eldor.speedrunimpostor.game.Role;
import com.eldor.speedrunimpostor.game.SabotageManager.SabotageType;
import com.eldor.speedrunimpostor.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** /impostor - match administration. */
public final class AdminCommand implements CommandExecutor, TabCompleter {

    private static final List<String> SUBCOMMANDS = List.of("start", "stop", "reset", "status", "tips", "defaults", "assign", "role", "roles", "picks", "reveal", "skip", "sabotage", "seed", "seedtype", "inverted", "trades", "course", "gameroom", "stats", "sites", "parkour", "schematics", "bounty", "reload", "settings", "set", "unset");
    private static final List<String> LOCATIONS = List.of("room", "button", "fallback");

    private final SpeedrunImpostorPlugin plugin;

    public AdminCommand(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        GameManager game = plugin.game();
        String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "start" -> game.start(sender, args.length > 1 && args[1].equalsIgnoreCase("force"));
            case "stop" -> {
                if (!game.isActive()) {
                    sender.sendMessage(Text.prefixed("<gray>There is no match to stop."));
                } else {
                    game.stop("The match was stopped by an admin.");
                }
            }
            case "reset" -> game.reset(sender);
            case "status" -> status(sender);
            case "assign" -> {
                if (args.length < 3) {
                    sender.sendMessage(Text.prefixed("<red>Usage: /" + label + " assign <player> <impostor|crewmate>"));
                    return true;
                }
                Player target = Bukkit.getPlayerExact(args[1]);
                Role role = Role.parse(args[2]);
                if (target == null) {
                    sender.sendMessage(Text.prefixed("<red>That player is not online."));
                } else if (role == null) {
                    sender.sendMessage(Text.prefixed("<red>Role must be impostor or crewmate."));
                } else {
                    game.assign(sender, target, role);
                }
            }
            case "role" -> {
                Player target = args.length < 3 ? null : Bukkit.getPlayerExact(args[1]);
                if (args.length < 3) {
                    sender.sendMessage(Text.prefixed("<red>Usage: /" + label + " role <player> <" + String.join("|", com.eldor.speedrunimpostor.game.SpecialRole.ids()) + "|none>"));
                } else if (target == null) {
                    sender.sendMessage(Text.prefixed("<red>That player is not online."));
                } else {
                    plugin.roles().force(sender, target, args[2]);
                }
            }
            case "roles" -> {
                if (args.length >= 3 && (args[2].equalsIgnoreCase("on") || args[2].equalsIgnoreCase("off"))) {
                    plugin.roles().toggle(sender, args[1], args[2].equalsIgnoreCase("on"));
                } else if (args.length == 1) {
                    plugin.roles().list(sender);
                } else {
                    sender.sendMessage(Text.prefixed("<red>Usage: /" + label + " roles [<name|all> <on|off>]"));
                }
            }
            case "picks" -> picks(sender, args, label);
            case "reveal" -> reveal(sender);
            case "skip" -> sender.sendMessage(Text.prefixed(plugin.meetings().skipPhase()
                    ? "<green>Skipping to the next meeting phase." : "<gray>There is no meeting in progress."));
            case "sabotage" -> {
                SabotageType type = args.length > 1 ? SabotageType.parse(args[1]) : null;
                if (type == null) {
                    sender.sendMessage(Text.prefixed("<red>Usage: /" + label + " sabotage <" + String.join("|", SabotageType.commands()) + ">"));
                } else {
                    plugin.sabotage().test(sender, type);
                }
            }
            case "seed" -> seed(sender, args, label);
            case "seedtype" -> seedType(sender, args, label);
            case "trades" -> trades(sender, args, label);
            case "course" -> plugin.courses().command(sender, args, label);
            case "gameroom" -> plugin.room().command(sender, args, label);
            case "stats" -> plugin.tasks().stats().report(sender);
            case "sites" -> plugin.tasks().sites().report(sender);
            case "parkour" -> plugin.tasks().sites().parkour().report(sender);
            case "schematics" -> plugin.tasks().sites().reportSchematics(sender);
            case "bounty" -> plugin.tasks().bounties().callOutNow(sender);
            case "reload" -> {
                if (game.isActive()) {
                    sender.sendMessage(Text.prefixed("<red>Stop the match before reloading the config."));
                } else {
                    plugin.reload();
                    sender.sendMessage(Text.prefixed("<green>Configuration reloaded."));
                }
            }
            case "inverted" -> inverted(sender, args, label);
            case "settings" -> plugin.settingsMenu().open(sender);
            case "defaults" -> defaults(sender, args, label);
            case "tips" -> {
                plugin.tips().forgetAll();
                sender.sendMessage(Text.prefixed("<green>Everyone online will be shown the tips for new players again."));
            }
            case "set", "unset" -> location(sender, sub.equals("set"), args, label);
            default -> help(sender, label);
        }
        return true;
    }

    private void inverted(CommandSender sender, String[] args, String label) {
        if (args.length < 2 || args[1].equalsIgnoreCase("status")) {
            if (!com.eldor.speedrunimpostor.world.InvertedWorlds.supportedVersion()) {
                sender.sendMessage(Text.prefixed("<red>Inverted World Mode: unavailable (requires Minecraft 26.3; server is " + Bukkit.getMinecraftVersion() + ")."));
                return;
            }
            sender.sendMessage(Text.prefixed("Inverted World Mode: " + (plugin.getConfig().getBoolean("world.inverted-world-mode") ? "<green>ON" : "<red>OFF") + " <gray>(next fresh match)"));
            if (com.eldor.speedrunimpostor.world.InvertedWorlds.enabled(plugin)) {
                if (!com.eldor.speedrunimpostor.world.InvertedWorlds.available()) {
                    sender.sendMessage(Text.prefixed("<yellow>The inverted datapack is not loaded. Restart the server once."));
                }
                sender.sendMessage(Text.prefixed("<gray>Plugin-added starting structures, Nether structures and landscaping are automatically off for this inverted match. Saved normal settings are unchanged."));
            }
            return;
        }
        if (args.length != 2 || !(args[1].equalsIgnoreCase("on") || args[1].equalsIgnoreCase("off"))) {
            sender.sendMessage(Text.prefixed("<red>Usage: /" + label + " inverted <on|off|status>")); return;
        }
        if (plugin.game().isActive() || plugin.game().starting() || plugin.worlds().preparing()) {
            sender.sendMessage(Text.prefixed("<red>Stop the match first to change Inverted World Mode.")); return;
        }
        boolean on = args[1].equalsIgnoreCase("on");
        if (on && !plugin.settings().freshWorld) {
            sender.sendMessage(Text.prefixed("<red>Enable fresh match worlds in World settings first.")); return;
        }
        if (on && !com.eldor.speedrunimpostor.world.InvertedWorlds.supportedVersion()) {
            sender.sendMessage(Text.prefixed("<red>Inverted World Mode requires Minecraft 26.3.")); return;
        }
        try {
            plugin.settingsMenu().store(com.eldor.speedrunimpostor.gui.SettingsMenu.Source.CONFIG, "world.inverted-world-mode", on);
            plugin.reload();
            if (on && !com.eldor.speedrunimpostor.world.InvertedWorlds.available()) {
                sender.sendMessage(Text.prefixed("<yellow>Inverted World Mode saved. Restart the server once to load its datapack before starting a match."));
                return;
            }
            sender.sendMessage(Text.prefixed("<green>Inverted World Mode " + (on ? "enabled" : "disabled") + ". Applies to the next fresh match."
                    + (on ? " Plugin-added structures and extra lava pools are automatically off." : " Normal world-generation settings apply again.")));
        } catch (java.io.IOException e) {
            sender.sendMessage(Text.prefixed("<red>Could not save Inverted World Mode. See console."));
            plugin.getLogger().warning(e.toString());
        }
    }

    /** What the next match starts next to, whatever the list in the settings says. */
    private void seedType(CommandSender sender, String[] args, String label) {
        if (com.eldor.speedrunimpostor.world.InvertedWorlds.enabled(plugin)) {
            sender.sendMessage(Text.prefixed("<yellow>Starting seed types are disabled during Inverted World Mode. Turn the mode off to choose a normal seed type."));
            return;
        }
        com.eldor.speedrunimpostor.world.CustomGen gen = plugin.customGen();
        String types = String.join(", ", com.eldor.speedrunimpostor.world.SeedType.ids());
        if (args.length < 2) {
            List<String> listed = new ArrayList<>();
            plugin.settings().seedTypes.forEach(type -> listed.add(type.id));
            sender.sendMessage(Text.prefixed("<yellow>Seed types in the settings: <white><list></white>. <gray>The next match gets <white><next></white>.",
                    "list", listed.isEmpty() ? "none" : String.join(", ", listed), "next", gen.forced() != null ? gen.forced().id : "one of them, at random"));
            sender.sendMessage(Text.mm("<gray>/" + label + " seedtype <" + types.replace(", ", "|") + "|random> picks it for the next match."));
            return;
        }
        if (args[1].equalsIgnoreCase("random")) {
            gen.forceNext(null);
            sender.sendMessage(Text.prefixed("<green>The next match gets a seed type from the settings, at random."));
            return;
        }
        com.eldor.speedrunimpostor.world.SeedType type = com.eldor.speedrunimpostor.world.SeedType.byId(args[1]);
        if (type == null) {
            sender.sendMessage(Text.prefixed("<red>No such seed type. <gray>They are: <white><types></white>.", "types", types));
            return;
        }
        gen.forceNext(type);
        sender.sendMessage(Text.prefixed("<green>The next match starts next to a <white><type></white>.", "type", type.display.toLowerCase(Locale.ROOT)));
        if (!plugin.settings().customGen || !plugin.settings().freshWorld) {
            sender.sendMessage(Text.mm("<yellow>That needs <white>world.custom-generation.enabled</white> and <white>world.fresh-each-match</white>, and one of them is off."));
        }
    }

    private void status(CommandSender sender) {
        GameManager game = plugin.game();
        if (!game.isActive()) {
            sender.sendMessage(Text.prefixed("<gray>No match in progress. Last result: <white><result>", "result", game.lastResult()));
            return;
        }
        // Someone still playing gets the count their own screen shows, not the kills nobody has found.
        int dead = sender instanceof Player player && game.isLiving(player.getUniqueId()) ? game.publicDeadCount()
                : (int) game.participants().stream().filter(pd -> !pd.alive).count();
        int[] meter = plugin.tasks().meter();
        sender.sendMessage(Text.prefixed("<yellow>State: <white><state></white>  Time left: <white><time></white>  Alive: <white><alive></white>  Eliminated: <white><dead></white>",
                "state", game.state().name(), "time", Text.time(game.remaining()),
                "alive", String.valueOf(game.participants().size() - dead), "dead", String.valueOf(dead)));
        sender.sendMessage(Text.mm("<gray>Crew tasks: <white><done>/<total></white>  Meetings left: <white><meetings></white>  Sabotages used: <white><sab></white><test>",
                "done", String.valueOf(meter[0]), "total", String.valueOf(meter[1]),
                "meetings", String.valueOf(plugin.settings().meetingsPerPlayer > 0
                        ? game.living().stream().mapToInt(pd -> pd.meetingsLeft).sum() : game.emergencyLeft()),
                "sab", String.valueOf(plugin.sabotage().count()), "test", game.testMode() ? "  (test mode)" : ""));
        sender.sendMessage(Text.mm("<dark_gray>Roles are hidden here. /impostor reveal shows them to you privately."));
    }

    private void trades(CommandSender sender, String[] args, String label) {
        BarterManager barter = plugin.barter();
        String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
        int rolls = 0;
        if (action.equals("reset")) {
            barter.restoreDefaults();
            sender.sendMessage(Text.prefixed("<green>Piglin trades are back to the table that ships with the plugin (Java 1.16.1 odds)."));
        } else if (!action.isEmpty()) {
            try {
                rolls = Math.clamp(Integer.parseInt(action), 1, 1_000_000);
            } catch (NumberFormatException e) {
                sender.sendMessage(Text.prefixed("<red>Usage: /" + label + " trades [number of trades to try out|reset]"));
                return;
            }
        }
        if (!barter.active()) {
            sender.sendMessage(Text.prefixed("<gray>Piglins use the game's own trades: <white>piglin-trades.enabled</white> is off or the table is empty."));
            return;
        }
        sender.sendMessage(Text.prefixed("<yellow>Piglin trades <gray>(<when>; pearl guarantee: <guarantee>)",
                "when", barter.matchOnly() ? "during a match" : "always",
                "guarantee", barter.pearlGuarantee() > 0 ? "every " + barter.pearlGuarantee() + " trades at most" : "off"));
        for (BarterManager.Line line : barter.lines(rolls)) {
            String tried = rolls == 0 ? "" : String.format(Locale.ROOT, "  (%d of %d tried, %.2f%%)", line.hits(), rolls, 100.0 * line.hits() / rolls);
            sender.sendMessage(Text.mm("<white><chance>%</white> <gray><item><dark_gray><tried>",
                    "chance", String.format(Locale.ROOT, "%5.2f", line.chance()), "item", line.label(), "tried", tried));
        }
    }

    private void seed(CommandSender sender, String[] args, String label) {
        List<String> seeds = new ArrayList<>(plugin.settings().seeds);
        String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "info";
        String value = args.length > 2 ? String.join(" ", java.util.Arrays.copyOfRange(args, 2, args.length)).trim() : "";
        switch (action) {
            case "info", "list" -> {
                if (!plugin.settings().freshWorld) {
                    sender.sendMessage(Text.prefixed("<gray>Matches are played in the server's own world "
                            + "(<white>world.fresh-each-match: false</white>), so seeds are not used."));
                }
                String current = plugin.worlds().currentSeed();
                sender.sendMessage(Text.prefixed("<yellow>Current match world: <white><current></white>  Next match: <white><next></white>",
                        "current", current.isEmpty() ? "none" : current, "next", plugin.worlds().upcomingSeed()));
                if (seeds.isEmpty()) {
                    sender.sendMessage(Text.mm("<gray>The seed list is empty, so every match gets a random seed. Add one with <white>/<label> seed add <seed>",
                            "label", label));
                } else {
                    sender.sendMessage(Text.mm("<gray>Seed list (<order>):", "order", plugin.settings().seedsRandomOrder ? "picked at random" : "played in order"));
                    for (int i = 0; i < seeds.size(); i++) {
                        boolean next = !plugin.settings().seedsRandomOrder && plugin.worlds().nextPosition() == i + 1;
                        sender.sendMessage(Text.mm("<gray> <n>. <white><seed></white><mark>", "n", String.valueOf(i + 1), "seed", seeds.get(i),
                                "mark", next ? "  <- next" : ""));
                    }
                }
            }
            case "add" -> {
                if (value.isEmpty()) {
                    sender.sendMessage(Text.prefixed("<red>Usage: /" + label + " seed add <seed>"));
                } else if (seeds.contains(value)) {
                    sender.sendMessage(Text.prefixed("<gray>That seed is already in the list."));
                } else {
                    seeds.add(value);
                    plugin.settings().saveSeeds(seeds);
                    sender.sendMessage(Text.prefixed("<green>Added seed <white><seed></white>. The list now has <n>.", "seed", value, "n", String.valueOf(seeds.size())));
                }
            }
            case "remove" -> {
                String target = value;
                try {
                    int position = Integer.parseInt(value.startsWith("#") ? value.substring(1) : "x");
                    if (position >= 1 && position <= seeds.size()) {
                        target = seeds.get(position - 1);
                    }
                } catch (NumberFormatException ignored) {
                    // not a position, so it is the seed itself
                }
                if (seeds.remove(target)) {
                    plugin.settings().saveSeeds(seeds);
                    sender.sendMessage(Text.prefixed("<green>Removed seed <white><seed></white>.", "seed", target));
                } else {
                    sender.sendMessage(Text.prefixed("<red>That seed is not in the list. Use the seed itself or its position, like <white>#2</white>."));
                }
            }
            case "next" -> {
                if (value.isEmpty()) {
                    sender.sendMessage(Text.prefixed("<red>Usage: /" + label + " seed next <seed>"));
                } else {
                    plugin.worlds().forceNext(value);
                    sender.sendMessage(Text.prefixed("<green>The next match will use seed <white><seed></white>, then the list carries on.", "seed", value));
                }
            }
            default -> sender.sendMessage(Text.prefixed("<red>Usage: /" + label + " seed [list | add <seed> | remove <seed|#n> | next <seed>]"));
        }
    }

    /** Deliberately separate from status, so an admin never leaks roles by accident. */
    private void reveal(CommandSender sender) {
        GameManager game = plugin.game();
        if (!game.isActive()) {
            sender.sendMessage(Text.prefixed("<gray>There is no match in progress."));
            return;
        }
        if (sender instanceof Player player && game.isLiving(player.getUniqueId())) {
            sender.sendMessage(Text.prefixed("<red>You are playing in this match, so the roles stay hidden from you."));
            return;
        }
        sender.sendMessage(Text.prefixed("<yellow>Roles (only you can see this):"));
        for (PlayerData pd : game.participants()) {
            sender.sendMessage(Text.mm("<gray> - <white><name></white>: " + (pd.isImpostor() ? "<red>" : "<aqua>") + "<role> <dark_gray><state>",
                    "name", pd.name, "role", pd.role.display() + (pd.special != null ? " (" + pd.special.display() + ")" : ""),
                    "state", pd.alive ? (pd.online() ? "" : "(offline)") : "(eliminated)"));
        }
    }

    private void location(CommandSender sender, boolean set, String[] args, String label) {
        if (args.length < 2 || !LOCATIONS.contains(args[1].toLowerCase(Locale.ROOT))) {
            sender.sendMessage(Text.prefixed("<red>Usage: /" + label + " " + (set ? "set" : "unset") + " <room|button|fallback>"));
            return;
        }
        if (plugin.game().isActive()) {
            sender.sendMessage(Text.prefixed("<red>Stop the match before changing locations."));
            return;
        }
        String key = args[1].toLowerCase(Locale.ROOT);
        if (!set) {
            plugin.settings().saveLocation(key, null);
            sender.sendMessage(Text.prefixed("<green>Cleared the <key> location; the default will be used.", "key", key));
            return;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Text.prefixed("<red>Stand at the spot in-game and run this as a player."));
            return;
        }
        plugin.settings().saveLocation(key, player.getLocation());
        sender.sendMessage(Text.prefixed("<green>Saved your position as the <key> location.", "key", key));
    }

    /** Who has been the impostor how often, which is what the next pick goes by. */
    private void picks(CommandSender sender, String[] args, String label) {
        com.eldor.speedrunimpostor.game.ImpostorPicker picker = plugin.game().picker();
        if (args.length > 1 && args[1].equalsIgnoreCase("reset")) {
            picker.reset();
            sender.sendMessage(Text.prefixed("<green>The impostor tally is cleared. Everyone is equally likely again."));
            return;
        }
        if (plugin.game().isActive()) {
            sender.sendMessage(Text.prefixed("<gray>The tally would give this match's impostor away. Look again when the match is over."));
            return;
        }
        if (picker.matches() == 0) {
            sender.sendMessage(Text.prefixed("<gray>No match has been counted since the server started."));
            return;
        }
        sender.sendMessage(Text.prefixed("<yellow>Times as impostor in <n> since the server started:",
                "n", picker.matches() == 1 ? "1 match" : picker.matches() + " matches"));
        for (com.eldor.speedrunimpostor.game.ImpostorPicker.Turns line : picker.tally()) {
            sender.sendMessage(Text.mm("<gray> <white><name></white>: <n>", "name", line.name(), "n", String.valueOf(line.count())));
        }
        sender.sendMessage(Text.mm("<dark_gray>Players with fewer turns are more likely next. /<label> picks reset clears this.", "label", label));
    }

    private void help(CommandSender sender, String label) {
        sender.sendMessage(Text.mm("<red><bold>Speedrun Impostor</bold> <gray>- admin commands"));
        String[][] lines = {
                {"start [force]", "start a match with everyone who is not in spectator mode or, with the game room on, with everyone in it (force ignores the minimum)"},
                {"stop", "end the current match with no winner"},
                {"reset", "stop any match, return everyone to the lobby in survival and delete the match world"},
                {"status", "match state without revealing roles"},
                {"assign <player> <role>", "pick the impostor for the next match, or change a role mid-match"},
                {"role <player> <role|none>", "give a special role: for the next match, or at once during one"},
                {"roles [<name|all> <on|off>]", "which special roles are switched on, and switch one"},
                {"picks [reset]", "how often each player has been the impostor, which the next pick goes by"},
                {"reveal", "privately list every role (not available to living players)"},
                {"skip", "skip the current meeting phase"},
                {"sabotage <name>", "test a sabotage right now, ignoring unlock times and cooldowns"},
                {"seed [list|add|remove|next]", "the world seeds matches are played on"},
                {"trades [number|reset]", "what piglins give and how often; a number tries that many trades out"},
                {"set|unset <room|button|fallback>", "meeting room, emergency button and safe fallback locations"},
                {"stats", "every player's numbers for the match in progress, a line for each stat"},
                {"sites", "where the sites of the match in progress are"},
                {"parkour", "the schematics for the Parkour House, and which can be used"},
                {"schematics", "the schematics for every kind of site, and which can be used"},
                {"bounty", "call out an open bounty now"},
                {"course [<name> <start|end|checkpoint|spawn|board|rename|top|reset|remove>]", "timed parkour courses in the lobby: stand on a pressure plate to make it a start or an end, on a spot to make it a checkpoint"},
                {"gameroom [box|region <name>|pos1|pos2|button|display|seat|lectern|preset <name>|on|off|clear]", "the part of the lobby that says who plays: whoever is in it when a match starts"},
                {"inverted <on|off|status>", "choose inverted world generation for the next match"},
                {"settings", "change the settings in a menu (admins only)"},
                {"reload", "reload config.yml"},
                {"defaults <config|tasks|all> [section ...]", "put the settings back as they ship; the old file is kept in backups"},
        };
        for (String[] line : lines) {
            sender.sendMessage(Text.mm("<yellow>/<label> <usage> <dark_gray>- <gray><text>", "label", label, "usage", line[0], "text", line[1]));
        }
    }

    /**
     * /impostor defaults config [section ...] | tasks | all. Without anything it says what each
     * would do, so nobody resets a file by trying the command out.
     */
    private void defaults(CommandSender sender, String[] args, String label) {
        com.eldor.speedrunimpostor.Defaults defaults = plugin.defaults();
        String what = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
        if (!List.of("config", "tasks", "all").contains(what)) {
            List<String> kept = new ArrayList<>();
            List<String> reset = new ArrayList<>();
            for (String section : defaults.sections()) {
                (defaults.keptByDefault(section) ? kept : reset).add(section);
            }
            sender.sendMessage(Text.prefixed("<yellow>Puts the settings back as this version ships them. <gray>The old file is copied to <white>plugins/SpeedrunImpostor/backups</white> first."));
            sender.sendMessage(Text.mm("<yellow>/<label> defaults config <dark_gray>- <gray>the rules of the game: <white><reset></white>. "
                    + "Kept: <white><kept></white>, the meeting room, button and fallback spot, and the list of seeds.",
                    "label", label, "reset", String.join(", ", reset), "kept", String.join(", ", kept)));
            sender.sendMessage(Text.mm("<yellow>/<label> defaults config <section> ... <dark_gray>- <gray>only those sections, e.g. <white>roles sabotage</white>.", "label", label));
            sender.sendMessage(Text.mm("<yellow>/<label> defaults tasks <dark_gray>- <gray>tasks.yml: the task list, the crew meter and the rewards.", "label", label));
            sender.sendMessage(Text.mm("<yellow>/<label> defaults all <dark_gray>- <gray>both.", "label", label));
            sender.sendMessage(Text.mm("<gray>Courses, sounds, sites, parkour houses and worlds are files of their own: nothing here touches them."));
            return;
        }
        if (plugin.game().isActive()) {
            sender.sendMessage(Text.prefixed("<red>Stop the match before resetting the settings."));
            return;
        }
        java.util.Set<String> only = new java.util.LinkedHashSet<>();
        if (what.equals("config")) {
            List<String> known = defaults.sections();
            for (int i = 2; i < args.length; i++) {
                String section = args[i].toLowerCase(Locale.ROOT);
                if (!known.contains(section)) {
                    sender.sendMessage(Text.prefixed("<red>config.yml has no section <white><name></white>. <gray>It has: <all>.",
                            "name", args[i], "all", String.join(", ", known)));
                    return;
                }
                only.add(section);
            }
        }
        try {
            if (!what.equals("tasks")) {
                com.eldor.speedrunimpostor.Defaults.Result done = defaults.config(only);
                sender.sendMessage(Text.prefixed("<green>config.yml: <white><what></white> back to the defaults.<kept>",
                        "what", only.isEmpty() ? "the rules of the game are" : String.join(", ", only) + (only.size() == 1 ? " is" : " are"),
                        "kept", done.kept() == 0 ? "" : " " + done.kept() + (done.kept() == 1 ? " setting" : " settings") + " of yours kept."));
                if (done.unreadable()) {
                    sender.sendMessage(Text.prefixed("<yellow>The old config.yml could not be read, so nothing could be kept from it."));
                }
                if (done.backup() != null) {
                    sender.sendMessage(Text.mm("<gray>The old one is <white>backups/<file></white>. To undo: stop the server and copy it back over config.yml.",
                            "file", done.backup().getName()));
                }
            }
            if (!what.equals("config")) {
                com.eldor.speedrunimpostor.Defaults.Result done = defaults.tasks();
                sender.sendMessage(Text.prefixed("<green>tasks.yml is back to the defaults."));
                if (done.backup() != null) {
                    sender.sendMessage(Text.mm("<gray>The old one is <white>backups/<file></white>.", "file", done.backup().getName()));
                }
            }
        } catch (java.io.IOException e) {
            sender.sendMessage(Text.prefixed("<red>That did not work: <white><why></white>. <gray>Nothing else was changed.", "why", String.valueOf(e.getMessage())));
            plugin.getLogger().warning("/impostor defaults: " + e);
        }
        plugin.reload();
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> options = new ArrayList<>();
        if (args.length == 1) {
            options.addAll(SUBCOMMANDS);
        } else if (args.length == 2) {
            switch (args[0].toLowerCase(Locale.ROOT)) {
                case "start" -> options.add("force");
                case "inverted" -> options.addAll(List.of("on", "off", "status"));
                case "defaults" -> options.addAll(List.of("config", "tasks", "all"));
                case "set", "unset" -> options.addAll(LOCATIONS);
                case "sabotage" -> options.addAll(SabotageType.commands());
                case "seed" -> options.addAll(List.of("list", "add", "remove", "next"));
                case "seedtype" -> {
                    options.addAll(com.eldor.speedrunimpostor.world.SeedType.ids());
                    options.add("random");
                }
                case "trades" -> options.addAll(List.of("reset", "10000"));
                case "course" -> {
                    options.add("list");
                    options.addAll(plugin.courses().names());
                }
                case "picks" -> options.add("reset");
                case "gameroom" -> options.addAll(com.eldor.speedrunimpostor.world.GameRoom.ACTIONS);
                case "assign", "role" -> Bukkit.getOnlinePlayers().forEach(player -> options.add(player.getName()));
                case "roles" -> {
                    options.add("all");
                    options.addAll(com.eldor.speedrunimpostor.game.SpecialRole.ids());
                }
                default -> {
                }
            }
        } else if (args.length == 3 && args[0].equalsIgnoreCase("gameroom") && args[1].equalsIgnoreCase("region")) {
            options.addAll(plugin.room().regionNames(sender));
        } else if (args.length == 3 && args[0].equalsIgnoreCase("gameroom") && args[1].equalsIgnoreCase("clear")) {
            options.addAll(List.of("room", "button", "display", "seats", "lectern"));
        } else if (args.length == 3 && args[0].equalsIgnoreCase("gameroom") && args[1].equalsIgnoreCase("preset")) {
            options.addAll(plugin.room().presetNames());
        } else if (args.length == 3 && args[0].equalsIgnoreCase("course")) {
            options.addAll(List.of("start", "end", "checkpoint", "spawn", "board", "rename", "top", "reset", "remove"));
        } else if (args.length == 4 && args[0].equalsIgnoreCase("course") && args[2].toLowerCase(Locale.ROOT).startsWith("checkpoint")) {
            options.addAll(List.of("list", "clear"));
        } else if (args.length == 4 && args[0].equalsIgnoreCase("course") && args[2].equalsIgnoreCase("spawn")) {
            options.add("clear");
        } else if (args.length == 3 && args[0].equalsIgnoreCase("assign")) {
            options.add("impostor");
            options.add("crewmate");
        } else if (args.length == 3 && args[0].equalsIgnoreCase("role")) {
            options.addAll(com.eldor.speedrunimpostor.game.SpecialRole.ids());
            options.add("none");
        } else if (args.length == 3 && args[0].equalsIgnoreCase("roles")) {
            options.add("on");
            options.add("off");
        }
        String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
        options.removeIf(option -> !option.toLowerCase(Locale.ROOT).startsWith(prefix));
        return options;
    }
}
