package com.eldor.speedrunimpostor.game;

import com.eldor.speedrunimpostor.game.TaskManager.PlayerTask;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Per-match state for one participant. */
public final class PlayerData {

    public final UUID id;
    public final String name;

    public volatile Role role = Role.CREWMATE;
    public volatile boolean alive = true;

    /** Kills made (impostor only). */
    public int kills;
    /** Match second at which the kill ability is next available. */
    public int killReadyAt;
    /** Emergency meetings this player may still call (when each player has their own). */
    public int meetingsLeft;

    public final List<PlayerTask> tasks = new ArrayList<>();
    /** Set once this player's death is public, so unfinished tasks stop counting toward the total. */
    public boolean tasksPruned;
    /** True once other players are allowed to know this player is dead. */
    public volatile boolean deathPublic;
    /** Cleared by a clue. */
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
