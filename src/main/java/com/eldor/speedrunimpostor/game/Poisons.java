package com.eldor.speedrunimpostor.game;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.game.GameManager.Cause;
import com.eldor.speedrunimpostor.hud.Sfx;
import com.eldor.speedrunimpostor.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The Poisoner's kills. A crewmate the Poisoner touches falls some seconds later, wherever they
 * are then; for the last few seconds they hear their heart, and are told they are poisoned, but
 * never by whom. A meeting that opens first does not save them: they fall in their seat a moment
 * after it opens, and their body lies there until it ends.
 */
public final class Poisons {

    /** How long after a meeting opens the poisoned fall, so that everyone is seated and sees it. */
    private static final long COLLAPSE_TICKS = 50L;

    private static final class Dose {
        final UUID poisoner;
        final String poisonerName;
        final int fallsAt;
        boolean warned;

        Dose(UUID poisoner, String poisonerName, int fallsAt) {
            this.poisoner = poisoner;
            this.poisonerName = poisonerName;
            this.fallsAt = fallsAt;
        }
    }

    private final SpeedrunImpostorPlugin plugin;
    /** The poisoned, by player, in the order they were poisoned. */
    private final Map<UUID, Dose> doses = new LinkedHashMap<>();
    /** Bodies of the poisoned who fell at a meeting: taken away when it ends. */
    private boolean bodiesInRoom;

    Poisons(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean isPoisoned(UUID player) {
        return doses.containsKey(player);
    }

    /** The touch: the kill has been decided and the cooldown set by the kill manager. */
    void poison(Player poisoner, PlayerData pd, Player target) {
        GameManager game = plugin.game();
        PlayerData victim = game.get(target);
        int delay = plugin.settings().poisonDelay;
        doses.put(victim.id, new Dose(pd.id, pd.name, game.elapsed() + delay));
        game.markBloodshed();
        plugin.kills().answered(poisoner);
        poisoner.sendActionBar(Text.mm("<dark_green>You poisoned <name>. <gray>They fall in <delay>. Next kill in <time>.",
                "name", victim.name, "delay", Text.time(delay), "time", Text.time(Math.max(0, pd.killReadyAt - game.elapsed()))));
        poisoner.sendMessage(Text.prefixed("<dark_green>You poisoned <name>. <gray>They fall in <white><delay></white>, wherever they are then.",
                "name", victim.name, "delay", Text.time(delay)));
        poisoner.playSound(poisoner.getLocation(), Sound.ENTITY_SPIDER_HURT, SoundCategory.PLAYERS, 0.5f, 1.4f);
        if (plugin.settings().killLogAttempts) {
            plugin.getLogger().info("Poison by " + pd.name + ": " + victim.name + " falls in " + delay + "s");
        }
        if (delay <= 0) {
            tick();
        }
    }

    /** Once a second while the match runs: the heartbeat, and those whose time has come. */
    void tick() {
        GameManager game = plugin.game();
        int warning = plugin.settings().poisonWarning;
        for (Map.Entry<UUID, Dose> entry : new ArrayList<>(doses.entrySet())) {
            PlayerData victim = game.get(entry.getKey());
            Dose dose = entry.getValue();
            if (victim == null || !victim.alive || victim.isImpostor()) {
                // Out some other way, or turned Traitor: the poison has nothing left to do.
                doses.remove(entry.getKey());
                continue;
            }
            Player player = victim.player();
            // Offline, on the death screen or waiting to respawn: they fall when they are back.
            boolean standing = player != null && !player.isDead() && player.getGameMode() != GameMode.SPECTATOR;
            int left = dose.fallsAt - game.elapsed();
            if (left <= 0) {
                if (standing) {
                    doses.remove(entry.getKey());
                    fall(victim, player, dose, player.getLocation(), false);
                    if (!game.isRunning()) {
                        return;
                    }
                }
                continue;
            }
            if (left <= warning && standing) {
                if (!dose.warned) {
                    dose.warned = true;
                    player.sendMessage(Text.prefixed("<dark_green>You have been poisoned. <gray>You fall in <white><time></white>. "
                            + "Who touched you lately?", "time", Text.time(left)));
                }
                player.sendActionBar(Text.mm("<dark_green>Poisoned. <white><time>", "time", Text.time(left)));
                player.playSound(player.getLocation(), Sound.ENTITY_WARDEN_HEARTBEAT, SoundCategory.MASTER, 1f, left <= 3 ? 1.3f : 1f);
            }
        }
    }

    /** A meeting has opened and everyone is seated: the poisoned fall where they sit. */
    void meetingStarted() {
        if (doses.isEmpty()) {
            return;
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            GameManager game = plugin.game();
            if (game.state() != GameState.MEETING) {
                return;
            }
            boolean any = false;
            for (Map.Entry<UUID, Dose> entry : new ArrayList<>(doses.entrySet())) {
                PlayerData victim = game.get(entry.getKey());
                if (victim == null || !victim.alive || victim.isImpostor()) {
                    doses.remove(entry.getKey());
                    continue;
                }
                Player player = victim.player();
                if (player == null) {
                    continue;
                }
                doses.remove(entry.getKey());
                plugin.meetings().forgetVoter(victim.id);
                // Their things fall where they stood before the meeting, not in the meeting room.
                Location where = victim.returnLocation != null ? victim.returnLocation : player.getLocation();
                fall(victim, player, entry.getValue(), where, true);
                any = true;
            }
            if (any) {
                bodiesInRoom = true;
                game.checkWin();
                plugin.hud().update();
            }
        }, COLLAPSE_TICKS);
    }

    /** The meeting is over: the bodies that fell in it go. */
    void meetingEnded() {
        if (bodiesInRoom) {
            bodiesInRoom = false;
            plugin.bodies().clearAll();
        }
    }

    private void fall(PlayerData victim, Player player, Dose dose, Location dropAt, boolean atMeeting) {
        GameManager game = plugin.game();
        PlayerData poisoner = game.get(dose.poisoner);
        if (poisoner != null) {
            poisoner.kills++;
        }
        player.closeInventory();
        plugin.bodies().spawn(player, player.getLocation());
        if (plugin.settings().killLogAttempts) {
            plugin.getLogger().info("Poison by " + dose.poisonerName + ": " + victim.name + " fell" + (atMeeting ? " at the meeting" : ""));
        }
        game.eliminate(victim, Cause.KILLED, dropAt);
        if (atMeeting) {
            // Everyone has just watched it happen.
            victim.deathPublic = true;
            game.broadcast(Text.prefixed("<dark_green><name> collapses in their seat. <gray>They were poisoned.", "name", victim.name));
            for (Player online : plugin.game().audience()) {
                online.playSound(online.getLocation(), Sound.ENTITY_PLAYER_HURT, SoundCategory.PLAYERS, 1f, 0.6f);
            }
        } else {
            Sfx.KILLED.play(plugin, player);
        }
        Player killer = poisoner == null ? null : poisoner.player();
        if (killer != null) {
            killer.sendMessage(Text.prefixed("<dark_green>Your poison took <name>" + (atMeeting ? " at the meeting." : "."), "name", victim.name));
        }
    }

    void forget(UUID player) {
        doses.remove(player);
    }

    void reset() {
        doses.clear();
        bodiesInRoom = false;
    }
}
