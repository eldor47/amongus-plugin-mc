package com.eldor.speedrunimpostor.util;

import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;

import java.util.EnumSet;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/** Finds places a player can be put without dying. */
public final class SafeLocations {

    private static final Set<Material> BAD_FLOOR = EnumSet.of(
            Material.MAGMA_BLOCK, Material.CACTUS, Material.CAMPFIRE, Material.SOUL_CAMPFIRE,
            Material.POINTED_DRIPSTONE);

    private static final Set<Material> BAD_SPACE = EnumSet.of(
            Material.FIRE, Material.SOUL_FIRE, Material.POWDER_SNOW, Material.COBWEB,
            Material.SWEET_BERRY_BUSH, Material.WITHER_ROSE, Material.NETHER_PORTAL,
            Material.END_PORTAL, Material.END_GATEWAY);

    private SafeLocations() {
    }

    private static boolean inWorld(Block block) {
        World world = block.getWorld();
        return block.getY() > world.getMinHeight() && block.getY() < world.getMaxHeight() - 2
                && world.getWorldBorder().isInside(block.getLocation());
    }

    private static boolean isOpen(Block block) {
        return block.isPassable() && !block.isLiquid() && !BAD_SPACE.contains(block.getType());
    }

    private static boolean isFloor(Block block) {
        return block.isSolid() && !BAD_FLOOR.contains(block.getType());
    }

    /** Solid, harmless floor with two free blocks above it. */
    public static boolean canStand(Block feet) {
        return inWorld(feet) && isFloor(feet.getRelative(BlockFace.DOWN))
                && isOpen(feet) && isOpen(feet.getRelative(BlockFace.UP));
    }

    /** True when a player can be placed exactly here: standing on ground, or floating in water. */
    public static boolean isSafe(Location location) {
        if (location == null || location.getWorld() == null) {
            return false;
        }
        Block feet = location.getBlock();
        if (canStand(feet)) {
            return true;
        }
        Block head = feet.getRelative(BlockFace.UP);
        return inWorld(feet) && feet.getType() == Material.WATER
                && (head.getType() == Material.WATER || isOpen(head));
    }

    private static Location centered(Block feet, Location facing) {
        Location out = feet.getLocation().add(0.5, 0, 0.5);
        out.setYaw(facing.getYaw());
        out.setPitch(facing.getPitch());
        return out;
    }

    /** Nearest standable spot within the given box around the location, or null. */
    public static Location findNear(Location center, int radius, int vertical) {
        Block origin = center.getBlock();
        for (int r = 0; r <= radius; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
                        continue;
                    }
                    for (int step = 0; step <= vertical; step++) {
                        Block up = origin.getRelative(dx, step, dz);
                        if (canStand(up)) {
                            return centered(up, center);
                        }
                        if (step != 0) {
                            Block down = origin.getRelative(dx, -step, dz);
                            if (canStand(down)) {
                                return centered(down, center);
                            }
                        }
                    }
                }
            }
        }
        return null;
    }

    /** The ground in this column at or below maxY: the first place a player can stand, or null. */
    public static Location surface(World world, int x, int z, int maxY) {
        int top = Math.min(world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES) + 1, maxY);
        for (int y = top; y > world.getMinHeight(); y--) {
            Block feet = world.getBlockAt(x, y, z);
            if (canStand(feet)) {
                return feet.getLocation().add(0.5, 0, 0.5);
            }
            if (!feet.isPassable() || feet.isLiquid()) {
                return null;
            }
        }
        return null;
    }

    /**
     * First standable spot straight below the location, or null. Only open space is looked
     * through: the search ends at the ground, so it never comes out in a cave under the floor.
     */
    public static Location findBelow(Location location, int maxDrop) {
        Block block = location.getBlock();
        for (int i = 0; i <= maxDrop; i++) {
            Block feet = block.getRelative(0, -i, 0);
            if (feet.getY() <= feet.getWorld().getMinHeight()) {
                break;
            }
            if (canStand(feet)) {
                return centered(feet, location);
            }
            if (feet.isLiquid() || !feet.isPassable()) {
                break;
            }
        }
        return null;
    }

    /**
     * A player on stairs, a slab, a path, soul sand, a carpet or a chest stands inside the
     * block's own space. The place to put them back is on top of that block.
     */
    private static Location onTop(Location original) {
        Block feet = original.getBlock();
        Block above = feet.getRelative(BlockFace.UP);
        if (feet.isPassable() || feet.isLiquid() || !canStand(above)) {
            return null;
        }
        Location out = original.clone();
        out.setY(above.getY());
        return out;
    }

    /**
     * Best place to return a player to: the exact spot if it is still safe, otherwise the top of
     * the low block they stood on, otherwise the ground below them, otherwise somewhere close by.
     * Null means the caller must use a fallback.
     */
    public static Location resolveReturn(Location original) {
        if (original == null || original.getWorld() == null) {
            return null;
        }
        if (isSafe(original)) {
            return original;
        }
        Location top = onTop(original);
        if (top != null) {
            return top;
        }
        Location below = findBelow(original, 48);
        if (below != null) {
            return below;
        }
        return findNear(original, 8, 8);
    }

    /** Random standable spot between minDistance and maxDistance away, or null if none was found. */
    public static Location randomNearby(Location from, double minDistance, double maxDistance) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        for (int attempt = 0; attempt < 32; attempt++) {
            double angle = random.nextDouble(Math.PI * 2);
            double distance = minDistance + random.nextDouble() * Math.max(0.0, maxDistance - minDistance);
            Location candidate = from.clone().add(Math.cos(angle) * distance, 0, Math.sin(angle) * distance);
            Block base = candidate.getBlock();
            for (int step = 0; step <= 6; step++) {
                Block up = base.getRelative(0, step, 0);
                if (canStand(up)) {
                    return centered(up, from);
                }
                Block down = base.getRelative(0, -step, 0);
                if (step != 0 && canStand(down)) {
                    return centered(down, from);
                }
            }
        }
        return null;
    }
}
