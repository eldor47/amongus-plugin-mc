package com.eldor.speedrunimpostor.world;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.GameRules;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.entity.SpawnCategory;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.util.BoundingBox;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.random.RandomGenerator;

/**
 * The inverted second realm is roofed and has no usable skylight. Vanilla
 * grassland animals require raw light > 8, irrespective of the visual ambient
 * light, so supplement only the passive grassland spawns in that realm.
 *
 * Hostiles, bats, fish, spawners and all ordinary-world spawning still use
 * Minecraft's native engine. No block changes or chunk-loading tickets.
 */
public final class InvertedFauna {
    private static final double MIN_DISTANCE_SQ = 24 * 24;
    private static final int LOCAL_LIMIT = 10;
    private static final int ATTEMPTS = 32;
    private final SpeedrunImpostorPlugin plugin;
    private org.bukkit.scheduler.BukkitTask task;

    public InvertedFauna(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
    }

    /** Only an actual inverted match needs the timer. */
    void start() {
        stop();
        if (plugin.getConfig().getBoolean("world.inverted-cavern-fauna", true)) {
            task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 100L, 400L);
        }
    }

    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
    }

    private void tick() {
        if (!plugin.game().isRunning() || !plugin.getConfig().getBoolean("world.inverted-cavern-fauna", true)) return;
        for (Player player : plugin.game().onlineLiving()) {
            World world = player.getWorld();
            if (!isCavern(world) || !plugin.worlds().isMatchWorld(world)
                    || player.getGameMode() == GameMode.SPECTATOR) continue;
            // Re-evaluate the local population for each living player so overlapping
            // players share a cap instead of receiving duplicate herds.
            List<Location> observers = world.getPlayers().stream()
                    .filter(p -> p.getGameMode() != GameMode.SPECTATOR)
                    .map(Player::getLocation).toList();
            populateNear(world, player.getLocation(), observers, ThreadLocalRandom.current());
        }
    }

    static boolean isCavern(World world) {
        return InvertedWorlds.isInverted(world) && world.getEnvironment() == World.Environment.NETHER;
    }

    /** Returns the number actually admitted by the server (including spawn-event vetoes). */
    static int populateNear(World world, Location center, List<Location> observers, RandomGenerator random) {
        if (!isCavern(world) || !world.getAllowAnimals()
                || !Boolean.TRUE.equals(world.getGameRuleValue(GameRules.SPAWN_MOBS))
                || world.getTicksPerSpawns(SpawnCategory.ANIMAL) <= 0) return 0;
        int configured = world.getSpawnLimit(SpawnCategory.ANIMAL);
        int cap = configured < 0 ? LOCAL_LIMIT : Math.min(LOCAL_LIMIT, configured);
        if (cap == 0) return 0;

        int nearby = world.getNearbyEntities(center, 80, 48, 80,
                e -> e.isValid() && e.getType().getSpawnCategory() == SpawnCategory.ANIMAL).size();
        int remaining = cap - nearby;
        if (remaining <= 0) return 0;

        int radius = Math.min(64, Math.max(28, (world.getSimulationDistance() - 1) * 16));
        for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
            int dx = random.nextInt(-radius, radius + 1), dz = random.nextInt(-radius, radius + 1);
            int distanceSq = dx * dx + dz * dz;
            if (distanceSq < MIN_DISTANCE_SQ || distanceSq > radius * radius) continue;
            int x = center.getBlockX() + dx, z = center.getBlockZ() + dz;
            Location first = findGrass(world, x, z, center.getBlockY(), 24, observers);
            if (first == null) continue;
            EntityType type = animal(first, random);
            if (!clearFor(world, first, type)) continue;

            int group = Math.min(remaining, random.nextInt(2, 5));
            int spawned = spawn(world, first, type) ? 1 : 0;
            // At most one successful herd per cycle, with a few bounded placement tries.
            for (int i = 0; i < 12 && spawned < group; i++) {
                int gx = first.getBlockX() + random.nextInt(-5, 6);
                int gz = first.getBlockZ() + random.nextInt(-5, 6);
                Location site = findGrass(world, gx, gz, first.getBlockY(), 3, observers);
                if (site != null && clearFor(world, site, type) && spawn(world, site, type)) spawned++;
            }
            if (spawned > 0) return spawned;
        }
        return 0;
    }

    private static Location findGrass(World world, int x, int z, int nearY, int range, List<Location> observers) {
        // Keep the collision check inside a loaded chunk, even for a horse or camel.
        if ((x & 15) == 0 || (x & 15) == 15 || (z & 15) == 0 || (z & 15) == 15
                || !world.isChunkLoaded(x >> 4, z >> 4)) return null;
        int min = Math.max(world.getMinHeight() + 1, nearY - range);
        int max = Math.min(Math.min(world.getMaxHeight() - 4, 112), nearY + range);
        for (int y = max; y >= min; y--) {
            if (world.getBlockAt(x, y - 1, z).getType() != Material.GRASS_BLOCK) continue;
            if (!world.getBlockAt(x, y, z).isPassable() || world.getBlockAt(x, y, z).isLiquid()
                    || !world.getBlockAt(x, y + 1, z).isPassable() || world.getBlockAt(x, y + 1, z).isLiquid()) continue;
            Location at = new Location(world, x + 0.5, y, z + 0.5);
            if (!world.getWorldBorder().isInside(at)) continue;
            if (observers.stream().anyMatch(p -> p.getWorld() == world && p.distanceSquared(at) < MIN_DISTANCE_SQ)) continue;
            // Native animals handle brightly lit grass already. This fallback is
            // specifically for the cavern's raw-light <= 8 spawn exclusion.
            if (world.getBlockAt(x, y, z).getLightLevel() > 8) continue;
            return at;
        }
        return null;
    }

    private static EntityType animal(Location at, RandomGenerator random) {
        String biome = at.getBlock().getBiome().getKey().getKey();
        // Mostly livestock everywhere, with a small amount of regional variety.
        if (random.nextInt(5) == 0) {
            return switch (biome) {
                case "nether_wastes" -> random.nextBoolean() ? EntityType.HORSE : EntityType.DONKEY;
                case "crimson_forest" -> EntityType.WOLF;
                case "warped_forest" -> random.nextBoolean() ? EntityType.FOX : EntityType.RABBIT;
                case "soul_sand_valley" -> random.nextInt(4) == 0 ? EntityType.CAMEL : EntityType.RABBIT;
                case "basalt_deltas" -> EntityType.LLAMA;
                default -> EntityType.SHEEP;
            };
        }
        return switch (random.nextInt(4)) {
            case 0 -> EntityType.COW;
            case 1 -> EntityType.PIG;
            case 2 -> EntityType.CHICKEN;
            default -> EntityType.SHEEP;
        };
    }

    private static boolean clearFor(World world, Location at, EntityType type) {
        double width = switch (type) {
            case CAMEL -> 0.86;
            case HORSE, DONKEY, LLAMA -> 0.72;
            default -> 0.48;
        };
        double height = switch (type) {
            case CAMEL -> 2.5;
            case HORSE, DONKEY, LLAMA -> 2.0;
            default -> 1.5;
        };
        double x = at.getX(), y = at.getY(), z = at.getZ();
        var box = new BoundingBox(x - width, y, z - width, x + width, y + height, z + width);
        return !world.hasCollisionsIn(box) && world.getNearbyEntities(box).isEmpty();
    }

    private static boolean spawn(World world, Location at, EntityType type) {
        // Natural reason: ordinary protection / mob-spawn plugins can veto it.
        Entity animal = world.spawnEntity(at, type, CreatureSpawnEvent.SpawnReason.NATURAL);
        return animal.isValid();
    }
}
