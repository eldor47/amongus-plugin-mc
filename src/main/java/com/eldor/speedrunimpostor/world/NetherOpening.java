package com.eldor.speedrunimpostor.world;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.generator.structure.GeneratedStructure;
import org.bukkit.generator.structure.StructurePiece;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.BoundingBox;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * Opens up a fortress or a bastion that the Nether has swallowed. The game builds them where
 * they fall, and much of one can lie inside solid netherrack, where nobody sees it from a
 * distance. Half of the parts that lie under rock get the rock around them taken away, so that
 * the structure shows; the other half stay as they are.
 *
 * <p>It is done in the background, a couple of parts a tick, after the structure's chunks have
 * been generated: the players are minutes away from the Nether when a match begins.
 */
final class NetherOpening {
    /** What the Nether is made of, and nothing a fortress or a bastion is built of. */
    private static final Set<Material> ROCK = EnumSet.of(Material.NETHERRACK, Material.SOUL_SAND, Material.SOUL_SOIL, Material.GRAVEL,
            Material.MAGMA_BLOCK, Material.NETHER_QUARTZ_ORE, Material.NETHER_GOLD_ORE, Material.CRIMSON_NYLIUM, Material.WARPED_NYLIUM,
            Material.NETHER_WART_BLOCK, Material.WARPED_WART_BLOCK);
    private static final BlockFace[] SIDES = {BlockFace.UP, BlockFace.DOWN, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST};
    /** How much room a part gets around and above it, in blocks. */
    private static final int ROOM = 4;
    /** Nothing is taken away at or below the lava sea. */
    private static final int LOWEST = 34;
    /** The share of the parts under rock that are opened. */
    private static final double SHARE = 0.5;
    /** More chunks than this and the structure is left as it is: nothing the game builds is that large. */
    private static final int MOST_CHUNKS = 400;

    private NetherOpening() {
    }

    /** Starts the work. {@code done} is given one line for the log when it is over. */
    static void open(Plugin plugin, World world, String name, GeneratedStructure built, Random random, Consumer<String> done) {
        List<BoundingBox> parts = new ArrayList<>();
        for (StructurePiece piece : built.getPieces()) {
            parts.add(piece.getBoundingBox().clone());
        }
        BoundingBox all = built.getBoundingBox().clone().expand(ROOM + 1);
        List<int[]> chunks = new ArrayList<>();
        for (int x = (int) Math.floor(all.getMinX()) >> 4; x <= (int) Math.floor(all.getMaxX()) >> 4; x++) {
            for (int z = (int) Math.floor(all.getMinZ()) >> 4; z <= (int) Math.floor(all.getMaxZ()) >> 4; z++) {
                chunks.add(new int[] {x, z});
            }
        }
        if (parts.isEmpty() || chunks.size() > MOST_CHUNKS) {
            done.accept("Nether: the " + name + " was left as it is (" + parts.size() + " parts over " + chunks.size() + " chunks).");
            return;
        }
        List<CompletableFuture<?>> loading = new ArrayList<>();
        for (int[] at : chunks) {
            world.addPluginChunkTicket(at[0], at[1], plugin);
            loading.add(world.getChunkAtAsync(at[0], at[1]));
        }
        CompletableFuture.allOf(loading.toArray(new CompletableFuture[0])).whenComplete((ignored, error) -> Bukkit.getScheduler().runTask(plugin, () ->
                new BukkitRunnable() {
                    private int next;
                    private int buried;
                    private int opened;
                    private int blocks;

                    @Override
                    public void run() {
                        if (Bukkit.getWorld(world.getUID()) == null) {
                            cancel();
                            return;
                        }
                        for (int n = 0; n < 2 && next < parts.size(); n++, next++) {
                            BoundingBox part = parts.get(next);
                            if (!underRock(world, part)) {
                                continue;
                            }
                            buried++;
                            if (random.nextDouble() < SHARE) {
                                opened++;
                                blocks += clear(world, part, parts);
                            }
                        }
                        if (next >= parts.size()) {
                            cancel();
                            for (int[] at : chunks) {
                                world.removePluginChunkTicket(at[0], at[1], plugin);
                            }
                            done.accept("Nether: the " + name + " has " + parts.size() + " parts, " + buried + " of them under rock; " + opened
                                    + " of those were opened up (" + blocks + " blocks taken away).");
                        }
                    }
                }.runTaskTimer(plugin, 1L, 1L)));
    }

    /** True when most of what lies on top of this part is rock. */
    private static boolean underRock(World world, BoundingBox part) {
        int rock = 0;
        int looked = 0;
        int top = (int) Math.floor(part.getMaxY());
        if (top + 2 >= world.getMaxHeight()) {
            return false;
        }
        for (int i = 0; i <= 2; i++) {
            for (int j = 0; j <= 2; j++) {
                int x = (int) Math.floor(part.getMinX() + (part.getMaxX() - part.getMinX()) * i / 2.0);
                int z = (int) Math.floor(part.getMinZ() + (part.getMaxZ() - part.getMinZ()) * j / 2.0);
                for (int up = 1; up <= 2; up++) {
                    looked++;
                    rock += ROCK.contains(world.getBlockAt(x, top + up, z).getType()) ? 1 : 0;
                }
            }
        }
        return rock * 2 >= looked;
    }

    /** Takes the rock away around and above this part, outside every part of the structure and never next to lava. */
    private static int clear(World world, BoundingBox part, List<BoundingBox> parts) {
        int taken = 0;
        int fromY = Math.max((int) Math.floor(part.getMinY()) + 1, LOWEST);
        int toY = Math.min((int) Math.floor(part.getMaxY()) + ROOM + 1, world.getMaxHeight() - 8);
        for (int x = (int) Math.floor(part.getMinX()) - ROOM; x <= (int) Math.floor(part.getMaxX()) + ROOM; x++) {
            for (int z = (int) Math.floor(part.getMinZ()) - ROOM; z <= (int) Math.floor(part.getMaxZ()) + ROOM; z++) {
                for (int y = fromY; y <= toY; y++) {
                    Block block = world.getBlockAt(x, y, z);
                    if (!ROCK.contains(block.getType()) || inside(parts, x, y, z) || nextToLava(block)) {
                        continue;
                    }
                    block.setType(Material.AIR, false);
                    taken++;
                }
            }
        }
        return taken;
    }

    private static boolean inside(List<BoundingBox> parts, int x, int y, int z) {
        for (BoundingBox part : parts) {
            if (x >= Math.floor(part.getMinX()) && x <= Math.floor(part.getMaxX()) && y >= Math.floor(part.getMinY()) && y <= Math.floor(part.getMaxY())
                    && z >= Math.floor(part.getMinZ()) && z <= Math.floor(part.getMaxZ())) {
                return true;
            }
        }
        return false;
    }

    /** Rock that holds lava back stays, or the lava would run over the structure. */
    private static boolean nextToLava(Block block) {
        for (BlockFace side : SIDES) {
            if (block.getRelative(side).getType() == Material.LAVA) {
                return true;
            }
        }
        return false;
    }
}
