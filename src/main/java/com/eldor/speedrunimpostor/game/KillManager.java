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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The impostor's proximity kill, and the Sheriff's shot. Every check runs on the server. */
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

    /** True if this player has the kill key in the current match: a living impostor, or the Sheriff. */
    public boolean isKiller(Player player) {
        PlayerData pd = plugin.game().get(player);
        return pd != null && pd.alive && (pd.isImpostor() || pd.special == SpecialRole.SHERIFF) && plugin.game().isActive();
    }

    /** True while the line above the hotbar should be left to what the player was just told. */
    public boolean justAnswered(Player player) {
        Integer at = answeredAt.get(player.getUniqueId());
        return at != null && Bukkit.getCurrentTick() - at < ANSWER_TICKS;
    }

    /** The player has just been told something above the hotbar that should stay there a moment. */
    void answered(Player player) {
        answeredAt.put(player.getUniqueId(), Bukkit.getCurrentTick());
    }

    public void forget(Player player) {
        answeredAt.remove(player.getUniqueId());
        loggedAt.remove(player.getUniqueId());
    }

    public void attempt(Player player) {
        GameManager game = plugin.game();
        Settings settings = plugin.settings();
        PlayerData pd = game.get(player);
        boolean sheriff = pd != null && !pd.isImpostor() && pd.special == SpecialRole.SHERIFF;
        if (pd == null || !(pd.isImpostor() || sheriff) || !pd.alive || !game.isActive()) {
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
            String why = game.elapsed() < settings.killGrace ? (sheriff ? "You can shoot in " : "Kills unlock in ")
                    : (sheriff ? "Shot on cooldown: " : "Kill on cooldown: ");
            String time = Text.time(pd.killReadyAt - game.elapsed());
            refuse(player, "<red>" + why + time, "on cooldown for " + time);
            return;
        }
        // The Sheriff can aim at anyone. That is the risk.
        List<PlayerData> candidates = new ArrayList<>(sheriff ? game.living() : game.livingCrew());
        candidates.remove(pd);
        boolean poisoner = !sheriff && pd.special == SpecialRole.POISONER;
        if (poisoner) {
            // Somebody already poisoned is not worth the kill.
            candidates.removeIf(other -> plugin.roles().poisons().isPoisoned(other.id));
        }
        Player target = findTarget(player, candidates);
        if (target == null && poisoner) {
            // Said plainly, rather than "nobody in reach" with a crewmate standing right there.
            List<PlayerData> all = new ArrayList<>(game.livingCrew());
            all.remove(pd);
            Player done = findTarget(player, all);
            if (done != null) {
                refuse(player, "<dark_green>" + game.get(done).name + " is already poisoned.", game.get(done).name + " is already poisoned");
                return;
            }
        }
        if (target == null) {
            explain(player, candidates, sheriff ? "player" : "crewmate");
            return;
        }
        if (sheriff) {
            plugin.roles().sheriffShot(player, pd, target);
            return;
        }
        pd.killReadyAt = game.elapsed() + plugin.roles().killCooldown(pd);
        PlayerData victim = game.get(target);
        // A protected player lives, and the kill is spent all the same.
        if (plugin.roles().blocked(player, victim)) {
            answered(player);
            player.sendActionBar(Text.mm("<red><name> is protected. <gray>Your kill did nothing. Next in <time>.", "name", victim.name,
                    "time", Text.time(Math.max(0, pd.killReadyAt - game.elapsed()))));
            player.sendMessage(Text.prefixed("<red>Your kill on <name> was stopped by a Protector.", "name", victim.name));
            return;
        }
        if (poisoner) {
            plugin.roles().poisons().poison(player, pd, target);
            return;
        }
        strike(player, pd, target, "eliminated");
    }

    /**
     * A kill that has been decided: the body, the count, what the killer is told, and the victim's
     * elimination. The killer's cooldown has been set by whoever decided it.
     */
    void strike(Player killer, PlayerData pd, Player target, String how) {
        GameManager game = plugin.game();
        PlayerData victim = game.get(target);
        Location where = target.getLocation();
        pd.kills++;
        plugin.bodies().spawn(target, where);
        answered(killer);
        killer.sendActionBar(Text.mm("<red>You " + how + " <name>. <gray>Next kill in <time>.", "name", victim.name,
                "time", Text.time(Math.max(0, pd.killReadyAt - game.elapsed()))));
        killer.sendMessage(Text.prefixed("<red>You " + how + " <name>.", "name", victim.name));
        Sfx.KILL.play(plugin, killer);
        if (plugin.settings().killLogAttempts) {
            plugin.getLogger().info("Kill by " + plugin.disguises().realName(killer) + ": " + victim.name + (how.equals("eliminated") ? "" : " (" + how + ")"));
        }
        game.eliminate(victim, Cause.KILLED, where);
        plugin.disguises().killed(killer);
        plugin.roles().afterKill(killer);
    }

    /** No target: says whether nobody is near enough, or somebody is but cannot be seen. */
    private void explain(Player killer, List<PlayerData> candidates, String noun) {
        Settings settings = plugin.settings();
        Player nearest = null;
        double distance = Double.MAX_VALUE;
        for (PlayerData other : candidates) {
            Player target = other.player();
            if (!targetable(killer, target)) {
                continue;
            }
            double away = killer.getLocation().distance(target.getLocation());
            if (away < distance) {
                distance = away;
                nearest = target;
            }
        }
        String range = settings.killRange == Math.floor(settings.killRange)
                ? String.valueOf((int) settings.killRange) : String.valueOf(settings.killRange);
        if (nearest == null) {
            refuse(killer, "<red>No " + noun + " anywhere near.", "no " + noun + " in this dimension");
        } else if (distance <= settings.killRange) {
            refuse(killer, "<red>A " + noun + " is within reach, but not in sight.",
                    plugin.disguises().realName(nearest) + " is " + String.format("%.1f", distance) + " blocks away but not in sight");
        } else {
            refuse(killer, "<red>No " + noun + " within " + range + " blocks. <gray>The nearest is " + Math.round(distance) + " blocks away.",
                    "the nearest " + noun + ", " + plugin.disguises().realName(nearest) + ", is " + String.format("%.1f", distance) + " blocks away (range " + range + ")");
        }
    }

    /** Tells the killer, and only them, that the key was taken and why nothing happened. */
    private void refuse(Player player, String message, String forConsole) {
        int now = Bukkit.getCurrentTick();
        answeredAt.put(player.getUniqueId(), now);
        player.sendActionBar(Text.mm(message));
        player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.5f, 0.6f);
        // Once a second at most: the key is often pressed again and again.
        Integer logged = loggedAt.get(player.getUniqueId());
        if (plugin.settings().killLogAttempts && (logged == null || now - logged >= 20)) {
            loggedAt.put(player.getUniqueId(), now);
            plugin.getLogger().info("Kill by " + plugin.disguises().realName(player) + " failed: " + forConsole);
        }
    }

    private boolean targetable(Player killer, Player target) {
        return target != null && !target.isDead() && target.getWorld() == killer.getWorld()
                && target.getGameMode() != GameMode.SPECTATOR;
    }

    /** The valid target closest to where the killer is looking, or null. */
    private Player findTarget(Player killer, List<PlayerData> candidates) {
        Settings settings = plugin.settings();
        Location eye = killer.getEyeLocation();
        Vector direction = eye.getDirection();
        Player best = null;
        double bestDot = -2.0;
        for (PlayerData other : candidates) {
            Player target = other.player();
            if (!targetable(killer, target)) {
                continue;
            }
            if (killer.getLocation().distance(target.getLocation()) > settings.killRange) {
                continue;
            }
            if (settings.killLineOfSight && !killer.hasLineOfSight(target)) {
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
