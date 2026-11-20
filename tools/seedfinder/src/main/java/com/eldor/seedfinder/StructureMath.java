package com.eldor.seedfinder;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Where the game tries to put structures, worked out from the seed alone.
 *
 * <p>The numbers are the 26.3 structure sets (data/minecraft/worldgen/structure_set in the server
 * jar). A structure set divides the world into square regions of {@code spacing} chunks and tries
 * one structure per region. Whether the attempt succeeds depends on the biome, which only the
 * game itself can say, so every spot found here is confirmed on the server afterwards.
 */
final class StructureMath {

    /** Only the low 48 bits of a seed decide where structures are tried. */
    static final long LOW_48 = (1L << 48) - 1;

    record Spread(String name, int salt, int spacing, int separation, List<String> structures) {
    }

    static final Spread VILLAGE = new Spread("village", 10387312, 34, 8, List.of(
            "village_plains", "village_desert", "village_savanna", "village_snowy", "village_taiga"));
    static final Spread SHIPWRECK = new Spread("shipwreck", 165745295, 24, 4, List.of(
            "shipwreck", "shipwreck_beached"));
    static final Spread ABANDONED_CAMP = new Spread("abandoned_camp", 91231127, 37, 8, List.of(
            "abandoned_camp_bamboo_jungle", "abandoned_camp_birch_forest", "abandoned_camp_cherry_grove",
            "abandoned_camp_dappled_forest", "abandoned_camp_flower_forest", "abandoned_camp_forest",
            "abandoned_camp_meadow", "abandoned_camp_old_growth_pine_taiga", "abandoned_camp_old_growth_birch_forest",
            "abandoned_camp_old_growth_spruce_taiga", "abandoned_camp_pale_garden", "abandoned_camp_savanna",
            "abandoned_camp_snowy_taiga", "abandoned_camp_sparse_jungle", "abandoned_camp_swamp",
            "abandoned_camp_taiga", "abandoned_camp_windswept_forest", "abandoned_camp_wooded_badlands"));
    static final Spread RUINED_PORTAL = new Spread("ruined_portal", 34222645, 40, 15, List.of(
            "ruined_portal", "ruined_portal_desert", "ruined_portal_jungle", "ruined_portal_swamp",
            "ruined_portal_mountain", "ruined_portal_ocean"));
    static final Spread DESERT_PYRAMID = new Spread("desert_pyramid", 14357617, 32, 8, List.of("desert_pyramid"));
    /** Fortresses (weight 2) and bastions (weight 3) share one set in the Nether. */
    static final Spread NETHER_COMPLEX = new Spread("nether_complex", 30084232, 27, 4, List.of(
            "fortress", "bastion_remnant"));

    static final List<Spread> OVERWORLD = List.of(VILLAGE, SHIPWRECK, ABANDONED_CAMP, RUINED_PORTAL, DESERT_PYRAMID);

    static Spread overworldSet(String name) {
        for (Spread spread : OVERWORLD) {
            if (spread.name.equalsIgnoreCase(name)) {
                return spread;
            }
        }
        return null;
    }

    /** A chunk where a structure is tried. Distances are measured to the middle of the chunk. */
    record Spot(int chunkX, int chunkZ) {
        int blockX() {
            return chunkX * 16 + 8;
        }

        int blockZ() {
            return chunkZ * 16 + 8;
        }

        double distance(double x, double z) {
            return Math.hypot(blockX() - x, blockZ() - z);
        }
    }

    /** A bastion and a fortress near it. */
    record NetherPair(Spot bastion, double bastionDistance, Spot fortress, double fortressDistance) {
    }

    /** The same generator as java.util.Random, which is what the game uses for structure placement. */
    private static final class Lcg {
        private static final long MULTIPLIER = 0x5DEECE66DL;
        private long state;

        void setSeed(long seed) {
            state = (seed ^ MULTIPLIER) & LOW_48;
        }

        int next(int bits) {
            state = (state * MULTIPLIER + 0xBL) & LOW_48;
            return (int) (state >>> (48 - bits));
        }

        int nextInt(int bound) {
            if ((bound & (bound - 1)) == 0) {
                return (int) ((long) bound * (long) next(31) >> 31);
            }
            int raw;
            int value;
            do {
                raw = next(31);
                value = raw % bound;
            } while (raw - value + (bound - 1) < 0);
            return value;
        }

        long nextLong() {
            int high = next(32);
            int low = next(32);
            return ((long) high << 32) + low;
        }
    }

    /** The one chunk in a region where the set tries a structure. */
    static Spot potential(long seed, Spread spread, int regionX, int regionZ) {
        Lcg random = new Lcg();
        random.setSeed(regionX * 341873128712L + regionZ * 132897987541L + seed + spread.salt);
        int range = spread.spacing - spread.separation;
        int x = random.nextInt(range);
        int z = random.nextInt(range);
        return new Spot(regionX * spread.spacing + x, regionZ * spread.spacing + z);
    }

    /** Every spot of a set within {@code radius} blocks of a point. */
    static List<Spot> near(long seed, Spread spread, double x, double z, double radius) {
        int minRegionX = Math.floorDiv((int) Math.floor((x - radius) / 16.0), spread.spacing);
        int maxRegionX = Math.floorDiv((int) Math.floor((x + radius) / 16.0), spread.spacing);
        int minRegionZ = Math.floorDiv((int) Math.floor((z - radius) / 16.0), spread.spacing);
        int maxRegionZ = Math.floorDiv((int) Math.floor((z + radius) / 16.0), spread.spacing);
        List<Spot> spots = new ArrayList<>(2);
        for (int regionX = minRegionX; regionX <= maxRegionX; regionX++) {
            for (int regionZ = minRegionZ; regionZ <= maxRegionZ; regionZ++) {
                Spot spot = potential(seed, spread, regionX, regionZ);
                if (spot.distance(x, z) <= radius) {
                    spots.add(spot);
                }
            }
        }
        return spots;
    }

    /**
     * Which of the two Nether structures the game picks first for a chunk: true for a fortress.
     * A bastion that lands in basalt deltas cannot be built and becomes a fortress instead; that
     * needs the biome, so it is left to the server check.
     */
    static boolean fortressPicked(long seed, Spot spot) {
        Lcg random = new Lcg();
        random.setSeed(seed);
        long a = random.nextLong();
        long b = random.nextLong();
        random.setSeed((long) spot.chunkX * a ^ (long) spot.chunkZ * b ^ seed);
        return random.nextInt(5) < 2;
    }

    /** Bastions within reach of a portal exit that have a fortress within reach, nearest first. */
    static List<NetherPair> netherPairs(long seed, double portalX, double portalZ, double bastionMax, double fortressMax) {
        List<NetherPair> pairs = new ArrayList<>(2);
        for (Spot bastion : near(seed, NETHER_COMPLEX, portalX, portalZ, bastionMax)) {
            if (fortressPicked(seed, bastion)) {
                continue;
            }
            for (Spot fortress : near(seed, NETHER_COMPLEX, bastion.blockX(), bastion.blockZ(), fortressMax)) {
                if (fortressPicked(seed, fortress)) {
                    pairs.add(new NetherPair(bastion, bastion.distance(portalX, portalZ),
                            fortress, fortress.distance(bastion.blockX(), bastion.blockZ())));
                }
            }
        }
        pairs.sort(Comparator.comparingDouble(NetherPair::bastionDistance).thenComparingDouble(NetherPair::fortressDistance));
        return pairs;
    }

    /** The cheap first pass: would this layout do if the world spawn were at 0, 0? */
    static boolean promising(long seed, Criteria criteria) {
        if (netherPairs(seed, 0, 0, criteria.bastionMax(), criteria.fortressMax()).isEmpty()) {
            return false;
        }
        for (Spread spread : criteria.ironSets()) {
            if (!near(seed, spread, 0, 0, criteria.ironMax()).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private StructureMath() {
    }
}
