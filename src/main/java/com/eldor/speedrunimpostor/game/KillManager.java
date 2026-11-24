package com.eldor.speedrunimpostor.game;

import com.eldor.speedrunimpostor.Settings;
import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.hud.Sfx;
import com.eldor.speedrunimpostor.game.GameManager.Cause;
import com.eldor.speedrunimpostor.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** The impostor's proximity kill. Every check runs on the server. */
public final class KillManager {
    /** How long the line above the hotbar is left to an answer about a kill, in ticks. */
    private static final int ANSWER_TICKS = 60;

    private final SpeedrunImpostorPlugin plugin;
    /** Server tick of the last answer each impostor was given. */
    private final Map<UUID, Integer> answeredAt = new HashMap<>();
    private final Map<UUID, Integer> loggedAt = new HashMap<>();

    public KillManager(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
    }

    /** True if this player is a living impostor in the current match. */
    public boolean isKiller(Player player) {
        PlayerData pd = plugin.game().get(player);
        return pd != null && pd.alive && pd.isImpostor() && plugin.game().isActive();
    }

    /** True while the line above the hotbar should be left to what the player was just told. */
    public boolean justAnswered(Player player) {
        Integer at = answeredAt.get(player.getUniqueId());
        return at != null && Bukkit.getCurrentTick() - at < ANSWER_TICKS;
    }

    public void forget(Player player) {
        answeredAt.remove(player.getUniqueId());
        loggedAt.remove(player.getUniqueId());
    }

    public void attempt(Player player) {
        GameManager game = plugin.game();
        Settings settings = plugin.settings();
        PlayerData pd = game.get(player);
        if (pd == null || !pd.isImpostor() || !pd.alive || !game.isActive()) {
            player.sendMessage(Text.prefixed("<red>Only the impostor can do that."));
            return;
        }
        if (!game.isRunning()) {
            refuse(player, "<red>You cannot kill right now.", "not while the match is paused or in a meeting");
            return;
        }
        // The command can be typed from the death screen, and while waiting to respawn.
        if (player.isDead() || player.getGameMode() == GameMode.SPECTATOR) {
            refuse(player, "<red>You cannot kill until you are back on your feet.", "the impostor is dead or waiting to respawn");
            player.sendMessage(Text.prefixed("<red>You cannot kill until you are back on your feet."));
            return;
        }
        if (game.elapsed() < pd.killReadyAt) {
            String why = game.elapsed() < settings.killGrace ? "Kills unlock in " : "Kill on cooldown: ";
            String time = Text.time(pd.killReadyAt - game.elapsed());
            refuse(player, "<red>" + why + time, "on cooldown for " + time);
            return;
        }
        Player target = findTarget(player);
        if (target == null) {
            explain(player);
            return;
        }
        PlayerData victim = game.get(target);
        Location where = target.getLocation();

        pd.kills++;
        pd.killReadyAt = game.elapsed() + settings.killCooldown;
        plugin.bodies().spawn(target, where);
        answeredAt.put(player.getUniqueId(), Bukkit.getCurrentTick());
        player.sendActionBar(Text.mm("<red>You eliminated <name>. <gray>Next kill in <time>.", "name", victim.name,
                "time", Text.time(settings.killCooldown)));
        player.sendMessage(Text.prefixed("<red>You eliminated <name>.", "name", victim.name));
        Sfx.KILL.play(plugin, player);
        if (settings.killLogAttempts) {
            plugin.getLogger().info("Kill by " + player.getName() + ": " + victim.name);
        }
        game.eliminate(victim, Cause.KILLED, where);
        plugin.disguises().killed(player);
    }

    /** No target: says whether nobody is near enough, or somebody is but cannot be seen. */
    private void explain(Player impostor) {
        Settings settings = plugin.settings();
        Player nearest = null;
        double distance = Double.MAX_VALUE;
        for (PlayerData other : plugin.game().livingCrew()) {
            Player target = other.player();
            if (!targetable(impostor, target)) {
                continue;
            }
            double away = impostor.getLocation().distance(target.getLocation());
            if (away < distance) {
                distance = away;
                nearest = target;
            }
        }
        String range = settings.killRange == Math.floor(settings.killRange)
                ? String.valueOf((int) settings.killRange) : String.valueOf(settings.killRange);
        if (nearest == null) {
            refuse(impostor, "<red>No crewmate anywhere near.", "no crewmate in this dimension");
        } else if (distance <= settings.killRange) {
            refuse(impostor, "<red>A crewmate is within reach, but not in sight.",
                    nearest.getName() + " is " + String.format("%.1f", distance) + " blocks away but not in sight");
        } else {
            refuse(impostor, "<red>No crewmate within " + range + " blocks. <gray>The nearest is " + Math.round(distance) + " blocks away.",
                    "the nearest crewmate, " + nearest.getName() + ", is " + String.format("%.1f", distance) + " blocks away (range " + range + ")");
        }
    }

    /** Tells the impostor, and only them, that the key was taken and why nothing happened. */
    private void refuse(Player player, String message, String forConsole) {
        int now = Bukkit.getCurrentTick();
        answeredAt.put(player.getUniqueId(), now);
        player.sendActionBar(Text.mm(message));
        player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.5f, 0.6f);
        // Once a second at most: the key is often pressed again and again.
        Integer logged = loggedAt.get(player.getUniqueId());
        if (plugin.settings().killLogAttempts && (logged == null || now - logged >= 20)) {
            loggedAt.put(player.getUniqueId(), now);
            plugin.getLogger().info("Kill by " + player.getName() + " failed: " + forConsole);
        }
    }

    private boolean targetable(Player impostor, Player target) {
        return target != null && !target.isDead() && target.getWorld() == impostor.getWorld()
                && target.getGameMode() != GameMode.SPECTATOR;
    }

    /** The valid target closest to where the impostor is looking, or null. */
    private Player findTarget(Player impostor) {
        Settings settings = plugin.settings();
        Location eye = impostor.getEyeLocation();
        Vector direction = eye.getDirection();
        Player best = null;
        double bestDot = -2.0;
        for (PlayerData other : plugin.game().livingCrew()) {
            Player target = other.player();
            if (!targetable(impostor, target)) {
                continue;
            }
            if (impostor.getLocation().distance(target.getLocation()) > settings.killRange) {
                continue;
            }
            if (settings.killLineOfSight && !impostor.hasLineOfSight(target)) {
                continue;
            }
            Vector to = target.getLocation().add(0, 1, 0).toVector().subtract(eye.toVector());
            double dot = to.lengthSquared() < 1.0e-6 ? 1.0 : to.normalize().dot(direction);
            if (dot > bestDot) {
                bestDot = dot;
                best = target;
            }
        }
        return best;
    }

    /** Meetings give the crew a short head start before the impostor can strike again. */
    void applyPostMeetingCooldown() {
        int readyAt = plugin.game().elapsed() + plugin.settings().postMeetingKillCooldown;
        for (PlayerData pd : plugin.game().livingImpostors()) {
            pd.killReadyAt = Math.max(pd.killReadyAt, readyAt);
        }
    }
}
