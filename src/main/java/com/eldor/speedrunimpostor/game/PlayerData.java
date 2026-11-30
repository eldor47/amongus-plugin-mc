package com.eldor.speedrunimpostor.game;

import com.eldor.speedrunimpostor.game.TaskManager.PlayerTask;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Per-match state for one participant. */
public final class PlayerData {

    public final UUID id;
    public final String name;

    public volatile Role role = Role.CREWMATE;
    /** The special role on top of the side, or null. */
    public volatile SpecialRole special;
    /** Match second from which the role's own ability (a clean, a walk out of the body, a protection) is ready again. */
    public int abilityReadyAt;
    /** How often the role's ability has been used this match (the Engineer's fixes, the Seer's looks). */
    public int abilityUses;
    public volatile boolean alive = true;

    /** Kills made (impostor only). */
    public int kills;
    /** Match second at which the kill ability is next available. */
    public int killReadyAt;
    /** Emergency meetings this player may still call (when each player has their own). */
    public int meetingsLeft;

    /** The personal tasks the player is working on. A finished one makes way for a new one. */
    public final List<PlayerTask> tasks = new ArrayList<>();
    /** Personal tasks finished this match. */
    public int tasksDone;
    /** Ghost tasks finished this match, after being eliminated. Each counts for part of a task. */
    public int ghostTasksDone;
    /** True once the player has been told what ghost tasks are. */
    public boolean ghostTasksShown;
    /** Ids of the tasks this player has been dealt this match, so that a new task is a different one. */
    public final Set<String> taskHistory = new HashSet<>();
    /** Match second from which the player may swap a task again. */
    public int taskSwapReadyAt;
    /** Set once this player's death is public, so the tasks they did not get to stop counting toward the goal. */
    public boolean tasksPruned;
    /** True once other players are allowed to know this player is dead. */
    public volatile boolean deathPublic;
    /** Cleared by a clue. */
    /** Has been the sure one among three names (TaskManager.threeNames), so somebody else is next. */
    public boolean exonerated;

    /** Wall-clock millis of the disconnect, or -1 while online. */
    public long disconnectedAt = -1;
    /** Where the player stood before the current meeting. */
    public Location returnLocation;
    /** Eliminated while offline: become a ghost (and drop items) on rejoin. */
    public boolean pendingGhost;
    /** Wall-clock millis until which the player takes no damage. */
    public long protectedUntil;

    public PlayerData(Player player) {
        this.id = player.getUniqueId();
        this.name = player.getName();
    }

    public Player player() {
        return Bukkit.getPlayer(id);
    }

    public boolean online() {
        return player() != null;
    }

    public boolean isImpostor() {
        return role == Role.IMPOSTOR;
    }
}
