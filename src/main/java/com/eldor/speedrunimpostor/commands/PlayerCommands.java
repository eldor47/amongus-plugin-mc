package com.eldor.speedrunimpostor.commands;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.game.BodyManager.Body;
import com.eldor.speedrunimpostor.game.GameManager;
import com.eldor.speedrunimpostor.game.GameState;
import com.eldor.speedrunimpostor.game.MeetingManager;
import com.eldor.speedrunimpostor.game.PlayerData;
import com.eldor.speedrunimpostor.game.SabotageManager.SabotageType;
import com.eldor.speedrunimpostor.gui.IntelBook;
import com.eldor.speedrunimpostor.gui.TaskMenu;
import com.eldor.speedrunimpostor.util.Text;
import com.eldor.speedrunimpostor.util.Teleports;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.GameMode;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** /eliminate, /sabotage, /morph, /report, /meeting, /vote, /tasks, /intel, /role, /hud and /spectate. */
public final class PlayerCommands implements CommandExecutor, TabCompleter {

    private final SpeedrunImpostorPlugin plugin;

    public PlayerCommands(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Text.prefixed("<red>Only players can use this command."));
            return true;
        }
        GameManager game = plugin.game();
        switch (command.getName().toLowerCase(Locale.ROOT)) {
            case "eliminate" -> plugin.kills().attempt(player);
            case "roles" -> plugin.roles().tellMatch(player, true);
            case "ability" -> plugin.roles().ability(player, args);
            case "track" -> plugin.roles().track(player, args);
            case "morph" -> {
                if (args.length == 0) {
                    plugin.disguises().openMenu(player);
                } else {
                    plugin.disguises().morph(player, args[0]);
                }
            }
            case "sabotage" -> {
                if (args.length == 0) {
                    plugin.sabotage().openMenu(player);
                } else {
                    SabotageType type = SabotageType.parse(args[0]);
                    if (type == null) {
                        player.sendMessage(Text.prefixed("<red>Unknown sabotage. Options: " + String.join(", ", SabotageType.commands()) + "."));
                    } else {
                        plugin.sabotage().activate(player, type);
                    }
                }
            }
            case "report" -> {
                if (!game.isLiving(player.getUniqueId()) || !game.isRunning()) {
                    player.sendMessage(Text.prefixed("<red>You cannot report a body right now."));
                    return true;
                }
                Body body = plugin.bodies().nearest(player.getLocation(), plugin.settings().reportRange);
                if (body == null) {
                    player.sendMessage(Text.prefixed("<red>There is no body close enough to report."));
                } else {
                    plugin.meetings().report(player, body);
                }
            }
            case "meeting" -> plugin.meetings().callEmergency(player, true);
            case "vote" -> vote(player, args);
            case "ready" -> plugin.meetings().readyToVote(player);
            case "tasks" -> TaskMenu.open(plugin, player);
            case "eyecopy" -> eyeCopy(player);
            case "intel" -> IntelBook.open(plugin, player);
            case "stats" -> com.eldor.speedrunimpostor.gui.StatsMenu.open(plugin, player);
            case "sites" -> com.eldor.speedrunimpostor.gui.SitesMenu.open(plugin, player);
            case "seedvote" -> plugin.seedVote().command(player, args);
            case "parkour" -> plugin.tasks().sites().parkour().command(player, args);
            case "checkpoint" -> plugin.courses().back(player, args.length > 0 && args[0].equalsIgnoreCase("start"));
            case "spectate" -> spectate(player, args);
            case "lobby" -> plugin.room().leave(player);
            case "hud" -> player.sendMessage(Text.prefixed(plugin.hud().toggleSidebar(player)
                    ? "<gray>Detailed sidebar <green>on<gray>. Use <white>/hud<gray> again to hide it."
                    : "<gray>Detailed sidebar <red>off<gray>. Use <white>/hud<gray> to bring it back."));
            case "role" -> {
                PlayerData pd = game.get(player);
                if (pd == null || !game.isActive() || game.state() == GameState.STARTING) {
                    player.sendMessage(Text.prefixed("<gray>You do not have a role right now."));
                } else {
                    game.showRole(player, pd, false);
                }
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    /** Ninjabrain expects vanilla Overworld coordinates. Copy a measurement, never teleport. */
    private void eyeCopy(Player player) {
        if (!com.eldor.speedrunimpostor.world.InvertedWorlds.isInverted(player.getWorld())
                || player.getWorld().getEnvironment() != org.bukkit.World.Environment.NETHER) {
            player.sendMessage(Text.prefixed("<red>/eyecopy is for the stronghold realm in Inverted World Mode."));
            return;
        }
        var at = player.getLocation();
        float yaw = (at.getYaw() % 360 + 540) % 360 - 180;
        String measurement = String.format(Locale.ROOT, "/execute in minecraft:overworld run tp @s %.2f %.2f %.2f %.2f %.2f",
                at.getX(), at.getY(), at.getZ(), yaw, at.getPitch());
        player.sendMessage(Component.text("[Click to copy eye measurement]", NamedTextColor.AQUA)
                .clickEvent(ClickEvent.copyToClipboard(measurement))
                .hoverEvent(HoverEvent.showText(Component.text(measurement))));
    }

    /** Eliminated players and onlookers: jump to a living player, by name or from a clickable list. */
    private void spectate(Player player, String[] args) {
        GameManager game = plugin.game();
        if (!game.isActive() || player.getGameMode() != GameMode.SPECTATOR || game.isLiving(player.getUniqueId())) {
            player.sendMessage(Text.prefixed("<gray>Only eliminated players and spectators can do that, during a match."));
            return;
        }
        List<Player> living = new ArrayList<>(game.onlineLiving());
        living.sort(java.util.Comparator.comparing(Player::getName, String.CASE_INSENSITIVE_ORDER));
        if (args.length == 0) {
            if (living.isEmpty()) {
                player.sendMessage(Text.prefixed("<gray>There is nobody to watch right now."));
                return;
            }
            Component line = Text.prefixed("<gray>Click a name to jump to that player: ");
            for (Player target : living) {
                // Real names: a ghost is past being fooled by a disguise.
                String name = plugin.disguises().realName(target);
                line = line.append(Component.text("[" + name + "]", NamedTextColor.AQUA)
                        .clickEvent(ClickEvent.runCommand("/spectate " + name))
                        .hoverEvent(HoverEvent.showText(Component.text("Jump to " + name))))
                        .append(Component.space());
            }
            player.sendMessage(line);
            return;
        }
        for (Player target : living) {
            if (plugin.disguises().realName(target).equalsIgnoreCase(args[0])) {
                player.setSpectatorTarget(null);
                Teleports.go(plugin, player, target.getLocation());
                player.sendMessage(Text.prefixed("<gray>You are with <white><name></white>.", "name", plugin.disguises().realName(target)));
                return;
            }
        }
        player.sendMessage(Text.prefixed("<red>No living player named '<name>' is online.", "name", args[0]));
    }

    private void vote(Player player, String[] args) {
        if (args.length == 0) {
            plugin.meetings().openVoteMenu(player);
            return;
        }
        if (args[0].equalsIgnoreCase("skip")) {
            plugin.meetings().castVote(player, MeetingManager.SKIP);
            return;
        }
        for (PlayerData pd : plugin.game().participants()) {
            if (pd.name.equalsIgnoreCase(args[0])) {
                plugin.meetings().castVote(player, pd.id);
                return;
            }
        }
        player.sendMessage(Text.prefixed("<red>No player named '<name>' is in this match.", "name", args[0]));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> options = new ArrayList<>();
        if (args.length == 1) {
            String name = command.getName().toLowerCase(Locale.ROOT);
            if (name.equals("vote")) {
                options.add("skip");
                // Outside a meeting, list everyone so tab completion cannot reveal who is still alive.
                plugin.game().participants().stream().filter(pd -> pd.alive || !plugin.meetings().active())
                        .forEach(pd -> options.add(pd.name));
            } else if (name.equals("seedvote")) {
                options.addAll(List.of("yes", "no"));
            } else if (name.equals("parkour")) {
                options.add("leave");
            } else if (name.equals("checkpoint")) {
                options.add("start");
            } else if (name.equals("spectate")) {
                // Only for those already out of the match, so it tells the living nothing.
                if (sender instanceof Player viewer && viewer.getGameMode() == GameMode.SPECTATOR
                        && !plugin.game().isLiving(viewer.getUniqueId())) {
                    plugin.game().onlineLiving().forEach(target -> options.add(plugin.disguises().realName(target)));
                }
            } else if (name.equals("morph")) {
                // Only the impostor gets names here, and only names they can see on the tab list anyway.
                if (sender instanceof Player morpher && plugin.disguises().canMorph(morpher)) {
                    options.addAll(plugin.disguises().targetNames(morpher));
                }
            } else if (name.equals("track") || name.equals("ability")) {
                // Offered to everyone: the names are no secret, and so it does not show who the Tracker is.
                plugin.game().participants().stream().filter(pd -> pd.alive || !pd.deathPublic).forEach(pd -> options.add(pd.name));
            } else if (name.equals("sabotage")) {
                // Offered to everyone, so tab completion cannot be used to tell who the impostor is.
                options.addAll(SabotageType.commands());
            }
            String prefix = args[0].toLowerCase(Locale.ROOT);
            options.removeIf(option -> !option.toLowerCase(Locale.ROOT).startsWith(prefix));
        }
        return options;
    }
}
