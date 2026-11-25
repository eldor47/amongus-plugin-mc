package com.eldor.speedrunimpostor.world;

import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.TreeType;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.util.BoundingBox;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/** What the plugin builds into a match world by hand: a pool of lava, and trees where there are none. */
final class Landscaping {
    /** The pool is an oval this many blocks out from its middle along x and along z. */
    private static final double POOL_X = 3.4;
    private static final double POOL_Z = 2.8;
    /** Its deeper middle. */
    private static final double DEEP_X = 2.2;
    private static final double DEEP_Z = 1.6;
    /** How uneven the ground under a pool may be, in blocks. */
    private static final int POOL_SLOPE = 3;
    /** Nothing that burns is left this close to the lava, sideways and upwards. */
    private static final int FIRE_REACH = 5;
    private static final Set<Material> SOIL = EnumSet.of(Material.GRASS_BLOCK, Material.DIRT, Material.PODZOL, Material.COARSE_DIRT,
            Material.ROOTED_DIRT, Material.MOSS_BLOCK, Material.MUD);

    private Landscaping() {
    }

    /** The top block of the ground in this column, under any tree, or null when the column ends in water or lava. */
    static Block ground(World world, int x, int z) {
        int y = world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
        for (; y > world.getMinHeight(); y--) {
            Block block = world.getBlockAt(x, y, z);
            if (block.isLiquid()) {
                return null;
            }
            if (block.getType().isSolid() && !Tag.LOGS.isTagged(block.getType()) && !Tag.LEAVES.isTagged(block.getType())) {
                return block;
            }
        }
        return null;
    }

    private static boolean inOval(int dx, int dz, double rx, double rz) {
        return (dx / rx) * (dx / rx) + (dz / rz) * (dz / rz) <= 1.0;
    }

    /**
     * Makes a pool of lava in the ground around this column, level with it, about seven blocks
     * by six and two deep in the middle. Returns the height of its surface, or null, with
     * nothing changed, when the ground here is water, too uneven, or part of {@code avoid}.
     */
    static Integer lavaPool(World world, int cx, int cz, BoundingBox avoid) {
        if (avoid != null && avoid.clone().expand(12, 400, 12).contains(cx, avoid.getCenterY(), cz)) {
            return null;
        }
        int reach = (int) Math.ceil(Math.max(POOL_X, POOL_Z)) + 1;
        int lowest = Integer.MAX_VALUE;
        int highest = Integer.MIN_VALUE;
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                if (!inOval(dx, dz, POOL_X + 1.5, POOL_Z + 1.5)) {
                    continue;
                }
                Block ground = ground(world, cx + dx, cz + dz);
                if (ground == null) {
                    return null;
                }
                lowest = Math.min(lowest, ground.getY());
                highest = Math.max(highest, ground.getY());
            }
        }
        if (highest - lowest > POOL_SLOPE || lowest <= world.getMinHeight() + 4) {
            return null;
        }
        int level = lowest;
        // First whatever could catch fire, and the ground that stands higher than the pool.
        for (int dx = -reach - FIRE_REACH; dx <= reach + FIRE_REACH; dx++) {
            for (int dz = -reach - FIRE_REACH; dz <= reach + FIRE_REACH; dz++) {
                boolean over = inOval(dx, dz, POOL_X + 1.5, POOL_Z + 1.5);
                for (int y = level + 1; y <= level + 12; y++) {
                    Block block = world.getBlockAt(cx + dx, y, cz + dz);
                    Material type = block.getType();
                    if (type.isAir()) {
                        continue;
                    }
                    if (inOval(dx, dz, POOL_X, POOL_Z) || type.isBurnable() || (over && !type.isSolid())) {
                        block.setType(Material.AIR, false);
                    }
                }
                if (!inOval(dx, dz, POOL_X, POOL_Z)) {
                    Block top = world.getBlockAt(cx + dx, level, cz + dz);
                    if (top.getType().isBurnable() || !top.getType().isSolid() && !top.getType().isAir() && !top.isLiquid()) {
                        top.setType(Material.AIR, false);
                    }
                }
            }
        }
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                boolean pool = inOval(dx, dz, POOL_X, POOL_Z);
                boolean deep = inOval(dx, dz, DEEP_X, DEEP_Z);
                if (pool) {
                    world.getBlockAt(cx + dx, level, cz + dz).setType(Material.LAVA, false);
                    if (deep) {
                        world.getBlockAt(cx + dx, level - 1, cz + dz).setType(Material.LAVA, false);
                    }
                    wall(world.getBlockAt(cx + dx, level - (deep ? 2 : 1), cz + dz));
                } else if (inOval(dx, dz, POOL_X + 1.5, POOL_Z + 1.5)) {
                    // The rim: whatever is there stays, as long as it holds lava.
                    wall(world.getBlockAt(cx + dx, level, cz + dz));
                    wall(world.getBlockAt(cx + dx, level - 1, cz + dz));
                }
            }
        }
        return level;
    }

    /** Stone where the block would let lava through, burn, or fall into it. */
    private static void wall(Block block) {
        Material type = block.getType();
        if (!type.isSolid() || type.isBurnable() || type.hasGravity() || block.isLiquid()) {
            block.setType(Material.STONE, false);
        }
    }

    /** How many columns within {@code radius} blocks end in a tree: leaves or a log on top. */
    static int canopy(World world, Location around, int radius) {
        int columns = 0;
        for (int dx = -radius; dx <= radius; dx += 2) {
            for (int dz = -radius; dz <= radius; dz += 2) {
                Material top = world.getHighestBlockAt(around.getBlockX() + dx, around.getBlockZ() + dz, HeightMap.MOTION_BLOCKING).getType();
                if (Tag.LEAVES.isTagged(top) || Tag.LOGS.isTagged(top)) {
                    // Every other column is looked at, each standing for four.
                    columns += 4;
                }
            }
        }
        return columns;
    }

    /**
     * Plants up to {@code wanted} oaks between 6 and 20 blocks from this place, on ground that
     * is given a block of grass where it is sand or stone. Returns where they stand.
     */
    static List<Location> plantTrees(World world, Location around, int wanted, BoundingBox avoid, Random random) {
        List<Location> planted = new ArrayList<>();
        for (int attempt = 0; attempt < 60 && planted.size() < wanted; attempt++) {
            double angle = random.nextDouble() * Math.PI * 2;
            double distance = 6 + random.nextDouble() * 14;
            int x = around.getBlockX() + (int) Math.round(Math.cos(angle) * distance);
            int z = around.getBlockZ() + (int) Math.round(Math.sin(angle) * distance);
            Block ground = ground(world, x, z);
            if (ground == null || (avoid != null && avoid.clone().expand(3, 400, 3).contains(x, avoid.getCenterY(), z))) {
                continue;
            }
            boolean crowded = false;
            for (Location other : planted) {
                crowded |= Math.hypot(other.getX() - x, other.getZ() - z) < 5;
            }
            Block sapling = ground.getRelative(0, 1, 0);
            if (crowded || !sapling.getType().isAir() && sapling.getType().isSolid()) {
                continue;
            }
            Material before = ground.getType();
            Material above = sapling.getType();
            if (!SOIL.contains(before)) {
                ground.setType(Material.GRASS_BLOCK, false);
            }
            sapling.setType(Material.AIR, false);
            if (world.generateTree(sapling.getLocation(), TreeType.TREE)) {
                planted.add(sapling.getLocation());
            } else {
                ground.setType(before, false);
                sapling.setType(above, false);
            }
        }
        return planted;
    }
}
