package com.eldor.speedrunimpostor.game;

import com.destroystokyo.paper.event.player.PlayerStartSpectatingEntityEvent;
import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.Settings;
import com.eldor.speedrunimpostor.game.TaskManager.TaskDef;
import com.eldor.speedrunimpostor.util.SafeLocations;
import com.eldor.speedrunimpostor.util.Text;
import com.eldor.speedrunimpostor.util.Teleports;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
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
        /** What everyone else sees meanwhile: where it stands, the figure and the line above it. */
        Location spot;
        Mannequin figure;
        TextDisplay sign;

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
    /** This match has been told what a checkpoint is for. */
    private boolean explained;
    private boolean endReached;
    private boolean blindReached;
    /** The crew has left the Nether with the fortress and the bastion done, whether or not that moves the checkpoint. */
    private boolean leftForBlind;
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
        explained = false;
        endReached = false;
        blindReached = false;
        leftForBlind = false;
        teleportReadyAt.clear();
    }

    public boolean hasCheckpoint() {
        return checkpoint != null;
    }

    /** Where players respawn now, or null before the first checkpoint. */
    public Location location() {
        return checkpoint == null ? null : checkpoint.clone();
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
        // What a checkpoint is for is said with the first of a match, and not again with each one.
        String how = explained ? "" : buttonShown() ? " <gray>Anyone who dies respawns there, and your tablet can take you there."
                : " <gray>Anyone who dies respawns there.";
        explained = true;
        plugin.game().broadcast(Text.prefixed("<gold>Checkpoint: <white><name></white>." + how, "name", name));
    }

    /**
     * Two checkpoints come from portals. The blind: the first living player to leave the Nether
     * once the fortress and the bastion are done moves it to where they come out. The End: the
     * first living player to step through an End portal moves it to that portal.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPortal(PlayerPortalEvent event) {
        GameManager game = plugin.game();
        Player player = event.getPlayer();
        Location to = event.getTo();
        if (!game.isRunning() || !game.isLiving(player.getUniqueId()) || to == null || to.getWorld() == null) {
            return;
        }
        World.Environment from = event.getFrom().getWorld().getEnvironment();
        World.Environment into = to.getWorld().getEnvironment();
        boolean inverted = com.eldor.speedrunimpostor.world.InvertedWorlds.isInverted(event.getFrom().getWorld());
        World.Environment beforeBlind = inverted ? World.Environment.NORMAL : World.Environment.NETHER;
        World.Environment afterBlind = inverted ? World.Environment.NETHER : World.Environment.NORMAL;
        if (!leftForBlind && event.getCause() == TeleportCause.NETHER_PORTAL && from == beforeBlind
                && into == afterBlind && plugin.tasks().readyForBlind()) {
            leftForBlind = true;
            plugin.compass().strongholdOpened();
        }
        if (endReached || !plugin.settings().checkpointsEnabled) {
            return;
        }
        if (event.getCause() == TeleportCause.END_PORTAL && into == World.Environment.THE_END && from != World.Environment.THE_END) {
            // Beside the portal rather than in it: the frame and the floor around it are safe to stand on.
            Location beside = SafeLocations.findNear(event.getFrom(), 4, 2);
            set(beside != null ? beside : event.getFrom(), "the End portal");
            endReached = true;
        } else if (event.getCause() == TeleportCause.NETHER_PORTAL && from == beforeBlind
                && into == afterBlind && plugin.settings().blindCheckpoint && !blindReached
                && plugin.tasks().readyForBlind()) {
            blindReached = true;
            // Where they come out is only known once the game has found, or built, the portal there.
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!player.isOnline() || !plugin.game().isActive() || endReached
                        || player.getWorld().getEnvironment() != afterBlind) {
                    blindReached = false;
                    return;
                }
                Location beside = SafeLocations.findNear(player.getLocation(), 4, 2);
                set(beside != null ? beside : player.getLocation(), "the blind");
            });
        }
    }

    /**
     * True once the run is past the blind: the crew left the Nether with the fortress and the
     * bastion done, or is further on than that (the stronghold found, the End entered).
     */
    public boolean pastBlind() {
        return leftForBlind || endReached || plugin.tasks().objectiveDone("stronghold");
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
        showFigure(player, wait);
        if (countdown == null) {
            countdown = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
        }
    }

    private void showCount(Player player, Wait wait) {
        player.showTitle(Title.title(Text.mm("<yellow>Respawning in <white><n>", "n", String.valueOf(wait.secondsLeft)),
                Text.mm(wait.place != null ? "<gray>at <place>" : "<gray>Hold on", "place", String.valueOf(wait.place)),
                Title.Times.times(Duration.ZERO, Duration.ofMillis(1300), Duration.ofMillis(200))));
    }

    /**
     * A waiting player is a spectator, whom the living cannot see, and they are watching the spot
     * they will come back to. So that nobody there is watched without knowing it, everyone else
     * sees a figure of them standing at that spot, with the count above it.
     */
    private void showFigure(Player player, Wait wait) {
        if (!plugin.settings().showRespawning) {
            return;
        }
        Location spot = figureSpot(wait);
        wait.spot = spot;
        World world = spot.getWorld();
        wait.figure = world.spawn(spot, Mannequin.class, entity -> {
            entity.setProfile(ResolvableProfile.resolvableProfile(player.getPlayerProfile()));
            entity.setDescription(Component.empty());
            entity.setCustomNameVisible(false);
            entity.setImmovable(true);
            entity.setInvulnerable(true);
            entity.setGravity(false);
            entity.setSilent(true);
            entity.setCollidable(false);
            entity.setBodyYaw(spot.getYaw());
            // Never saved with the chunk, so one cannot be left standing after a crash.
            entity.setPersistent(false);
            plugin.tag(entity);
        });
        wait.sign = world.spawn(spot.clone().add(0, 2.3, 0), TextDisplay.class, entity -> {
            entity.text(signText(player, wait));
            entity.setBillboard(Display.Billboard.CENTER);
            entity.setShadowed(true);
            entity.setBrightness(new Display.Brightness(15, 15));
            entity.setPersistent(false);
            plugin.tag(entity);
        });
        // They are standing in it.
        player.hideEntity(plugin, wait.figure);
        player.hideEntity(plugin, wait.sign);
    }

    /**
     * Where the figure stands: the spot the player comes back to, or beside it when someone
     * else's figure is standing there already, as after a sabotage that killed several at once.
     */
    private Location figureSpot(Wait wait) {
        for (int slot = 0; slot <= 16; slot++) {
            Location spot = wait.target.clone();
            if (slot > 0) {
                double radius = slot <= 8 ? 1.3 : 2.5;
                double angle = Math.toRadians(slot * 45.0 + (slot > 8 ? 22.5 : 0.0));
                spot.add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius);
                if (!spot.getBlock().isPassable() || !spot.clone().add(0, 1, 0).getBlock().isPassable()
                        || spot.clone().add(0, -1, 0).getBlock().isPassable()) {
                    continue;
                }
            }
            boolean taken = false;
            for (Wait other : waiting.values()) {
                taken |= other != wait && other.spot != null && other.spot.getWorld() == spot.getWorld()
                        && other.spot.distanceSquared(spot) < 1.0;
            }
            if (!taken) {
                return spot;
            }
        }
        return wait.target.clone();
    }

    /** The name is left out while name tags are hidden; the figure wears the skin either way, as the player would. */
    private Component signText(Player player, Wait wait) {
        Component count = Text.mm("<yellow>Respawning in <white><n>", "n", String.valueOf(wait.secondsLeft));
        return plugin.hud().nametagsHidden() ? count
                : Component.text(player.getName(), NamedTextColor.WHITE).append(Component.newline()).append(count);
    }

    private void updateFigure(Player player, Wait wait) {
        if (wait.sign != null && wait.sign.isValid()) {
            wait.sign.text(signText(player, wait));
        }
        if (wait.spot != null) {
            wait.spot.getWorld().spawnParticle(Particle.PORTAL, wait.spot.clone().add(0, 1.0, 0), 14, 0.25, 0.5, 0.25, 0.3);
        }
    }

    private void removeFigure(Wait wait) {
        if (wait.figure != null) {
            wait.figure.remove();
            wait.figure = null;
        }
        if (wait.sign != null) {
            wait.sign.remove();
            wait.sign = null;
        }
        wait.spot = null;
    }

    private void tick() {
        for (UUID id : new ArrayList<>(waiting.keySet())) {
            Wait wait = waiting.get(id);
            Player player = Bukkit.getPlayer(id);
            if (player == null) {
                removeFigure(waiting.remove(id));
            } else if (--wait.secondsLeft <= 0) {
                release(player);
            } else {
                // Again each second: someone may have been eliminated, or have joined, meanwhile.
                isolate(player);
                showCount(player, wait);
                updateFigure(player, wait);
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
        removeFigure(wait);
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
        // For everyone near, like the figure was: somebody has just appeared here.
        player.getWorld().playSound(player.getLocation(), Sound.BLOCK_RESPAWN_ANCHOR_SET_SPAWN, 0.7f, 1.2f);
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
        waiting.values().forEach(this::removeFigure);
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
