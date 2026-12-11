package com.eldor.speedrunimpostor.game;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.util.SafeLocations;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.entity.Pose;
import org.bukkit.entity.TextDisplay;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Spawns, finds and removes the reportable bodies left behind by impostor kills. */
public final class BodyManager {

    /** How far a lying body reaches from its feet to the top of its head. */
    private static final double BODY_LENGTH = 1.8;
    /** Ticks between checks of who is close enough to see a body highlighted. */
    private static final long WATCH_PERIOD = 5L;
    /**
     * Ticks the world runs for when a body is left while it is frozen (a meeting). A player's
     * game puts the skin on a body only while it ticks the body, so without them a body left in
     * a frozen world wears the default skin until the world runs again.
     */
    private static final int FROZEN_SKIN_TICKS = 20;

    public static final class Body {
        public final UUID victim;
        public final String name;
        /** Match second of the kill. */
        public final int diedAt;
        /** Where the body's feet are. */
        public final Location location;
        /** The middle of the body, which is what players see and walk up to. */
        public final Location center;
        private final List<UUID> entities = new ArrayList<>();
        /** The outlined copy and the label, shown only to players close by. */
        private final List<UUID> highlights = new ArrayList<>();
        /** A living crewmate has been close enough to see it. */
        private boolean found;

        private Body(UUID victim, String name, int diedAt, Location location, Location center) {
            this.victim = victim;
            this.name = name;
            this.diedAt = diedAt;
            this.location = location;
            this.center = center;
        }
    }

    private final SpeedrunImpostorPlugin plugin;
    private final NamespacedKey bodyKey;
    private final Map<UUID, Body> bodies = new LinkedHashMap<>();
    private BukkitTask watcher;
    /** A step of the frozen world is already planned, for the bodies left this tick. */
    private boolean stepping;

    public BodyManager(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
        this.bodyKey = new NamespacedKey(plugin, "body");
    }

    public void reset() {
        bodies.clear();
        stopWatching();
    }

    /** Leaves a body where the victim died, resting on the ground below them when they were airborne. */
    public void spawn(Player victim, Location deathLocation) {
        plugin.roles().senseDeath(victim, deathLocation);
        Location location = deathLocation.clone();
        Location ground = SafeLocations.findBelow(location, 24);
        if (ground != null) {
            location.setY(ground.getY());
        }
        location.setPitch(0f);
        Pose pose = plugin.settings().bodyPose;
        boolean lying = pose == Pose.SLEEPING;
        if (lying) {
            location.setYaw(clearestYaw(location));
        }
        Location center = lying ? location.clone().add(headOffset(location.getYaw(), BODY_LENGTH / 2)) : location.clone();

        // The body is the victim's own, even if they died looking like someone else.
        String name = plugin.disguises().realName(victim);
        Body body = new Body(victim.getUniqueId(), name, plugin.game().elapsed(), location, center);
        String id = victim.getUniqueId().toString();
        World world = location.getWorld();
        body.entities.add(spawnMannequin(victim, location, pose, id, false).getUniqueId());

        // A lying mannequin has a tiny hitbox, so add a larger click target over the whole body.
        Interaction click = world.spawn(center, Interaction.class, entity -> {
            entity.setInteractionWidth(lying ? 2.0f : 1.2f);
            entity.setInteractionHeight(lying ? 0.9f : 1.9f);
            entity.setResponsive(true);
            entity.setPersistent(true);
            plugin.tag(entity);
            entity.getPersistentDataContainer().set(bodyKey, PersistentDataType.STRING, id);
        });
        body.entities.add(click.getUniqueId());

        if (plugin.settings().bodyHighlightRange > 0) {
            // A second, outlined copy on top of the first. The outline shows through blocks, so it
            // is only sent to players who are close; from further away the body looks as before.
            Mannequin outlined = spawnMannequin(victim, location, pose, id, true);
            TextDisplay label = world.spawn(center.clone().add(0, lying ? 1.0 : 2.3, 0), TextDisplay.class, entity -> {
                entity.setVisibleByDefault(false);
                entity.text(Component.text(name + "'s body", NamedTextColor.RED)
                        .append(Component.newline())
                        .append(Component.text("Right-click to report", NamedTextColor.GRAY)));
                entity.setBillboard(Display.Billboard.CENTER);
                entity.setSeeThrough(true);
                entity.setShadowed(true);
                entity.setBrightness(new Display.Brightness(15, 15));
                entity.setPersistent(true);
                plugin.tag(entity);
                entity.getPersistentDataContainer().set(bodyKey, PersistentDataType.STRING, id);
            });
            for (Entity entity : List.of(outlined, label)) {
                body.entities.add(entity.getUniqueId());
                body.highlights.add(entity.getUniqueId());
            }
        }
        bodies.put(body.victim, body);
        if (Bukkit.getServerTickManager().isFrozen() && !stepping) {
            // The next tick, once every player has the body: a short step of the frozen world,
            // for the skin. It stays frozen afterwards.
            stepping = true;
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                stepping = false;
                Bukkit.getServerTickManager().stepGameIfFrozen(FROZEN_SKIN_TICKS);
            }, 2L);
        }
        if (watcher == null) {
            watcher = Bukkit.getScheduler().runTaskTimer(plugin, this::watch, 1L, WATCH_PERIOD);
        }
    }

    private Mannequin spawnMannequin(Player victim, Location location, Pose pose, String id, boolean outlined) {
        return location.getWorld().spawn(location, Mannequin.class, entity -> {
            if (outlined) {
                entity.setVisibleByDefault(false);
                entity.setGlowing(true);
            }
            entity.setProfile(ResolvableProfile.resolvableProfile(plugin.disguises().realProfile(victim)));
            entity.setImmovable(true);
            entity.setInvulnerable(true);
            entity.setGravity(false);
            entity.setSilent(true);
            entity.setCollidable(false);
            entity.setPersistent(true);
            entity.customName(Component.text(plugin.disguises().realName(victim), NamedTextColor.RED));
            entity.setCustomNameVisible(false);
            entity.setDescription(Component.text("Eliminated - right-click to report", NamedTextColor.GRAY));
            entity.setPose(pose, true);
            entity.setBodyYaw(location.getYaw());
            plugin.tag(entity);
            entity.getPersistentDataContainer().set(bodyKey, PersistentDataType.STRING, id);
        });
    }

    // ------------------------------------------------------------------ placement

    /**
     * Where a lying body's head is, relative to its feet. The game lays a sleeping figure out
     * sideways to the way it faces: west for yaw 0, south for 90, east for 180, north for 270.
     */
    static Vector headOffset(float yaw, double distance) {
        double angle = Math.toRadians(yaw);
        return new Vector(-Math.cos(angle) * distance, 0, Math.sin(angle) * distance);
    }

    /**
     * The direction for a lying body that keeps it out of walls and, where it can, on the floor.
     * Stays with the way the victim faced when that is clear.
     */
    private static float clearestYaw(Location feet) {
        float original = feet.getYaw();
        float best = original;
        int bestCost = Integer.MAX_VALUE;
        for (int step = 0; step < 16 && bestCost > 0; step++) {
            // 0, +22.5, -22.5, +45, -45 ... so the smallest turn that works is the one taken.
            float yaw = original + ((step + 1) / 2) * 22.5f * (step % 2 == 0 ? -1 : 1);
            int cost = cost(feet, yaw);
            if (cost < bestCost) {
                bestCost = cost;
                best = yaw;
            }
        }
        return Location.normalizeYaw(best);
    }

    /** 10 for every part of the body that would be inside a block, 1 for every part over a drop. */
    private static int cost(Location feet, float yaw) {
        World world = feet.getWorld();
        Vector along = headOffset(yaw, 1.0);
        double sideX = -along.getZ();
        double sideZ = along.getX();
        int cost = 0;
        for (double distance : new double[] {0.2, 0.6, 1.0, 1.4, 1.8}) {
            for (double side : new double[] {-0.25, 0.0, 0.25}) {
                double x = feet.getX() + along.getX() * distance + sideX * side;
                double z = feet.getZ() + along.getZ() * distance + sideZ * side;
                if (solidAt(world, x, feet.getY() + 0.2, z)) {
                    cost += 10;
                } else if (!solidAt(world, x, feet.getY() - 0.1, z)) {
                    cost += 1;
                }
            }
        }
        return cost;
    }

    private static boolean solidAt(World world, double x, double y, double z) {
        Block block = world.getBlockAt(Location.locToBlock(x), Location.locToBlock(y), Location.locToBlock(z));
        if (block.isPassable()) {
            return false;
        }
        for (BoundingBox box : block.getCollisionShape().getBoundingBoxes()) {
            if (box.contains(x - block.getX(), y - block.getY(), z - block.getZ())) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ highlight

    private void watch() {
        if (bodies.isEmpty()) {
            stopWatching();
            return;
        }
        showToNearbyPlayers();
        if (plugin.settings().aliveCount.equals("found")) {
            lookForFinders();
        }
    }

    /** True when a body lies within range of the player, in their world. */
    boolean anyNear(Player player, double range) {
        for (Body body : bodies.values()) {
            if (body.center.getWorld() == player.getWorld() && body.center.distanceSquared(player.getLocation()) <= range * range) {
                return true;
            }
        }
        return false;
    }

    /**
     * A body counts as found once a living crewmate is close enough to see it. The impostor does
     * not count (the killer is standing on it), and neither does anyone waiting to respawn.
     */
    private void lookForFinders() {
        GameManager game = plugin.game();
        double range = plugin.settings().bodyFoundRange;
        if (range <= 0 || !game.isRunning()) {
            return;
        }
        for (Body body : bodies.values()) {
            if (body.found) {
                continue;
            }
            for (PlayerData pd : game.livingCrew()) {
                Player player = pd.player();
                if (player != null && !player.isDead() && player.getGameMode() != org.bukkit.GameMode.SPECTATOR
                        && player.getWorld() == body.center.getWorld()
                        && player.getLocation().distanceSquared(body.center) <= range * range) {
                    body.found = true;
                    game.bodyFound(body.victim);
                    break;
                }
            }
        }
    }

    /** Shows each body's outline and label to the players near it, and hides them from everyone else. */
    private void showToNearbyPlayers() {
        double range = plugin.settings().bodyHighlightRange;
        for (Body body : bodies.values()) {
            for (UUID id : body.highlights) {
                Entity entity = Bukkit.getEntity(id);
                if (entity == null) {
                    continue;
                }
                for (Player player : Bukkit.getOnlinePlayers()) {
                    boolean near = player.getWorld() == body.center.getWorld()
                            && player.getLocation().distanceSquared(body.center) <= range * range;
                    if (near != player.canSee(entity)) {
                        if (near) {
                            player.showEntity(plugin, entity);
                        } else {
                            player.hideEntity(plugin, entity);
                        }
                    }
                }
            }
        }
    }

    private void stopWatching() {
        if (watcher != null) {
            watcher.cancel();
            watcher = null;
        }
    }

    // ------------------------------------------------------------------ lookup and removal

    /** True while this body still lies where it was left: not reported, cleaned or cleared. */
    public boolean present(Body body) {
        return body != null && bodies.get(body.victim) == body;
    }

    /** The body this entity belongs to, or null. */
    public Body fromEntity(Entity entity) {
        String id = entity.getPersistentDataContainer().get(bodyKey, PersistentDataType.STRING);
        if (id == null) {
            return null;
        }
        try {
            return bodies.get(UUID.fromString(id));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Closest unreported body within range of the location, or null. */
    public Body nearest(Location location, double range) {
        Body best = null;
        double bestDistance = range * range;
        for (Body body : bodies.values()) {
            if (body.center.getWorld() != location.getWorld()) {
                continue;
            }
            double distance = body.center.distanceSquared(location);
            if (distance <= bestDistance) {
                bestDistance = distance;
                best = body;
            }
        }
        return best;
    }

    /** Removes one body, as the Janitor does. Its victim is missed at the next meeting, not before. */
    public void remove(Body body) {
        if (bodies.remove(body.victim) == null) {
            return;
        }
        body.location.getChunk();
        for (UUID id : body.entities) {
            Entity entity = Bukkit.getEntity(id);
            if (entity != null) {
                entity.remove();
            }
        }
        if (bodies.isEmpty()) {
            stopWatching();
        }
    }

    /**
     * A standing copy of a living player, for the moment they are somewhere else (the Wraith).
     * It looks the way the others see the player right now, cannot be hurt and is nobody's body.
     */
    public Mannequin spawnDecoy(Player player, Location location) {
        return spawnDecoy(player, location, Component.empty());
    }

    /** The same, with a line under the name: the copies in the game room say what a click on them does. */
    public Mannequin spawnDecoy(Player player, Location location, Component description) {
        return location.getWorld().spawn(location, Mannequin.class, entity -> {
            entity.setProfile(ResolvableProfile.resolvableProfile(player.getPlayerProfile()));
            entity.setImmovable(true);
            entity.setInvulnerable(true);
            entity.setSilent(true);
            entity.setCollidable(false);
            entity.setPersistent(true);
            String name = player.getPlayerProfile().getName();
            entity.customName(Component.text(name != null ? name : player.getName()));
            entity.setCustomNameVisible(true);
            entity.setDescription(description);
            entity.setMainHand(player.getMainHand());
            entity.setRotation(location.getYaw(), location.getPitch());
            entity.setBodyYaw(location.getYaw());
            if (entity.getEquipment() != null) {
                entity.getEquipment().setArmorContents(player.getInventory().getArmorContents());
                entity.getEquipment().setItemInMainHand(player.getInventory().getItemInMainHand().clone());
                entity.getEquipment().setItemInOffHand(player.getInventory().getItemInOffHand().clone());
            }
            plugin.tag(entity);
        });
    }

    /** Removes every body. Chunks are loaded briefly if the bodies were left behind in unloaded areas. */
    public void clearAll() {
        for (Body body : bodies.values()) {
            body.location.getChunk();
            for (UUID id : body.entities) {
                Entity entity = Bukkit.getEntity(id);
                if (entity != null) {
                    entity.remove();
                }
            }
        }
        bodies.clear();
        stopWatching();
    }
}
