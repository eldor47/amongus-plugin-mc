package com.eldor.speedrunimpostor.game;

import com.destroystokyo.paper.event.player.PlayerStartSpectatingEntityEvent;
import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.Settings;
import com.eldor.speedrunimpostor.game.TaskManager.TaskDef;
import com.eldor.speedrunimpostor.util.SafeLocations;
import com.eldor.speedrunimpostor.util.Text;
import com.eldor.speedrunimpostor.util.Teleports;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The checkpoint is where the run has got to: it moves each time the crew completes an objective
 * (enter the Nether, find the bastion...) and when the first player goes into the End. Players who
 * die respawn there, and the tablet can take them there. Also runs the short wait before a
 * respawn when deaths cost no items.
 */
public final class CheckpointManager implements Listener {

    /** A player who has died and is waiting to come back. */
    private static final class Wait {
        final Location target;
        /** What the place is called when it is the checkpoint, otherwise null. */
        final String place;
        int secondsLeft;

        Wait(Location target, String place, int secondsLeft) {
            this.target = target;
            this.place = place;
            this.secondsLeft = secondsLeft;
        }
    }

    private final SpeedrunImpostorPlugin plugin;
    /** Set on a waiting player, so a crash during the wait cannot leave them a spectator. */
    private final NamespacedKey waitingKey;

    private Location checkpoint;
    private String label = "";
    private boolean endReached;
    private boolean blindReached;
    /** Match second from which each player may use the tablet's checkpoint button again. */
    private final Map<UUID, Integer> teleportReadyAt = new HashMap<>();
    private final Map<UUID, Wait> waiting = new HashMap<>();
    private BukkitTask countdown;

    public CheckpointManager(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
        this.waitingKey = new NamespacedKey(plugin, "respawn_wait");
    }

    /** Forgets the checkpoint and lets anyone still waiting back in. Called when a match starts and ends. */
    public void reset() {
        releaseAll();
        checkpoint = null;
        label = "";
        endReached = false;
        blindReached = false;
        teleportReadyAt.clear();
    }

    public boolean hasCheckpoint() {
        return checkpoint != null;
    }

    /** What the checkpoint is called, e.g. "the bastion". */
    public String label() {
        return label;
    }

    // ------------------------------------------------------------------ moving the checkpoint

    /** A crew objective was completed where this player stands. */
    void objectiveCompleted(TaskDef def, PlayerData finder) {
        Player at = finder.player();
        if (at == null || endReached || !plugin.settings().checkpointsEnabled) {
            return;
        }
        String name = switch (def.id) {
            case "nether" -> "the Nether portal";
            case "fortress" -> "the fortress";
            case "bastion" -> "the bastion";
            case "stronghold" -> "the stronghold";
            default -> "\"" + def.name + "\"";
        };
        Location here = at.getLocation();
        Location safe = SafeLocations.resolveReturn(here);
        // The checkpoint of a structure is in the structure: where the finder stands, if the
        // safe spot for it turned out to be outside, in a cave beside or under it.
        if (safe != null && def.type == TaskManager.TaskType.FIND_STRUCTURE && !plugin.tasks().insideStructure(safe, def)) {
            safe = here;
        }
        set(safe != null ? safe : here, name);
    }

    private void set(Location where, String name) {
        Location safe = SafeLocations.resolveReturn(where);
        checkpoint = (safe != null ? safe : where).clone();
        label = name;
        String how = buttonShown() ? "Anyone who dies respawns there, and the tablet can take you there."
                : "Anyone who dies respawns there.";
        plugin.game().broadcast(Text.prefixed("<gold>Checkpoint: <white><name></white>. <gray><how>", "name", name, "how", how));
    }

    /**
     * Two checkpoints come from portals. The blind: the first living player to leave the Nether
     * once the fortress and the bastion are done moves it to where they come out. The End: the
     * first living player to step through an End portal moves it to that portal.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPortal(PlayerPortalEvent event) {
        if (endReached || !plugin.settings().checkpointsEnabled) {
            return;
        }
        GameManager game = plugin.game();
        Player player = event.getPlayer();
        Location to = event.getTo();
        if (!game.isRunning() || !game.isLiving(player.getUniqueId()) || to == null || to.getWorld() == null) {
            return;
        }
        World.Environment from = event.getFrom().getWorld().getEnvironment();
        World.Environment into = to.getWorld().getEnvironment();
        if (event.getCause() == TeleportCause.END_PORTAL && into == World.Environment.THE_END && from != World.Environment.THE_END) {
            // Beside the portal rather than in it: the frame and the floor around it are safe to stand on.
            Location beside = SafeLocations.findNear(event.getFrom(), 4, 2);
            set(beside != null ? beside : event.getFrom(), "the End portal");
            endReached = true;
        } else if (event.getCause() == TeleportCause.NETHER_PORTAL && from == World.Environment.NETHER
                && into == World.Environment.NORMAL && plugin.settings().blindCheckpoint && !blindReached
                && plugin.tasks().readyForBlind()) {
            blindReached = true;
            // Where they come out is only known once the game has found, or built, the portal there.
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!player.isOnline() || !plugin.game().isActive() || endReached
                        || player.getWorld().getEnvironment() != World.Environment.NORMAL) {
                    blindReached = false;
                    return;
                }
                Location beside = SafeLocations.findNear(player.getLocation(), 4, 2);
                set(beside != null ? beside : player.getLocation(), "the blind");
            });
        }
    }

    private Location destination() {
        Location safe = SafeLocations.resolveReturn(checkpoint);
        return (safe != null ? safe : checkpoint).clone();
    }

    // ------------------------------------------------------------------ the tablet button

    /** True when the tablet offers the trip to the checkpoint. */
    public boolean buttonShown() {
        Settings settings = plugin.settings();
        if (!settings.checkpointsEnabled) {
            return false;
        }
        return settings.checkpointButton;
    }

    /** Why this player cannot travel to the checkpoint right now (MiniMessage), or null when they can. */
    public String travelRefusal(Player player) {
        GameManager game = plugin.game();
        PlayerData pd = game.get(player);
        if (pd == null || !pd.alive || !game.isRunning()) {
            return "<red>You cannot travel right now.";
        }
        if (checkpoint == null) {
            return "<gray>No checkpoint yet. The first one is the Nether portal.";
        }
        if (waiting.containsKey(player.getUniqueId())) {
            return "<red>You are respawning.";
        }
        int ready = teleportReadyAt.getOrDefault(player.getUniqueId(), 0);
        if (game.elapsed() < ready) {
            return "<red>Ready again in " + Text.time(ready - game.elapsed()) + ".";
        }
        return null;
    }

    /** Takes the player to the checkpoint and starts their cooldown. */
    public void travel(Player player) {
        String refusal = travelRefusal(player);
        if (refusal != null) {
            player.sendMessage(Text.prefixed(refusal));
            return;
        }
        GameManager game = plugin.game();
        Settings settings = plugin.settings();
        player.closeInventory();
        player.leaveVehicle();
        player.setFallDistance(0f);
        Teleports.go(plugin, player, destination());
        player.setFallDistance(0f);
        player.setFireTicks(0);
        game.get(player).protectedUntil = System.currentTimeMillis() + settings.returnProtection * 1000L;
        teleportReadyAt.put(player.getUniqueId(), game.elapsed() + settings.checkpointCooldown);
        player.playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.6f, 1f);
        player.sendMessage(Text.prefixed("<green>You are at <white><name></white>. <gray>You can do this again in <time>.",
                "name", label, "time", Text.time(settings.checkpointCooldown)));
    }

    // ------------------------------------------------------------------ respawning

    /** After the worlds have had their say (HIGH): a death during a match leads to the checkpoint. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        GameManager game = plugin.game();
        Settings settings = plugin.settings();
        if (event.getRespawnReason() != PlayerRespawnEvent.RespawnReason.DEATH
                || !(game.isRunning() || game.inMeeting()) || !game.isLiving(player.getUniqueId())) {
            return;
        }
        boolean ownSpawn = event.isBedSpawn() || event.isAnchorSpawn();
        boolean atCheckpoint = settings.checkpointsEnabled && checkpoint != null && (settings.checkpointOverridesBeds || !ownSpawn);
        if (atCheckpoint) {
            event.setRespawnLocation(destination());
        }
        // Deaths that cost nothing would make dying the fastest way to travel, so they cost a moment.
        if (settings.keepInventory && settings.respawnCountdown > 0 && game.isRunning()) {
            Location target = event.getRespawnLocation().clone();
            waiting.put(player.getUniqueId(), new Wait(target, atCheckpoint ? label : null, settings.respawnCountdown));
            Bukkit.getScheduler().runTask(plugin, () -> beginWait(player));
        }
    }

    private void beginWait(Player player) {
        Wait wait = waiting.get(player.getUniqueId());
        if (wait == null || !player.isOnline()) {
            return;
        }
        player.getPersistentDataContainer().set(waitingKey, PersistentDataType.BYTE, (byte) 1);
        player.setGameMode(GameMode.SPECTATOR);
        isolate(player);
        showCount(player, wait);
        if (countdown == null) {
            countdown = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
        }
    }

    private void showCount(Player player, Wait wait) {
        player.showTitle(Title.title(Text.mm("<yellow>Respawning in <white><n>", "n", String.valueOf(wait.secondsLeft)),
                Text.mm(wait.place != null ? "<gray>at <place>" : "<gray>Hold on", "place", String.valueOf(wait.place)),
                Title.Times.times(Duration.ZERO, Duration.ofMillis(1300), Duration.ofMillis(200))));
    }

    private void tick() {
        for (UUID id : new ArrayList<>(waiting.keySet())) {
            Wait wait = waiting.get(id);
            Player player = Bukkit.getPlayer(id);
            if (player == null) {
                waiting.remove(id);
            } else if (--wait.secondsLeft <= 0) {
                release(player);
            } else {
                // Again each second: someone may have been eliminated, or have joined, meanwhile.
                isolate(player);
                showCount(player, wait);
            }
        }
        if (waiting.isEmpty() && countdown != null) {
            countdown.cancel();
            countdown = null;
        }
    }

    /** Puts a waiting player back into the game. */
    private void release(Player player) {
        Wait wait = waiting.remove(player.getUniqueId());
        player.getPersistentDataContainer().remove(waitingKey);
        if (wait == null) {
            return;
        }
        endIsolation(player);
        PlayerData pd = plugin.game().get(player);
        if (pd != null && !pd.alive) {
            // Removed from the match while waiting: they stay a spectator, as a ghost.
            return;
        }
        player.setSpectatorTarget(null);
        Teleports.go(plugin, player, wait.target);
        player.setGameMode(GameMode.SURVIVAL);
        player.setFallDistance(0f);
        player.setFireTicks(0);
        player.clearTitle();
        if (pd != null) {
            pd.protectedUntil = System.currentTimeMillis() + plugin.settings().returnProtection * 1000L;
        }
        player.playSound(player.getLocation(), Sound.BLOCK_RESPAWN_ANCHOR_SET_SPAWN, 0.7f, 1.2f);
    }

    /**
     * Keeps a waiting player and the eliminated out of each other's sight. A voice chat mod plays
     * a voice to every player whose game has the speaker in view, and spectators all have each
     * other in view, so a player who is only waiting could otherwise talk with the dead and carry
     * what they say back into the match. The living are not affected: a spectator sees them anyway.
     */
    private void isolate(Player waiter) {
        GameManager game = plugin.game();
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other == waiter || game.isLiving(other.getUniqueId())) {
                continue;
            }
            if (waiter.canSee(other)) {
                waiter.hidePlayer(plugin, other);
            }
            if (other.canSee(waiter)) {
                other.hidePlayer(plugin, waiter);
            }
        }
    }

    private void endIsolation(Player waiter) {
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other != waiter) {
                waiter.showPlayer(plugin, other);
                other.showPlayer(plugin, waiter);
            }
        }
    }

    /** Ends every wait at once: before a meeting, and when the match ends. */
    public void releaseAll() {
        for (UUID id : new ArrayList<>(waiting.keySet())) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) {
                release(player);
            }
        }
        waiting.clear();
        if (countdown != null) {
            countdown.cancel();
            countdown = null;
        }
    }

    /** True while the player is counting down to a respawn: they are a spectator held in place. */
    public boolean isWaiting(Player player) {
        return waiting.containsKey(player.getUniqueId());
    }

    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (waiting.isEmpty() || !isWaiting(event.getPlayer())) {
            return;
        }
        Location from = event.getFrom();
        Location to = event.getTo();
        if (from.getX() != to.getX() || from.getY() != to.getY() || from.getZ() != to.getZ()) {
            Location stay = from.clone();
            stay.setYaw(to.getYaw());
            stay.setPitch(to.getPitch());
            event.setTo(stay);
        }
    }

    /** No jumping to other players through the spectator menu while waiting. */
    @EventHandler(ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        if (!waiting.isEmpty() && isWaiting(event.getPlayer()) && event.getCause() == TeleportCause.SPECTATE) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onSpectate(PlayerStartSpectatingEntityEvent event) {
        if (!waiting.isEmpty() && isWaiting(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    /** Leaving during the wait ends it, so the player does not log back in as a spectator. */
    @EventHandler(priority = EventPriority.LOW)
    public void onQuit(PlayerQuitEvent event) {
        if (isWaiting(event.getPlayer())) {
            release(event.getPlayer());
        }
    }

    /** The server stopped during someone's wait: they come back as a normal player. */
    @EventHandler(priority = EventPriority.LOW)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (player.getPersistentDataContainer().has(waitingKey, PersistentDataType.BYTE)) {
            player.getPersistentDataContainer().remove(waitingKey);
            if (player.getGameMode() == GameMode.SPECTATOR && !plugin.ghosts().isFlagged(player)) {
                player.setGameMode(GameMode.SURVIVAL);
            }
        }
    }
}
