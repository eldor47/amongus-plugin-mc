package com.eldor.speedrunimpostor.game;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Hints for players who are new to the game. Each is a line near the top of the screen, shown
 * the first time the thing it is about comes up, and never again to that player: what they
 * have seen is kept with them, across matches and restarts (hud.tips turns them all off).
 *
 * <p>They take the place of the wall of text at the start of a match. Nobody reads how to
 * report a body while the role card is on their screen; standing over one is when to say it.
 */
public final class Tips {

    public enum Tip {
        TABLET("Right-click your tablet to see your tasks."),
        BODY("A body! Right-click it to report it."),
        KILL("Your kill is ready: sneak + F beside a crewmate."),
        SHOOT("Your shot is ready: sneak + F beside a player."),
        ABILITY("Your role has a button on your tablet."),
        MEETING("Suspect someone? Your tablet can call a meeting.");

        private final String text;

        Tip(String text) {
            this.text = text;
        }
    }

    /** Not before this many seconds of a match: the role cards are on the screen until then. */
    private static final int FIRST_AT = 14;
    /** At least this many seconds between two tips to the same player. */
    private static final int GAP = 25;
    private static final int SHOWN_SECONDS = 9;
    /** How close to a body a crewmate is told that it can be reported. */
    private static final double BODY_RANGE = 6.0;

    private final SpeedrunImpostorPlugin plugin;
    private final NamespacedKey key;
    /** The match second of each player's last tip. */
    private final Map<UUID, Integer> lastAt = new HashMap<>();

    public Tips(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "tips_seen");
    }

    void reset() {
        lastAt.clear();
    }

    private Set<String> seen(Player player) {
        String stored = player.getPersistentDataContainer().get(key, PersistentDataType.STRING);
        return stored == null || stored.isEmpty() ? new HashSet<>() : new HashSet<>(Arrays.asList(stored.split(",")));
    }

    /** The player has done it by themselves, or has been told: the tip is not needed any more. */
    public void done(Player player, Tip tip) {
        Set<String> seen = seen(player);
        if (seen.add(tip.name())) {
            player.getPersistentDataContainer().set(key, PersistentDataType.STRING, String.join(",", seen));
        }
    }

    /** Lets an admin show a player (or themselves) every tip again. */
    public void forget(Player player) {
        player.getPersistentDataContainer().remove(key);
        lastAt.remove(player.getUniqueId());
    }

    /** Shows the tip if this player has never had it and has not just been shown another. */
    public void show(Player player, Tip tip) {
        GameManager game = plugin.game();
        if (!plugin.settings().tips || !game.isRunning() || game.elapsed() < FIRST_AT) {
            return;
        }
        Integer last = lastAt.get(player.getUniqueId());
        if ((last != null && game.elapsed() - last < GAP) || seen(player).contains(tip.name())) {
            return;
        }
        done(player, tip);
        lastAt.put(player.getUniqueId(), game.elapsed());
        plugin.hud().notice(player, Text.mm("<green>Tip: <white>" + tip.text), SHOWN_SECONDS);
        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.35f, 1.5f);
    }

    /** Called once per match second: the tips that wait for a moment and not for an event. */
    void tick() {
        GameManager game = plugin.game();
        if (!plugin.settings().tips || game.elapsed() < FIRST_AT) {
            return;
        }
        for (PlayerData pd : game.living()) {
            Player player = pd.player();
            if (player == null || player.isDead()) {
                continue;
            }
            Integer last = lastAt.get(player.getUniqueId());
            boolean justTold = last != null && game.elapsed() - last < GAP;
            if (justTold && !plugin.bodies().anyNear(player, BODY_RANGE)) {
                continue;
            }
            Set<String> seen = seen(player);
            if (justTold) {
                // A body is news whatever was said a moment ago.
                if (!pd.isImpostor() && !seen.contains(Tip.BODY.name())) {
                    lastAt.remove(player.getUniqueId());
                    show(player, Tip.BODY);
                }
                continue;
            }
            boolean killer = plugin.settings().killHotkey && plugin.kills().isKiller(player) && game.elapsed() >= pd.killReadyAt
                    && game.elapsed() >= plugin.settings().killGrace;
            if (!pd.isImpostor() && !seen.contains(Tip.BODY.name()) && plugin.bodies().anyNear(player, BODY_RANGE)) {
                // Before anything else: this one cannot wait for its turn.
                show(player, Tip.BODY);
            } else if (plugin.settings().tabletEnabled && !seen.contains(Tip.TABLET.name())) {
                show(player, Tip.TABLET);
            } else if (killer && pd.isImpostor() && !seen.contains(Tip.KILL.name())) {
                show(player, Tip.KILL);
            } else if (killer && !pd.isImpostor() && !seen.contains(Tip.SHOOT.name())) {
                show(player, Tip.SHOOT);
            } else if (plugin.settings().tabletEnabled && game.elapsed() >= 45 && !seen.contains(Tip.ABILITY.name())
                    && plugin.roles().button(player) != null) {
                show(player, Tip.ABILITY);
            } else if (plugin.settings().tabletEnabled && game.elapsed() >= 240 && !seen.contains(Tip.MEETING.name())
                    && plugin.meetings().callableAnywhere()) {
                show(player, Tip.MEETING);
            }
        }
    }

    /** For the commands: every online player sees every tip again. */
    public void forgetAll() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            forget(player);
        }
    }
}
