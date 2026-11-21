package com.eldor.speedrunimpostor.game;

import com.eldor.speedrunimpostor.Settings;
import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.hud.Sfx;
import com.eldor.speedrunimpostor.game.GameManager.Cause;
import com.eldor.speedrunimpostor.util.Text;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/** The impostor's proximity kill. Every check runs on the server. */
public final class KillManager {

    private final SpeedrunImpostorPlugin plugin;

    public KillManager(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
    }

    /** True if this player is a living impostor in the current match. */
    public boolean isKiller(Player player) {
        PlayerData pd = plugin.game().get(player);
        return pd != null && pd.alive && pd.isImpostor() && plugin.game().isActive();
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
            player.sendActionBar(Text.mm("<red>You cannot kill right now."));
            return;
        }
        if (game.elapsed() < pd.killReadyAt) {
            String why = game.elapsed() < settings.killGrace ? "Kills unlock in " : "Kill on cooldown: ";
            player.sendActionBar(Text.mm("<red><why><time>", "why", why, "time", Text.time(pd.killReadyAt - game.elapsed())));
            return;
        }
        Player target = findTarget(player);
        if (target == null) {
            player.sendActionBar(Text.mm("<red>No crewmate in range" + (settings.killLineOfSight ? " and in sight." : ".")));
            return;
        }
        PlayerData victim = game.get(target);
        Location where = target.getLocation();

        pd.kills++;
        pd.killReadyAt = game.elapsed() + settings.killCooldown;
        plugin.bodies().spawn(target, where);
        player.sendActionBar(Text.mm("<red>You eliminated <name>. <gray>Next kill in <time>.", "name", victim.name,
                "time", Text.time(settings.killCooldown)));
        player.sendMessage(Text.prefixed("<red>You eliminated <name>.", "name", victim.name));
        Sfx.KILL.play(plugin, player);
        game.eliminate(victim, Cause.KILLED, where);
        plugin.disguises().killed(player);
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
            if (target == null || target.isDead() || target.getWorld() != impostor.getWorld()
                    || target.getGameMode() == org.bukkit.GameMode.SPECTATOR) {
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
