package com.eldor.speedrunimpostor.world;

import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.TreeType;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Container;
import org.bukkit.util.BoundingBox;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/** What the plugin adds to a match world after it is made: a lake of lava, and trees where there are none. */
final class Landscaping {
    /** The pool is an oval this many blocks out from its middle along x and along z. */
    private static final double POOL_X = 3.4;
    private static final double POOL_Z = 2.8;
    /** Its deeper middle. */
    private static final double DEEP_X = 2.2;
    private static final double DEEP_Z = 1.6;
    /** Nothing that burns is left this close to the lava, sideways and upwards. */
    private static final int FIRE_REACH = 5;
    /** A lake of the game's making counts when it holds at least this much lava: a portal takes ten. */
    private static final int LAKE_LAVA = 14;
    /** How uneven the ground under a lake may be, in blocks: it is cut into the ground it finds. */
    private static final int LAKE_SLOPE = 4;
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
     * Makes a lava lake around this column the way the game makes them in a new world: a few
     * overlapping blobs in a space sixteen blocks square and eight high, lava in its lower half,
     * open air in its upper half, and stone wherever solid ground touches it. The game's own
     * feature is not called: outside of making a world it writes hundreds of errors to the
     * console for a single lake. Returns the height of the lava's surface, or null, with
     * nothing changed, when the ground here is water, too uneven or part of {@code avoid}, or
     * when the lake would not hold its lava or would come out too small.
     */
    static Integer lavaLake(World world, int cx, int cz, BoundingBox avoid, Random random) {
        if (avoid != null && avoid.clone().expand(16, 400, 16).contains(cx, avoid.getCenterY(), cz)) {
            return null;
        }
        int lowest = Integer.MAX_VALUE;
        int highest = Integer.MIN_VALUE;
        for (int[] at : new int[][] {{0, 0}, {6, 0}, {-6, 0}, {0, 6}, {0, -6}, {4, 4}, {-4, 4}, {4, -4}, {-4, -4}}) {
            Block ground = ground(world, cx + at[0], cz + at[1]);
            if (ground == null) {
                return null;
            }
            lowest = Math.min(lowest, ground.getY());
            highest = Math.max(highest, ground.getY());
        }
        if (highest - lowest > LAKE_SLOPE || lowest <= world.getMinHeight() + 8) {
            return null;
        }
        // The space starts four blocks under the ground, so that the lava's surface is the ground's.
        int x0 = cx - 8;
        int y0 = lowest - 3;
        int z0 = cz - 8;
        boolean[][][] blob = new boolean[16][8][16];
        int blobs = random.nextInt(4) + 4;
        for (int i = 0; i < blobs; i++) {
            double wide = random.nextDouble() * 6.0 + 3.0;
            double high = random.nextDouble() * 4.0 + 2.0;
            double deep = random.nextDouble() * 6.0 + 3.0;
            double midX = random.nextDouble() * (16.0 - wide - 2.0) + 1.0 + wide / 2.0;
            double midY = random.nextDouble() * (8.0 - high - 4.0) + 2.0 + high / 2.0;
            double midZ = random.nextDouble() * (16.0 - deep - 2.0) + 1.0 + deep / 2.0;
            for (int x = 1; x < 15; x++) {
                for (int z = 1; z < 15; z++) {
                    for (int y = 1; y < 7; y++) {
                        double dx = (x - midX) / (wide / 2.0);
                        double dy = (y - midY) / (high / 2.0);
                        double dz = (z - midZ) / (deep / 2.0);
                        blob[x][y][z] |= dx * dx + dy * dy + dz * dz < 1.0;
                    }
                }
            }
        }
        // Around the lava nothing may be open, or it runs out; around the hollow nothing may be liquid.
        int lava = 0;
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                for (int y = 0; y < 8; y++) {
                    if (blob[x][y][z]) {
                        lava += y < 4 ? 1 : 0;
                        continue;
                    }
                    if (!edge(blob, x, y, z)) {
                        continue;
                    }
                    Block block = world.getBlockAt(x0 + x, y0 + y, z0 + z);
                    if (y >= 4 ? block.isLiquid() : !block.getType().isSolid() && block.getType() != Material.LAVA) {
                        return null;
                    }
                }
            }
        }
        if (lava < LAKE_LAVA) {
            return null;
        }
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                for (int y = 0; y < 8; y++) {
                    Block block = world.getBlockAt(x0 + x, y0 + y, z0 + z);
                    Material type = block.getType();
                    if (type == Material.BEDROCK || block.getState() instanceof Container) {
                        continue;
                    }
                    if (blob[x][y][z]) {
                        block.setType(y < 4 ? Material.LAVA : Material.AIR, false);
                    } else if (edge(blob, x, y, z) && (y < 4 || random.nextBoolean()) && type.isSolid()) {
                        // The stone that lines the game's lava lakes: all of it below the surface, half of it above.
                        block.setType(Material.STONE, false);
                    }
                }
            }
        }
        int surface = y0 + 3;
        // What stood on the ground that is gone now: grass, flowers, the trunk of a tree.
        // And the game's lakes set the woods around them on fire. Not here: what burns goes.
        for (int x = -FIRE_REACH; x < 16 + FIRE_REACH; x++) {
            for (int z = -FIRE_REACH; z < 16 + FIRE_REACH; z++) {
                boolean over = x >= 0 && x < 16 && z >= 0 && z < 16 && (blob[x][3][z] || blob[x][4][z] || blob[x][5][z] || blob[x][6][z]);
                if (!over && !nearLava(blob, x, z)) {
                    continue;
                }
                for (int y = surface; y <= surface + 14; y++) {
                    Block block = world.getBlockAt(x0 + x, y, z0 + z);
                    Material type = block.getType();
                    if (type.isAir() || type == Material.LAVA) {
                        continue;
                    }
                    if (type.isBurnable() || (over && y > y0 + 7 && !type.isSolid() && !block.isLiquid())) {
                        block.setType(Material.AIR, false);
                    }
                }
            }
        }
        return surface;
    }

    /** True for a place that is not part of the lake but touches it. */
    private static boolean edge(boolean[][][] blob, int x, int y, int z) {
        return !blob[x][y][z] && (x < 15 && blob[x + 1][y][z] || x > 0 && blob[x - 1][y][z] || z < 15 && blob[x][y][z + 1]
                || z > 0 && blob[x][y][z - 1] || y < 7 && blob[x][y + 1][z] || y > 0 && blob[x][y - 1][z]);
    }

    /** True for a column within fire's reach of one that holds lava. */
    private static boolean nearLava(boolean[][][] blob, int x, int z) {
        for (int dx = -FIRE_REACH; dx <= FIRE_REACH; dx++) {
            for (int dz = -FIRE_REACH; dz <= FIRE_REACH; dz++) {
                int ax = x + dx;
                int az = z + dz;
                if (ax >= 0 && ax < 16 && az >= 0 && az < 16 && (blob[ax][1][az] || blob[ax][2][az] || blob[ax][3][az])) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * A plain pool, for where a lake as the game makes them will not fit: lava in the ground
     * around this column, level with it, about seven blocks by six and two deep in the middle,
     * with a rim of stone. Returns the height of its surface, or null, with nothing changed,
     * when the ground here is water, rises or falls more than {@code slope} blocks, or is part
     * of {@code avoid}. It lies at the lowest of that ground; what stands higher is cut away.
     */
    static Integer lavaPool(World world, int cx, int cz, BoundingBox avoid, int slope) {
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
        if (highest - lowest > slope || lowest <= world.getMinHeight() + 4) {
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
                    // The rim is stone, as round the game's own lakes.
                    world.getBlockAt(cx + dx, level, cz + dz).setType(Material.STONE, false);
                    world.getBlockAt(cx + dx, level - 1, cz + dz).setType(Material.STONE, false);
                }
            }
        }
        return level;
    }

    /**
     * The last resort, for a start with no ground that takes a pool: a rock no bigger than a
     * boat, a shore that is all slope. A basin of stone is built at the height of whatever is
     * there, water included, and filled with lava: the same oval as the pool, on a footing of
     * its own. It can stand in the shallows with its rim just clear of the sea. Returns the
     * height of the lava's surface, or null where the place is part of {@code avoid} or a cliff.
     */
    static Integer lavaBasin(World world, int cx, int cz, BoundingBox avoid) {
        if (avoid != null && avoid.clone().expand(12, 400, 12).contains(cx, avoid.getCenterY(), cz)) {
            return null;
        }
        int reach = (int) Math.ceil(Math.max(POOL_X, POOL_Z)) + 1;
        int lowest = Integer.MAX_VALUE;
        int level = Integer.MIN_VALUE;
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                if (!inOval(dx, dz, POOL_X + 1.5, POOL_Z + 1.5)) {
                    continue;
                }
                // The top of the ground or of the water, under any tree.
                int y = world.getHighestBlockYAt(cx + dx, cz + dz, HeightMap.MOTION_BLOCKING_NO_LEAVES);
                while (y > world.getMinHeight() && Tag.LOGS.isTagged(world.getBlockAt(cx + dx, y, cz + dz).getType())) {
                    y--;
                }
                lowest = Math.min(lowest, y);
                level = Math.max(level, y);
            }
        }
        if (level - lowest > 10 || level >= world.getMaxHeight() - 16) {
            return null;
        }
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                if (!inOval(dx, dz, POOL_X + 1.5, POOL_Z + 1.5)) {
                    continue;
                }
                boolean pool = inOval(dx, dz, POOL_X, POOL_Z);
                boolean deep = inOval(dx, dz, DEEP_X, DEEP_Z);
                for (int y = level + 1; y <= level + 8; y++) {
                    Block above = world.getBlockAt(cx + dx, y, cz + dz);
                    if (!above.getType().isAir()) {
                        above.setType(Material.AIR, false);
                    }
                }
                // Stone from three blocks under the surface up to it; the pool itself is cut into that.
                for (int y = level - 3; y <= level; y++) {
                    boolean lava = pool && (y == level || (deep && y == level - 1));
                    world.getBlockAt(cx + dx, y, cz + dz).setType(lava ? Material.LAVA : Material.STONE, false);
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
