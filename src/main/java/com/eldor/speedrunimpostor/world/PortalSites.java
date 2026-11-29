package com.eldor.speedrunimpostor.world;

import org.bukkit.Axis;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Orientable;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.generator.structure.GeneratedStructure;
import org.bukkit.generator.structure.Structure;
import org.bukkit.generator.structure.StructurePiece;
import org.bukkit.util.BoundingBox;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiPredicate;

/**
 * Where a new portal goes for a player leaving the Nether. The game's own rule is the free spot
 * nearest to the height they left at, at any height, and that is usually a cave. This picks the
 * spot itself: in the stronghold when it is within reach, otherwise on the surface. The game is
 * then told to look in that one column only, so {@link #fits} repeats the game's own test for a
 * spot (PortalForcer.canHostFrame) and is stricter where the two could differ.
 */
final class PortalSites {
    /** Columns tried when there is no ground and the game has to build its platform. */
    private static final int PLATFORM_TRIES = 150;

    private PortalSites() {
    }

    /** The block to aim at. The game must be given no radius to look around it. */
    static Location choose(World world, Location to, Axis axis, int reach, BiPredicate<Integer, Integer> taken) {
        List<int[]> around = around(to.getBlockX(), to.getBlockZ(), reach);
        // Columns where a portal must not go (a bounty den, a site) are left out.
        around.removeIf(column -> taken.test(column[0], column[1]));
        Location spot = inStronghold(world, to, axis, reach, taken);
        if (spot == null && !around.isEmpty()) {
            spot = onSurface(world, around, axis);
        }
        if (spot == null) {
            spot = forPlatform(world, around.isEmpty() ? around(to.getBlockX(), to.getBlockZ(), 0) : around);
        }
        spot.setYaw(to.getYaw());
        spot.setPitch(to.getPitch());
        return spot;
    }

    /** Which way the portal the player is standing in faces; null when it cannot be told. */
    static Axis axisOf(Location from) {
        Block feet = from.getBlock();
        for (int[] step : new int[][] {{0, 0, 0}, {0, 1, 0}, {1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}}) {
            BlockData data = feet.getRelative(step[0], step[1], step[2]).getBlockData();
            if (data.getMaterial() == Material.NETHER_PORTAL && data instanceof Orientable portal) {
                return portal.getAxis();
            }
        }
        return null;
    }

    /** Every column within reach, nearest first. */
    private static List<int[]> around(int x, int z, int reach) {
        List<int[]> columns = new ArrayList<>();
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                columns.add(new int[] {x + dx, z + dz, dx * dx + dz * dz});
            }
        }
        columns.sort(Comparator.comparingInt(column -> column[2]));
        return columns;
    }

    /** The spot in a stronghold within reach that is nearest to where the game was aiming, or null. */
    private static Location inStronghold(World world, Location to, Axis axis, int reach, BiPredicate<Integer, Integer> taken) {
        int x = to.getBlockX();
        int z = to.getBlockZ();
        Set<BoundingBox> boxes = new HashSet<>();
        for (int cx = (x - reach) >> 4; cx <= (x + reach) >> 4; cx++) {
            for (int cz = (z - reach) >> 4; cz <= (z + reach) >> 4; cz++) {
                for (GeneratedStructure structure : world.getStructures(cx, cz, Structure.STRONGHOLD)) {
                    for (StructurePiece piece : structure.getPieces()) {
                        boxes.add(piece.getBoundingBox());
                    }
                }
            }
        }
        Location best = null;
        double nearest = Double.MAX_VALUE;
        for (BoundingBox box : boxes) {
            int x1 = Math.min((int) box.getMaxX(), x + reach);
            int z1 = Math.min((int) box.getMaxZ(), z + reach);
            // The floor is the bottom of the box, and the portal needs four blocks under the ceiling.
            int y1 = (int) box.getMaxY() - 4;
            for (int px = Math.max((int) box.getMinX(), x - reach); px <= x1; px++) {
                for (int pz = Math.max((int) box.getMinZ(), z - reach); pz <= z1; pz++) {
                    for (int py = (int) box.getMinY() + 1; py <= y1; py++) {
                        double distance = (px - x) * (px - x) + (pz - z) * (pz - z) + (py - to.getY()) * (py - to.getY());
                        if (distance < nearest && !taken.test(px, pz) && fits(world, px, py, pz, axis)) {
                            nearest = distance;
                            best = new Location(world, px + 0.5, py, pz + 0.5);
                        }
                    }
                }
            }
        }
        return best;
    }

    /** The nearest column with level ground on top and open sky for a portal, or null. */
    private static Location onSurface(World world, List<int[]> around, Axis axis) {
        for (int[] column : around) {
            int top = world.getHighestBlockYAt(column[0], column[1], HeightMap.MOTION_BLOCKING_NO_LEAVES);
            if (floor(world.getBlockAt(column[0], top, column[1])) && fits(world, column[0], top + 1, column[1], axis)) {
                return new Location(world, column[0] + 0.5, top + 1, column[1] + 0.5);
            }
        }
        return null;
    }

    /**
     * No ground within reach: open water, or nothing level. With nowhere to build, the game makes
     * its obsidian platform where it is aimed, at height 70 or above. The column must have no
     * cave under it, or the game would rather build in there.
     */
    private static Location forPlatform(World world, List<int[]> around) {
        int tries = 0;
        for (int[] column : around) {
            int top = world.getHighestBlockYAt(column[0], column[1], HeightMap.MOTION_BLOCKING_NO_LEAVES);
            if (inBorder(world, column[0], column[1]) && !airBelow(world, column[0], top, column[1])) {
                return new Location(world, column[0] + 0.5, top + 1, column[1] + 0.5);
            }
            if (++tries >= PLATFORM_TRIES) {
                break;
            }
        }
        int[] first = around.get(0);
        int top = world.getHighestBlockYAt(first[0], first[1], HeightMap.MOTION_BLOCKING_NO_LEAVES);
        return new Location(world, first[0] + 0.5, top + 1, first[1] + 0.5);
    }

    private static boolean airBelow(World world, int x, int top, int z) {
        for (int y = top - 1; y >= world.getMinHeight(); y--) {
            if (world.getBlockAt(x, y, z).getType().isAir()) {
                return true;
            }
        }
        return false;
    }

    /**
     * True when a portal can stand with its lower corner here: four blocks of floor along the
     * portal with four blocks of room above each, and the same one step in front and behind, so
     * the player can walk out. With no axis given it has to hold for both.
     */
    private static boolean fits(World world, int x, int y, int z, Axis axis) {
        if (axis == null) {
            return fits(world, x, y, z, Axis.X) && fits(world, x, y, z, Axis.Z);
        }
        if (y - 1 < world.getMinHeight() || y + 4 >= world.getMaxHeight()) {
            return false;
        }
        // Along the portal, and across it (the game's "clockwise" of east is south, of south is west).
        int ax = axis == Axis.X ? 1 : 0;
        int az = axis == Axis.X ? 0 : 1;
        int cx = axis == Axis.X ? 0 : -1;
        int cz = axis == Axis.X ? 1 : 0;
        for (int depth = -1; depth <= 1; depth++) {
            for (int along = -1; along <= 2; along++) {
                int bx = x + ax * along + cx * depth;
                int bz = z + az * along + cz * depth;
                if (!inBorder(world, bx, bz) || !floor(world.getBlockAt(bx, y - 1, bz))) {
                    return false;
                }
                for (int up = 0; up <= 3; up++) {
                    if (!free(world.getBlockAt(bx, y + up, bz))) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private static boolean inBorder(World world, int x, int z) {
        return world.getWorldBorder().isInside(new Location(world, x + 0.5, 0, z + 0.5));
    }

    /** A full block the game is sure to accept under a portal. */
    private static boolean floor(Block block) {
        Material type = block.getType();
        return type.isOccluding() || Tag.ICE.isTagged(type);
    }

    /** Air, or something the game replaces without asking (grass, snow), and no water in it. */
    private static boolean free(Block block) {
        if (block.getType().isAir()) {
            return true;
        }
        return block.isReplaceable() && !block.isLiquid()
                && !(block.getBlockData() instanceof Waterlogged)
                && block.getType() != Material.SEAGRASS && block.getType() != Material.TALL_SEAGRASS;
    }
}
