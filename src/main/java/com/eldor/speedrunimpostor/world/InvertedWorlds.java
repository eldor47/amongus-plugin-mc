package com.eldor.speedrunimpostor.world;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import org.bukkit.Bukkit;
import org.bukkit.ChunkSnapshot;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.generator.structure.Structure;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import com.eldor.speedrunimpostor.util.SafeLocations;

import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Constructor;
import static java.lang.constant.ConstantDescs.CD_Object;
import static java.lang.constant.ConstantDescs.CD_void;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.TreeSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import org.bukkit.Chunk;

/**
 * Opt-in, per-match world generation. The datapack uses distinct biome and noise-setting keys
 * so the server's usual preset and existing lobby remain untouched.
 *
 * Paper 26.3 reads a dimension's saved world_gen_settings.dat before choosing its generator.
 * Paper API does not currently expose this choice of preset. Keep that small implementation
 * dependency here and resolve it lazily, so ordinary matches still work even if a future
 * server update changes these internals. This also keeps the project's existing Maven
 * paper-api dependency; no server jar is shipped or required at build time.
 */
public final class InvertedWorlds {
    public static final String OPTION = "world.inverted-world-mode";
    private InvertedWorlds() {}

    public static boolean supportedVersion() {
        return Bukkit.getMinecraftVersion().equals("26.3");
    }

    public static boolean requested(SpeedrunImpostorPlugin plugin) {
        return supportedVersion() && plugin.getConfig().getBoolean(OPTION, false);
    }

    public static boolean enabled(SpeedrunImpostorPlugin plugin) {
        return plugin.settings().freshWorld && requested(plugin);
    }

    public static boolean isInvertedName(String name) {
        return name.startsWith(MatchWorlds.PREFIX + "inv_");
    }

    public static boolean isInverted(World world) {
        return world != null && isInvertedName(world.getName());
    }

    public static Structure structure(String name) {
        return RegistryAccess.registryAccess().getRegistry(RegistryKey.STRUCTURE)
                .get(new NamespacedKey(name.equals("stronghold") ? "minecraft" : "inverted", name));
    }

    /** Require the current swapped registries and balanced structure sets after restart. */
    public static boolean available() {
        return supportedVersion() && Registry.BIOME.get(new NamespacedKey("inverted", "plains")) != null
                && Registry.BIOME.get(new NamespacedKey("inverted", "nether_wastes")) != null
                && structure("village_plains") != null
                && RegistryAccess.registryAccess().getRegistry(RegistryKey.STRUCTURE)
                .get(new NamespacedKey("inverted", "stronghold")) == null
                && currentRegistriesLoaded();
    }

    private static boolean currentRegistriesLoaded() {
        try {
            Object server = staticCall("net.minecraft.server.MinecraftServer", "getServer");
            Object access = call(server, "registryAccess");
            Object first = value(access, "DIMENSION_TYPE", key("DIMENSION_TYPE", "inverted", "overworld"));
            Object second = value(access, "DIMENSION_TYPE", key("DIMENSION_TYPE", "inverted", "the_nether"));
            // Structure spacing changed in V14: never run the new spawn selection with the old grids.
            Object bastions = value(access, "STRUCTURE_SET", key("STRUCTURE_SET", "inverted", "bastions"));
            Object fortresses = value(access, "STRUCTURE_SET", key("STRUCTURE_SET", "inverted", "nether_complexes"));
            if ((int) call(call(bastions, "placement"), "spacing") != 20
                    || (int) call(call(fortresses, "placement"), "spacing") != 24) return false;
            // V15 adds the warped groves of the open wastes. Reject the old
            // V14 generation registries until the automatic datapack restart.
            value(access, "PLACED_FEATURE", key("PLACED_FEATURE", "inverted", "wastes_warped_trees"));
            // V16 adds a dedicated crimson-forest wood feature; reject stale V15 registries.
            value(access, "PLACED_FEATURE", key("PLACED_FEATURE", "inverted", "crimson_forest_trees"));
            return ((Number) call(first, "coordinateScale")).doubleValue() == 8.0
                    && ((Number) call(second, "coordinateScale")).doubleValue() == 1.0;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    /** Paper computes the vanilla portal search using the destination's environment
     * rather than its coordinate scale. Respect the source world's Paper setting
     * when correcting the search radius for return travel to the inverted start. */
    public static int portalSearchRadius(World from, World to, int radius) {
        try {
            Object config = call(call(from, "getHandle"), "paperConfig");
            Object environment = config.getClass().getField("environment").get(config);
            boolean scaled = environment.getClass().getField("portalSearchVanillaDimensionScaling")
                    .getBoolean(environment);
            return scaled ? (int) (radius / to.getCoordinateScale()) : radius;
        } catch (ReflectiveOperationException | RuntimeException e) {
            // The coordinate transformation is handled by Minecraft regardless;
            // retain Paper's event radius if its optional setting cannot be read.
            return radius;
        }
    }

    /**
     * Paper normally filters out ring starts outside the border before choosing
     * the closest stronghold. Opt out only in the inverted eye-throwing realm.
     * This preserves the natural nearest target and its triangulation angle.
     */
    static void allowNaturalEyeTargets(World world) {
        if (!isInverted(world) || world.getEnvironment() != World.Environment.NETHER) return;
        try {
            Object config = call(call(world, "getHandle"), "paperConfig");
            Object environment = config.getClass().getField("environment").get(config);
            environment.getClass().getField("locateStructuresOutsideWorldBorder").setBoolean(environment, true);
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new IllegalStateException("Could not enable natural inverted stronghold searches", e);
        }
    }

    /** Same tag, search radius and unexplored flag as Minecraft's EnderEyeItem. */
    static Location naturalEyeTarget(Location origin) {
        try {
            World world = origin.getWorld();
            Object level = call(world, "getHandle");
            Object tag = field("net.minecraft.tags.StructureTags", "EYE_OF_ENDER_LOCATED");
            Object pos = make("net.minecraft.core.BlockPos", origin.getBlockX(), origin.getBlockY(), origin.getBlockZ());
            Object target = call(level, "findNearestMapStructure", tag, pos, 100, false);
            if (target == null) return null;
            return new Location(world, (int) call(target, "getX"), (int) call(target, "getY"),
                    (int) call(target, "getZ"));
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new IllegalStateException("Could not resolve the natural eye target", e);
        }
    }

    /** Read the complete native stronghold start, not just its locate coordinate. */
    static StructureFootprint strongholdFootprint(Location target) {
        try {
            World world = target.getWorld();
            Object level = call(world, "getHandle");
            Object access = call(level, "registryAccess");
            Object structure = value(access, "STRUCTURE", key("STRUCTURE", "minecraft", "stronghold"));
            Object chunks = call(level, "getChunkSource");
            Object status = field("net.minecraft.world.level.chunk.status.ChunkStatus", "STRUCTURE_STARTS");
            Object chunk = call(chunks, "getChunk", target.getBlockX() >> 4, target.getBlockZ() >> 4, status, true);
            Object start = call(chunk, "getStartForStructure", structure);
            if (start == null || !(boolean) call(start, "isValid")) {
                throw new IllegalStateException("Eye target is not a verified stronghold start");
            }
            return footprint(world, start);
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new IllegalStateException("Could not verify the entire eye-target stronghold", e);
        }
    }

    /** Whole native structure footprint. Bounds include every structure piece;
     * max edges are exclusive, so the outermost block is fully inside. */
    record StructureFootprint(Location center, double minX, double minZ, double maxX, double maxZ) {
        /** Horizontal distance to the nearest boundary, zero anywhere inside the footprint. */
        double clearance(Location origin) {
            return Math.hypot(Math.max(0, Math.max(minX - origin.getX(), origin.getX() - maxX)),
                    Math.max(0, Math.max(minZ - origin.getZ(), origin.getZ() - maxZ)));
        }
        double radiusFrom(Location origin) {
            return Math.max(Math.max(Math.abs(minX - origin.getX()), Math.abs(maxX - origin.getX())),
                    Math.max(Math.abs(minZ - origin.getZ()), Math.abs(maxZ - origin.getZ())));
        }
    }

    record Objectives(List<StructureFootprint> bastions, List<StructureFootprint> fortresses) {}

    // Leave room for spawnPoint's eight-block square fallback and half-block
    // centering. Even that fallback will be at least 100 blocks from a structure.
    private static final int MIN_START_CLEARANCE = 114;
    static final int ORIGIN_CLEARANCE = 100;
    private static final int PREFERRED_CLEARANCE = 140;
    private static final int FOOTPRINT_EXTENT = 256;

    /**
     * Keep a safe, wooded spawn near the origin where possible, with a genuine
     * walk to the nearest bastion AND fortress. Use full native footprints rather
     * than locate coordinates, which may be on the other side of a long bridge.
     * Never move structures, alter the seed, or change the portal transform.
     */
    /** A genuinely unsuitable seed or exhausted bounded search, not a server/configuration error. */
    static final class SeedRejected extends IllegalStateException {
        SeedRejected(String message) { super(message); }
    }

    /** Cooperative yield on the main thread; the search state is retained. */
    private static final class SearchYield extends RuntimeException {
        SearchYield() { super(null, null, false, false); }
    }

    private record ScanKey(int x, int z, String set, int limit) {}
    private record StructureKey(String type, int x, int z) {}
    private record AreaKey(int x, int z, int radius) {}

    /**
     * One search belongs to one attempt and runs on the server thread. Full
     * terrain requests use Paper's async API; only examine loaded chunks.
     * Structure-start status has no Bukkit async API, so check its slice
     * before each native load. A single native call may overrun a slice.
     */
    static final class StartSearch implements AutoCloseable {
        private static final long SLICE_NS = 25_000_000L;
        private static final long TOTAL_NS = 90_000_000_000L;
        private final SpeedrunImpostorPlugin plugin;
        private final World world;
        private final Location initial;
        private final long deadline = System.nanoTime() + TOTAL_NS;
        private long slice;
        private int structureLoads, terrainRequests, candidates;
        private final Map<ScanKey, List<StructureFootprint>> scans = new HashMap<>();
        private final Map<StructureKey, Optional<StructureFootprint>> structures = new HashMap<>();
        private final Map<AreaKey, AreaSearch> areas = new HashMap<>();
        private final Map<Long, List<Location>> woodByChunk = new HashMap<>();
        private final Map<Long, Boolean> oceanChunks = new HashMap<>();
        private final Map<Long, Integer> woodAt = new HashMap<>();
        private final Set<Long> tickets = new HashSet<>();
        private final Set<Long> ownedTickets = new HashSet<>();
        private CompletableFuture<Chunk> loading;
        private long loadingKey;
        private Location woodedClimate;
        private boolean climateChecked;
        private int climateRing, climateIndex;
        private boolean closed;

        StartSearch(SpeedrunImpostorPlugin plugin, World world) {
            this.plugin = plugin;
            this.world = world;
            this.initial = world.getSpawnLocation();
        }

        /** null means more work remains; callers schedule another tick. */
        Objectives poll() {
            if (closed) throw new IllegalStateException("Inverted start search is closed");
            slice = System.nanoTime() + SLICE_NS;
            try {
                return settleStart(this);
            } catch (SearchYield e) {
                return null;
            }
        }

        private void check() {
            if (System.nanoTime() >= deadline) throw exhausted("90-second search deadline");
            if (System.nanoTime() >= slice) throw new SearchYield();
        }

        private SeedRejected exhausted(String reason) {
            return new SeedRejected("Inverted spawn search reached its " + reason + "; try another seed.");
        }

        private void structureLoad() {
            check();
            if (++structureLoads > 512) throw exhausted("512 structure-start limit");
        }

        private void candidate() {
            check();
            if (++candidates > 3072) throw exhausted("3072 terrain-candidate limit");
        }

        /** Pin only the chunks this search uses, and release every ticket on completion/failure. */
        private void terrain(int cx, int cz) {
            long key = chunkKey(cx, cz);
            if (tickets.contains(key)) return;
            check();
            if (loading != null) {
                if (!loading.isDone()) throw new SearchYield();
                Chunk chunk = loading.join();
                loading = null;
                if (world.isChunkLoaded(chunk.getX(), chunk.getZ())) {
                    if (world.addPluginChunkTicket(chunk.getX(), chunk.getZ(), plugin)) ownedTickets.add(loadingKey);
                    tickets.add(loadingKey);
                }
                if (tickets.contains(key)) return;
            }
            if (tickets.size() >= 384) throw exhausted("384 terrain-chunk limit");
            if (world.isChunkLoaded(cx, cz)) {
                if (world.addPluginChunkTicket(cx, cz, plugin)) ownedTickets.add(key);
                tickets.add(key);
                return;
            }
            if (++terrainRequests > 384) throw exhausted("384 terrain-chunk request limit");
            loadingKey = key;
            loading = world.getChunkAtAsync(cx, cz, true);
            throw new SearchYield();
        }

        private void terrainAt(int x, int z) { terrain(x >> 4, z >> 4); }

        /** Bounded, incremental climate probe. Avoid a single huge locateBiome call. */
        private Location woodedClimate() {
            if (climateChecked) return woodedClimate;
            Set<String> woods = Set.of("plains", "sunflower_plains", "forest", "birch_forest",
                    "flower_forest", "dark_forest", "taiga", "savanna", "jungle", "meadow",
                    "pale_garden", "old_growth_pine_taiga", "old_growth_spruce_taiga", "cherry_grove");
            for (; climateRing <= 32; climateRing++, climateIndex = 0) {
                int r = climateRing, side = 2 * r + 1;
                for (; climateIndex < side * side; climateIndex++) {
                    check();
                    int dx = climateIndex / side - r, dz = climateIndex % side - r;
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    int x = dx * 64, z = dz * 64;
                    if (woods.contains(world.getComputedBiome(x, 64, z).getKey().getKey())) {
                        climateChecked = true;
                        return woodedClimate = new Location(world, x, 64, z);
                    }
                }
            }
            climateChecked = true;
            return null;
        }

        @Override public void close() {
            if (closed) return;
            closed = true;
            // Do not cancel Paper's shared chunk future; no ticket is added after close.
            for (long key : ownedTickets) world.removePluginChunkTicket((int) (key >> 32), (int) key, plugin);
            ownedTickets.clear();
            tickets.clear();
        }
    }

    private static long chunkKey(int x, int z) { return ((long) x << 32) ^ (z & 0xffffffffL); }

    private static Objectives settleStart(StartSearch search) {
        World world = search.world;
        Location initial = search.initial;
        Location origin = new Location(world, 0.5, 64, 0.5);
        // A previously generated chunk or unexpected generator must not bypass
        // the origin guard. Check real starts, not predicted placement cells.
        Location zero = new Location(world, 0, 64, 0);
        var originBastions = nearbyStructures(search, zero, "bastions", "bastion_remnant", Integer.MAX_VALUE, FOOTPRINT_EXTENT, 512);
        var originFortresses = nearbyStructures(search, zero, "nether_complexes", "fortress", Integer.MAX_VALUE, FOOTPRINT_EXTENT, 512);
        if (Math.min(clearance(zero, originBastions), clearance(zero, originFortresses)) < ORIGIN_CLEARANCE) {
            throw new SeedRejected("A generated inverted structure intersects the protected origin; try another seed.");
        }
        Start best = searchArea(search, origin, 6);
        if (best == null) best = searchArea(search, origin, 10);

        // A lava ocean or barren climate can surround the origin. Try the
        // nearest fungus-bearing climate and then the generator's original spawn.
        if (best == null) {
            Location nearest = search.woodedClimate();
            if (nearest != null) best = searchArea(search, nearest, 8);
            if (best == null) best = searchArea(search, initial, 8);
        }
        if (best == null) {
            throw new SeedRejected("No safe wooded spawn with at least 100 blocks of structure clearance found. Try a different seed.");
        }
        // Verify the block-rounded spawn before publishing it. A yielded
        // search must not mutate the world's spawn on every tick.
        Location at = best.at().getBlock().getLocation();
        List<StructureFootprint> bastions = nearbyStructures(search, at, "bastions", "bastion_remnant", Integer.MAX_VALUE, FOOTPRINT_EXTENT, 1024);
        List<StructureFootprint> fortresses = nearbyStructures(search, at, "nether_complexes", "fortress", Integer.MAX_VALUE, FOOTPRINT_EXTENT, 1024);
        requireStructures(bastions, 2, "bastion");
        requireStructures(fortresses, 1, "fortress");
        double bastionClearance = clearance(at, bastions), fortressClearance = clearance(at, fortresses);
        if (Math.min(bastionClearance, fortressClearance) < MIN_START_CLEARANCE) {
            throw new SeedRejected("Inverted spawn too close to a verified structure; try another seed.");
        }
        // Keep two bastions and one fortress as required objectives. Include the
        // optional third/second only if already within the preferred range.
        // The border still includes any additional fortress it intersects.
        bastions = objectives(at, bastions, 2);
        fortresses = objectives(at, fortresses, 1);
        search.check();
        world.setSpawnLocation(best.at());
        Bukkit.getLogger().info("[SpeedrunImpostor] Inverted start: " + at.getBlockX() + ", " + at.getBlockZ()
                + " (" + Math.round(flat(at, origin)) + " from origin; natural wood " + Math.round(best.wood())
                + " safe walking steps; nearest bastion edge " + Math.round(bastionClearance) + " blocks; nearest fortress edge "
                + Math.round(fortressClearance) + " blocks). A portal here aims near "
                + Math.round(at.getX() * 8) + ", " + Math.round(at.getZ() * 8) + ".");
        logStructures(at, bastions, 3, "bastions");
        logStructures(at, fortresses, 2, "fortresses");
        return new Objectives(bastions, fortresses);
    }

    private static List<StructureFootprint> objectives(Location at, List<StructureFootprint> starts, int required) {
        int count = required;
        if (starts.size() > required && flat(at, starts.get(required).center()) <= 512) count++;
        return List.copyOf(starts.subList(0, count));
    }

    private static double clearance(Location at, List<StructureFootprint> structures) {
        double distance = Double.POSITIVE_INFINITY;
        for (var structure : structures) distance = Math.min(distance, structure.clearance(at));
        return distance;
    }

    /** All starts that could approach any candidate in the search area.
     * Radius <= 10 chunks; even at the far corner the 768-block scan covers the
     * minimum clearance plus the entire native structure reach. */
    private static Start searchArea(StartSearch search, Location center, int radius) {
        var key = new AreaKey(center.getBlockX(), center.getBlockZ(), radius);
        AreaSearch area = search.areas.get(key);
        if (area == null) {
            var bastions = nearbyStructures(search, center, "bastions", "bastion_remnant", Integer.MAX_VALUE, FOOTPRINT_EXTENT, 768);
            var fortresses = nearbyStructures(search, center, "nether_complexes", "fortress", Integer.MAX_VALUE, FOOTPRINT_EXTENT, 768);
            area = new AreaSearch(center, radius, bastions, fortresses);
            search.areas.put(key, area);
        }
        return area.advance(search);
    }

    private static void requireStructures(List<?> found, int minimum, String name) {
        if (found.size() < minimum) {
            throw new SeedRejected("Only " + found.size() + " natural " + name
                    + " start(s) found within 1024 blocks of the inverted spawn (need " + minimum + "); try another seed.");
        }
    }

    private static void logStructures(Location at, List<StructureFootprint> found, int preferred, String name) {
        long close = found.stream().filter(pos -> flat(at, pos.center()) <= 512).count();
        Bukkit.getLogger().info("[SpeedrunImpostor] Inverted start: " + found.size()
                + " verified " + name + ", distances " + found.stream().map(b -> distanceText(at, b.center())).toList()
                + " (" + close + "/" + preferred + " within the preferred 512-block range).");
    }

    /**
     * Verify the actual structure starts, rather than counting possible biome/grid
     * locations. We inspect only candidate chunks of the specified independent
     * set, at STRUCTURE_STARTS status (not full terrain generation). All returned
     * starts are genuine, seed-generated, and distinct. Return the nearest desired
     * number, or every start within the scan limit for spawn clearance checks.
     */
    private static List<StructureFootprint> nearbyStructures(StartSearch search, Location spawn, String setName, String structureName,
                                                   int desired, int extent, int limit) {
        ScanKey scanKey = new ScanKey(spawn.getBlockX(), spawn.getBlockZ(), setName, limit);
        var cached = search.scans.get(scanKey);
        if (cached != null) return cached;
        World world = spawn.getWorld();
        try {
            Object level = call(world, "getHandle");
            Object access = call(level, "registryAccess");
            Object setKey = key("STRUCTURE_SET", "inverted", setName);
            Object placement = call(value(access, "STRUCTURE_SET", setKey), "placement");
            Object structure = value(access, "STRUCTURE", key("STRUCTURE", "inverted", structureName));
            Object chunks = call(level, "getChunkSource");
            Object state = call(chunks, "getGeneratorState");
            Object status = field("net.minecraft.world.level.chunk.status.ChunkStatus", "STRUCTURE_STARTS");
            int spacing = (int) call(placement, "spacing");
            // The bounding-box centre can be slightly away from the start chunk.
            int reach = (limit + extent) / 16 + 1;
            int cx = spawn.getBlockX() >> 4, cz = spawn.getBlockZ() >> 4;
            List<Location> candidates = new ArrayList<>();
            for (int gx = Math.floorDiv(cx - reach, spacing); gx <= Math.floorDiv(cx + reach, spacing); gx++) {
                for (int gz = Math.floorDiv(cz - reach, spacing); gz <= Math.floorDiv(cz + reach, spacing); gz++) {
                    Object pos = call(placement, "getPotentialStructureChunk", world.getSeed(), gx * spacing, gz * spacing);
                    int x = (int) call(pos, "x"), z = (int) call(pos, "z");
                    Location center = new Location(world, x * 16 + 8, 64, z * 16 + 8);
                    if (flat(spawn, center) <= limit + extent
                            && (boolean) call(placement, "isStructureChunk", state, x, z, setKey)) {
                        candidates.add(center);
                    }
                }
            }
            candidates.sort(Comparator.comparingDouble(at -> flat(spawn, at)));
            List<StructureFootprint> found = new ArrayList<>();
            for (Location candidate : candidates) {
                // Once enough centres are found, only check candidates that could
                // be closer than the last result, allowing the structure's extent.
                if (found.size() >= desired
                        && flat(spawn, candidate) > flat(spawn, found.get(desired - 1).center()) + extent) break;
                int x = candidate.getBlockX() >> 4, z = candidate.getBlockZ() >> 4;
                var structureKey = new StructureKey(structureName, x, z);
                var cachedStart = search.structures.get(structureKey);
                if (cachedStart == null) {
                    search.structureLoad();
                    Object chunk = call(chunks, "getChunk", x, z, status, true);
                    Object start = call(chunk, "getStartForStructure", structure);
                    cachedStart = Optional.ofNullable(start != null && (boolean) call(start, "isValid") ? footprint(world, start) : null);
                    search.structures.put(structureKey, cachedStart);
                }
                if (cachedStart.isEmpty()) continue;
                StructureFootprint footprint = cachedStart.get();
                if (flat(spawn, footprint.center()) <= limit) {
                    found.add(footprint);
                    found.sort(Comparator.comparingDouble(b -> flat(spawn, b.center())));
                    if (found.size() > desired) found.remove(desired);
                }
            }
            var result = List.copyOf(found);
            search.scans.put(scanKey, result);
            return result;
        } catch (SearchYield | SeedRejected e) {
            throw e;
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new IllegalStateException("Could not verify natural inverted " + structureName + " starts", e);
        }
    }

    /** Square border whose whole original playable area is retained. */
    record FortressBorder(double minX, double minZ, double maxX, double maxZ) {
        double size() { return maxX - minX; }
        double centerX() { return (minX + maxX) / 2; }
        double centerZ() { return (minZ + maxZ) / 2; }
    }

    /**
     * Find a square that contains the initial square and never cuts a fortress.
     * We need not keep spawn at the exact center: a symmetric expansion can
     * repeatedly cut another fortress on the opposite side. All initial land is
     * retained, so any fortress intersecting that land must also be retained.
     * Search actual starts, not potential structure positions. A 256-block
     * candidate buffer exceeds the vanilla fortress piece reach.
     */
    static FortressBorder completeFortressBorder(Location spawn, double initialWidth) {
        return completeFortressBorder(spawn, initialWidth, System.nanoTime() + 2_000_000_000L);
    }

    static FortressBorder completeFortressBorder(Location spawn, double initialWidth, long deadline) {
        double half = Math.ceil(initialWidth) / 2;
        return completeFortressBorder(spawn, new FortressBorder(spawn.getX() - half, spawn.getZ() - half,
                spawn.getX() + half, spawn.getZ() + half), deadline, 4);
    }

    /** The required bounds may be a rectangle when adding a newly discovered stronghold.
     * Every previously playable block and the new objective must remain inside the result. */
    static FortressBorder completeFortressBorder(Location spawn, FortressBorder required) {
        // The live eye-throw path must not monopolize the server tick on a
        // pathological chain of fortresses. Retain the old borders on exhaustion.
        return completeFortressBorder(spawn, required, System.nanoTime() + 2_000_000_000L, 1);
    }

    private static FortressBorder completeFortressBorder(Location spawn, FortressBorder required, long deadline, int widthStep) {
        final int buffer = 256;
        final int maxStarts = 256;
        World world = spawn.getWorld();
        try {
            Object level = call(world, "getHandle");
            Object access = call(level, "registryAccess");
            Object setKey = key("STRUCTURE_SET", "inverted", "nether_complexes");
            Object placement = call(value(access, "STRUCTURE_SET", setKey), "placement");
            Object structure = value(access, "STRUCTURE", key("STRUCTURE", "inverted", "fortress"));
            Object chunks = call(level, "getChunkSource");
            Object state = call(chunks, "getGeneratorState");
            Object status = field("net.minecraft.world.level.chunk.status.ChunkStatus", "STRUCTURE_STARTS");
            int spacing = (int) call(placement, "spacing");
            Map<Long, Optional<StructureFootprint>> checked = new HashMap<>();
            int left = (int) Math.floor(required.minX()), right = (int) Math.ceil(required.maxX());
            int top = (int) Math.floor(required.minZ()), bottom = (int) Math.ceil(required.maxZ());
            int base = Math.max(right - left, bottom - top);
            int firstWidth = base;
            for (int extension : new int[]{256, 512, 1024, 2048, 4096}) {
                if (base + extension > 32768) return null;
                // A rectangular requirement may need extra growth even at base width.
                // Scan the union of all possible squares, including the short axis.
                int xGrowth = base + extension - (right - left);
                int zGrowth = base + extension - (bottom - top);
                int minX = Math.floorDiv((left - xGrowth - buffer) >> 4, spacing);
                int maxX = Math.floorDiv((right + xGrowth + buffer) >> 4, spacing);
                int minZ = Math.floorDiv((top - zGrowth - buffer) >> 4, spacing);
                int maxZ = Math.floorDiv((bottom + zGrowth + buffer) >> 4, spacing);
                for (int gx = minX; gx <= maxX; gx++) {
                    for (int gz = minZ; gz <= maxZ; gz++) {
                        if (System.nanoTime() > deadline) return null;
                        Object pos = call(placement, "getPotentialStructureChunk", world.getSeed(), gx * spacing, gz * spacing);
                        int x = (int) call(pos, "x"), z = (int) call(pos, "z");
                        int px = x * 16 + 8, pz = z * 16 + 8;
                        // Starts deep inside the required rectangle cannot possibly
                        // be clipped by a square containing that rectangle.
                        if (px > left + buffer && px < right - buffer && pz > top + buffer && pz < bottom - buffer) continue;
                        long chunkKey = ((long) x << 32) ^ (z & 0xffffffffL);
                        if (checked.containsKey(chunkKey)) continue;
                        if (checked.size() >= maxStarts) return null;
                        StructureFootprint found = null;
                        if ((boolean) call(placement, "isStructureChunk", state, x, z, setKey)) {
                            Object chunk = call(chunks, "getChunk", x, z, status, true);
                            Object start = call(chunk, "getStartForStructure", structure);
                            if (start != null && (boolean) call(start, "isValid")) found = footprint(world, start);
                        }
                        checked.put(chunkKey, Optional.ofNullable(found));
                    }
                }
                List<StructureFootprint> starts = checked.values().stream().flatMap(Optional::stream).toList();
                // At each width consider all distinct horizontal intersections.
                // At runtime a one-block width step finds narrow gaps in dense layouts.
                for (int width = firstWidth; width <= base + extension; width += widthStep) {
                    if (System.nanoTime() > deadline) return null;
                    FortressBorder border = safeSquare(spawn, left, top, right, bottom, width, starts, deadline);
                    if (border != null && System.nanoTime() <= deadline) {
                        Bukkit.getLogger().info("[SpeedrunImpostor] Inverted fortress border: checked "
                                + checked.size() + " candidate starts; widened by " + (width - base)
                                + " blocks; no clipped fortress starts.");
                        return border;
                    }
                }
                firstWidth = base + extension + widthStep;
            }
            Bukkit.getLogger().warning("[SpeedrunImpostor] Fortress border search exhausted after " + checked.size() + " candidates.");
            return null;
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new IllegalStateException("Could not check fortress starts along the match border", e);
        }
    }

    /**
     * The mandatory rectangle rules out entire edge intervals before testing
     * individual squares. A fortress crossing an X edge and overlapping the
     * required Z range would be cut regardless of the eventual Z position,
     * and vice versa. Use bitsets to subtract those intervals in bulk instead
     * of allocating and sorting a list for every possible square.
     */
    private static FortressBorder safeSquare(Location spawn, int left, int top, int right, int bottom,
                                               int width, List<StructureFootprint> starts, long deadline) {
        int lowX = right - width, highX = left;
        int lowZ = bottom - width, highZ = top;
        int preferredX = (int) Math.round(spawn.getX() - width / 2.0);
        int preferredZ = (int) Math.round(spawn.getZ() - width / 2.0);
        BitSet xs = new BitSet(highX - lowX + 1), zs = new BitSet(highZ - lowZ + 1);
        xs.set(0, highX - lowX + 1);
        zs.set(0, highZ - lowZ + 1);
        List<StructureFootprint> relevant = new ArrayList<>();
        for (StructureFootprint at : starts) {
            // The union of all possible squares has these outer bounds.
            if (at.maxX() <= lowX || at.minX() >= highX + width
                    || at.maxZ() <= lowZ || at.minZ() >= highZ + width) continue;
            if (at.minX() >= left && at.maxX() <= right
                    && at.minZ() >= top && at.maxZ() <= bottom) continue;
            relevant.add(at);
            int x0 = (int) at.minX(), x1 = (int) at.maxX();
            int z0 = (int) at.minZ(), z1 = (int) at.maxZ();
            if (z1 > top && z0 < bottom) {
                forbid(xs, x0 + 1, x1 - 1, lowX, highX);
                forbid(xs, x0 - width + 1, x1 - width - 1, lowX, highX);
                if (xs.isEmpty()) return null;
            }
            if (x1 > left && x0 < right) {
                forbid(zs, z0 + 1, z1 - 1, lowZ, highZ);
                forbid(zs, z0 - width + 1, z1 - width - 1, lowZ, highZ);
                if (zs.isEmpty()) return null;
            }
        }
        // X overlap classifications change only at footprint edges. Evaluate
        // endpoints and neighbouring integers in each class, not all X/Z pairs.
        TreeSet<Integer> candidates = new TreeSet<>();
        candidates.add(lowX + xs.nextSetBit(0));
        candidates.add(lowX + xs.length() - 1);
        int near = closestAllowed(xs, preferredX - lowX);
        if (near >= 0) candidates.add(lowX + near);
        for (StructureFootprint at : relevant) {
            int x0 = (int) at.minX(), x1 = (int) at.maxX();
            for (int edge : new int[]{x0, x1, x0 - width, x1 - width}) {
                for (int offset = -1; offset <= 1; offset++) {
                    int x = edge + offset;
                    if (x >= lowX && x <= highX && xs.get(x - lowX)) candidates.add(x);
                }
            }
        }
        List<Integer> ordered = new ArrayList<>(candidates);
        ordered.sort(Comparator.comparingInt(x -> Math.abs(x - preferredX)));
        for (int x : ordered) {
            if (System.nanoTime() > deadline) return null;
            BitSet allowed = (BitSet) zs.clone();
            for (StructureFootprint at : relevant) {
                if (at.maxX() <= x || at.minX() >= x + width) continue;
                int z0 = (int) at.minZ(), z1 = (int) at.maxZ();
                if (at.minX() < x || at.maxX() > x + width) {
                    // X clips the fortress: any Z overlap is forbidden.
                    forbid(allowed, z0 - width + 1, z1 - 1, lowZ, highZ);
                } else {
                    // X contains it: neither Z edge may bisect the footprint.
                    forbid(allowed, z0 + 1, z1 - 1, lowZ, highZ);
                    forbid(allowed, z0 - width + 1, z1 - width - 1, lowZ, highZ);
                }
                if (allowed.isEmpty()) break;
            }
            int fit = closestAllowed(allowed, preferredZ - lowZ);
            if (fit < 0) continue;
            int z = lowZ + fit;
            // Defensive independent check against the verified native starts.
            boolean clips = starts.stream().anyMatch(at ->
                    at.maxX() > x && at.minX() < x + width && at.maxZ() > z && at.minZ() < z + width
                            && (at.minX() < x || at.maxX() > x + width || at.minZ() < z || at.maxZ() > z + width));
            if (!clips) return new FortressBorder(x, z, x + width, z + width);
        }
        return null;
    }

    private static int closestAllowed(BitSet values, int preferred) {
        if (values.isEmpty()) return -1;
        int low = preferred < 0 ? -1 : values.previousSetBit(preferred);
        int high = values.nextSetBit(Math.max(0, preferred));
        if (low < 0) return high;
        if (high < 0) return low;
        return preferred - low <= high - preferred ? low : high;
    }

    private static void forbid(BitSet values, int start, int end, int min, int max) {
        start = Math.max(start, min);
        end = Math.min(end, max);
        if (start <= end) values.clear(start - min, end - min + 1);
    }

    private static StructureFootprint footprint(World world, Object start) throws ReflectiveOperationException {
        Object box = call(start, "getBoundingBox");
        Object center = call(box, "getCenter");
        Location at = new Location(world, (int) call(center, "getX") + 0.5,
                (int) call(center, "getY"), (int) call(center, "getZ") + 0.5);
        return new StructureFootprint(at, (int) call(box, "minX"), (int) call(box, "minZ"),
                (int) call(box, "maxX") + 1.0, (int) call(box, "maxZ") + 1.0);
    }

    private record Start(Location at, double wood, double score) {}

    private static String distanceText(Location at, Location target) {
        return target == null ? "not found nearby" : Math.round(flat(at, target)) + " blocks";
    }

    private static double flat(Location a, Location b) {
        return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ());
    }

    private record StartCandidate(int x, int z, double score) {}

    /** Filter cheap horizontal geometry first; generate terrain in score order.
     * This avoids filling a huge square with chunks just to find a spawn that
     * is not on a structure. Cache the real nearby wood, not predicted climate. */
    private static final class AreaSearch {
        private final List<StartCandidate> candidates = new ArrayList<>();
        private int cursor;
        private Start best;
        private boolean counted;

        AreaSearch(Location center, int radius, List<StructureFootprint> bastions, List<StructureFootprint> fortresses) {
            World world = center.getWorld();
            int cx = center.getBlockX() >> 4, cz = center.getBlockZ() >> 4;
            for (int x = (cx - radius) * 16; x < (cx + radius + 1) * 16; x += 4) {
                for (int z = (cz - radius) * 16; z < (cz + radius + 1) * 16; z += 4) {
                    Location at = new Location(world, x, 64, z);
                    double b = clearance(at, bastions), f = clearance(at, fortresses);
                    if (Math.min(b, f) < MIN_START_CLEARANCE) continue;
                    candidates.add(new StartCandidate(x, z, Math.hypot(x, z) + structurePenalty(b) + structurePenalty(f)));
                }
            }
            candidates.sort(Comparator.comparingDouble(StartCandidate::score));
        }

        Start advance(StartSearch search) {
            World world = search.world;
            for (; cursor < candidates.size(); cursor++, counted = false) {
                search.check();
                StartCandidate candidate = candidates.get(cursor);
                if (best != null && candidate.score() >= best.score()) break;
                int x = candidate.x(), z = candidate.z(), cx = x >> 4, cz = z >> 4;
                if (search.oceanChunks.computeIfAbsent(chunkKey(cx, cz), unused -> deepOcean(world, cx, cz))) continue;
                if (!counted) { search.candidate(); counted = true; }
                search.terrain(cx, cz);
                Location at = SafeLocations.surface(world, x, z, world.getMaxHeight() - 3);
                if (at == null) continue;
                // A single step may cross the edge of the candidate chunk.
                for (BlockFace face : CARDINAL) search.terrainAt(x + face.getModX(), z + face.getModZ());
                if (!walkableStart(at)) continue;
                long key = chunkKey(x, z);
                Integer wood = search.woodAt.get(key);
                if (wood == null) {
                    wood = nearestWood(search, at) <= WOOD_WALK + 1 ? reachableWood(search, at) : -1;
                    search.woodAt.put(key, wood);
                }
                if (wood < 0) continue;
                double score = candidate.score() + wood * 0.65;
                if (best == null || score < best.score()) best = new Start(at, wood, score);
            }
            // Mark the search finished above the best-score cutoff too.
            cursor = candidates.size();
            return best;
        }
    }

    private static double structurePenalty(double distance) {
        // Prefer about 140-200 blocks of actual travel; prioritize the origin
        // and do not force a maximum distance on naturally sparse seeds.
        return Math.max(0, PREFERRED_CLEARANCE - distance) * 0.65
                + Math.max(0, Math.min(distance, 1024) - 200) * 0.55;
    }

    private static final int WOOD_WALK = 32;
    private static final List<BlockFace> CARDINAL = List.of(BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST);

    private static boolean deepOcean(World world, int cx, int cz) {
        for (int dx : new int[]{-32, 0, 32}) {
            for (int dz : new int[]{-32, 0, 32}) {
                if (!world.getComputedBiome(cx * 16 + 8 + dx, 64, cz * 16 + 8 + dz)
                        .getKey().getKey().contains("ocean")) return false;
            }
        }
        return true;
    }

    private record WalkNode(Block feet, int steps) {}

    private static boolean isStem(Material type) {
        return type == Material.CRIMSON_STEM || type == Material.WARPED_STEM;
    }

    private static boolean clearStep(Block b) {
        return b.isPassable() && !b.isLiquid() && b.getType() != Material.FIRE && b.getType() != Material.SOUL_FIRE;
    }

    /** Bounded walk using actual solid floors and free headroom. One-block
     * stairs/jumps and drops are allowed, never bridging lava or mining blocks.
     * A path ends where a player can reach a stem from a safe standing block. */
    private static int reachableWood(StartSearch search, Location at) {
        var open = new ArrayDeque<WalkNode>();
        var seen = new HashSet<Block>();
        open.add(new WalkNode(at.getBlock(), 0));
        seen.add(at.getBlock());
        int visited = 0;
        while (!open.isEmpty()) {
            // A pathological three-dimensional maze cannot grow without bound.
            if (++visited > 4096) return -1;
            WalkNode node = open.removeFirst();
            Block feet = node.feet();
            for (BlockFace face : CARDINAL) {
                Block adjacent = feet.getRelative(face);
                search.terrainAt(adjacent.getX(), adjacent.getZ());
                if (isStem(adjacent.getType()) || isStem(adjacent.getRelative(BlockFace.UP).getType())) {
                    return node.steps();
                }
                if (node.steps() >= WOOD_WALK) continue;
                for (int dy : new int[]{0, 1, -1}) {
                    Block next = adjacent.getRelative(0, dy, 0);
                    if (seen.contains(next)) continue;
                    if (!SafeLocations.canStand(next)) continue;
                    if (dy > 0 && !clearStep(feet.getRelative(0, 2, 0))) continue;
                    if (dy < 0 && !clearStep(adjacent.getRelative(BlockFace.UP))) continue;
                    seen.add(next);
                    open.addLast(new WalkNode(next, node.steps() + 1));
                }
            }
        }
        return -1;
    }

    private record WoodChunk(int x, int z, double distance) {}

    private static double nearestWood(StartSearch search, Location at) {
        List<WoodChunk> chunks = new ArrayList<>();
        int cx = at.getBlockX() >> 4, cz = at.getBlockZ() >> 4;
        for (int x = cx - 3; x <= cx + 3; x++) {
            for (int z = cz - 3; z <= cz + 3; z++) {
                double distance = Math.hypot(Math.max(0, Math.max(x * 16 - at.getX(), at.getX() - (x + 1) * 16)),
                        Math.max(0, Math.max(z * 16 - at.getZ(), at.getZ() - (z + 1) * 16)));
                if (distance <= WOOD_WALK + 1) chunks.add(new WoodChunk(x, z, distance));
            }
        }
        chunks.sort(Comparator.comparingDouble(WoodChunk::distance));
        double closest = Double.POSITIVE_INFINITY;
        for (WoodChunk chunk : chunks) {
            if (chunk.distance() >= closest) break;
            long key = chunkKey(chunk.x(), chunk.z());
            if (!search.woodByChunk.containsKey(key)) {
                search.terrain(chunk.x(), chunk.z());
                search.woodByChunk.put(key, stems(search.world, chunk.x(), chunk.z()));
            }
            for (Location stem : search.woodByChunk.get(key)) {
                if (Math.abs(stem.getY() - at.getY()) <= WOOD_WALK + 1) closest = Math.min(closest, flat(at, stem));
            }
        }
        return closest;
    }

    private static boolean walkableStart(Location at) {
        var feet = at.getBlock();
        Material floor = feet.getRelative(BlockFace.DOWN).getType();
        if (Tag.LOGS.isTagged(floor) || floor == Material.NETHER_WART_BLOCK
                || floor == Material.WARPED_WART_BLOCK || floor == Material.SHROOMLIGHT
                || floor == Material.BEDROCK || Tag.LEAVES.isTagged(floor)) return false;
        int exits = 0;
        for (BlockFace face : List.of(BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST)) {
            var next = feet.getRelative(face);
            if (SafeLocations.canStand(next) || SafeLocations.canStand(next.getRelative(BlockFace.DOWN))
                    || SafeLocations.canStand(next.getRelative(BlockFace.UP))) exits++;
        }
        return exits >= 2;
    }

    private static List<Location> stems(World world, int cx, int cz) {
        ChunkSnapshot chunk = world.getChunkAt(cx, cz).getChunkSnapshot(true, false, false);
        List<Location> found = new ArrayList<>();
        if (!chunk.contains(Material.CRIMSON_STEM.createBlockData())
                && !chunk.contains(Material.WARPED_STEM.createBlockData())) return found;
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int top = Math.min(world.getMaxHeight() - 1, chunk.getHighestBlockYAt(x, z));
                for (int y = top; y >= Math.max(world.getMinHeight(), top - 32); y--) {
                    Material type = chunk.getBlockType(x, y, z);
                    if (isStem(type)) {
                        // Cache the trunk base as the cheap proximity prefilter;
                        // the actual route still has to reach an exposed stem.
                        while (y > world.getMinHeight() && isStem(chunk.getBlockType(x, y - 1, z))) y--;
                        found.add(new Location(world, cx * 16 + x + 0.5, y, cz * 16 + z + 0.5));
                        break;
                    }
                }
            }
        }
        return found;
    }

    private static Class<?> raisedFortressClass;
    private static boolean fortressHeightReady;

    /**
     * The vanilla fortress generator fits its pieces between Y=48 and 70,
     * below the swapped ocean surface at Y=63. Paper has no structure-position
     * event (its event bounding box is a copy). Keep the exact vanilla piece
     * builder and move its completed pieces before starts/references are saved.
     * Replace only the inverted:fortress holder, never minecraft:fortress.
     * Resolve this 26.3 implementation at runtime to retain the API-only build.
     */
    private static void installFortressHeight() {
        if (!supportedVersion() || !currentRegistriesLoaded()) return;
        try {
            Object server = staticCall("net.minecraft.server.MinecraftServer", "getServer");
            Object access = call(server, "registryAccess");
            replaceFortress(access);
            fortressHeightReady = true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            fortressHeightReady = false;
            Bukkit.getLogger().warning("[SpeedrunImpostor] Could not install inverted fortress height: " + e);
        }
    }

    @SuppressWarnings("unchecked")
    private static void replaceFortress(Object access) throws ReflectiveOperationException {
        Object registry = call(access, "lookupOrThrow", registryKey("STRUCTURE"));
        Object holder = call(registry, "getOrThrow", key("STRUCTURE", "inverted", "fortress"));
        Object old = call(holder, "value");
        if (raisedFortressClass != null && raisedFortressClass.isInstance(old)) return;
        String parentName = "net.minecraft.world.level.levelgen.structure.structures.NetherFortressStructure";
        if (!old.getClass().getName().equals(parentName)) {
            throw new IllegalStateException("Unexpected inverted fortress type: " + old.getClass().getName());
        }
        String base = "net.minecraft.world.level.levelgen.structure.Structure";
        ClassDesc parent = ClassDesc.of(parentName);
        ClassDesc settings = ClassDesc.of(base + "$StructureSettings");
        ClassDesc context = ClassDesc.of(base + "$GenerationContext");
        ClassDesc optional = ClassDesc.of("java.util.Optional");
        if (raisedFortressClass == null) {
            ClassDesc generated = ClassDesc.of(InvertedWorlds.class.getPackageName() + ".RaisedInvertedFortress");
            MethodTypeDesc constructor = MethodTypeDesc.of(CD_void, settings);
            MethodTypeDesc generation = MethodTypeDesc.of(optional, context);
            byte[] bytes = ClassFile.of().build(generated, cb -> {
                cb.withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_SUPER | ClassFile.ACC_FINAL)
                        .withSuperclass(parent);
                cb.withMethodBody("<init>", constructor, ClassFile.ACC_PUBLIC, code ->
                        code.aload(0).aload(1).invokespecial(parent, "<init>", constructor).return_());
                // Perform the vanilla biome check before consuming the random piece builder.
                cb.withMethodBody("findValidGenerationPoint", generation, ClassFile.ACC_PUBLIC, code ->
                        code.aload(0).aload(1).invokespecial(parent, "findValidGenerationPoint", generation)
                                .aload(1).invokestatic(ClassDesc.of(InvertedWorlds.class.getName()),
                                        "raiseFortressStub", MethodTypeDesc.of(optional, optional, CD_Object)).areturn());
            });
            raisedFortressClass = MethodHandles.lookup().defineClass(bytes);
        }
        var settingsField = Class.forName(base).getDeclaredField("settings");
        settingsField.setAccessible(true);
        Object replacement = raisedFortressClass.getConstructor(Class.forName(base + "$StructureSettings"))
                .newInstance(settingsField.get(old));
        // The structure set and Paper's CraftStructure retain this holder. Keep
        // the original registry key and ID, replacing the reverse indexes too.
        Class<?> mapped = Class.forName("net.minecraft.core.MappedRegistry");
        var valuesField = mapped.getDeclaredField("byValue");
        var idsField = mapped.getDeclaredField("toId");
        var holderValue = Class.forName("net.minecraft.core.Holder$Reference").getDeclaredField("value");
        valuesField.setAccessible(true);
        idsField.setAccessible(true);
        holderValue.setAccessible(true);
        Map<Object, Object> values = (Map<Object, Object>) valuesField.get(registry);
        Map<Object, Integer> ids = (Map<Object, Integer>) idsField.get(registry);
        int id = (int) call(registry, "getId", old);
        if (id < 0 || values.get(old) != holder) throw new IllegalStateException("Unexpected fortress registry indexes");
        values.put(replacement, holder);
        ids.put(replacement, id);
        holderValue.set(holder, replacement);
        values.remove(old);
        ids.remove(old);
        Bukkit.getLogger().info("[SpeedrunImpostor] Inverted fortresses use raised vanilla generation.");
    }

    /** Called by the runtime fortress subclass, after the normal biome check. */
    public static Optional<?> raiseFortressStub(Optional<?> original, Object context) {
        if (original.isEmpty()) return original;
        try {
            Object stub = original.get();
            Object builder = call(stub, "getPiecesBuilder");
            if (!(boolean) call(builder, "isEmpty")) {
                Object box = call(builder, "getBoundingBox");
                int sea = (int) call(call(context, "chunkGenerator"), "getSeaLevel");
                int shift = Math.max(0, sea + 9 - (int) call(box, "minY"));
                if (shift > 0) call(builder, "offsetPiecesVertically", shift);
            }
            Object built = staticCall("com.mojang.datafixers.util.Either", "right", builder);
            return Optional.of(make(stub.getClass().getName(), call(stub, "position"), built));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Could not raise inverted fortress pieces", e);
        }
    }

    public static void prepare(String name, long seed) {
        if (!isInvertedName(name) || !name.matches("sri_match_inv_[a-z0-9]+_(overworld|the_nether|the_end)")) {
            throw new IllegalArgumentException("Not a new inverted match dimension: " + name);
        }
        if (!supportedVersion()) {
            throw new IllegalStateException("Inverted World Mode is currently supported on Minecraft 26.3 only.");
        }
        if (!available()) {
            throw new IllegalStateException("Current Inverted World Mode datapack is not loaded. Restart the server after installing.");
        }
        if (!fortressHeightReady) installFortressHeight();
        if (!fortressHeightReady) {
            throw new IllegalStateException("Inverted fortress height generation is unavailable on this Paper build.");
        }
        try {
            writeSettings(name, seed);
        } catch (ReflectiveOperationException | IOException e) {
            throw new IllegalStateException("Could not prepare the inverted match world on this Paper build", e);
        }
    }

    private static void writeSettings(String name, long seed) throws ReflectiveOperationException, IOException {
        Object server = staticCall("net.minecraft.server.MinecraftServer", "getServer");
        Object access = call(server, "registryAccess");
        Object vanillaPreset = field("net.minecraft.world.level.levelgen.presets.WorldPresets", "NORMAL");
        Object preset = value(access, "WORLD_PRESET", vanillaPreset);
        Object vanilla = call(preset, "createWorldDimensions");
        Map<?, ?> normal = (Map<?, ?>) call(vanilla, "dimensions");
        Map<Object, Object> dimensions = new HashMap<>(normal);
        String levelStem = "net.minecraft.world.level.dimension.LevelStem";
        dimensions.put(field(levelStem, "OVERWORLD"), stem(access, "overworld", "overworld", "overworld"));
        dimensions.put(field(levelStem, "NETHER"), stem(access, "the_nether", "nether", "nether"));

        Object options = make("net.minecraft.world.level.levelgen.WorldOptions", seed, true, false);
        Object settings = make("net.minecraft.world.level.levelgen.WorldGenSettings", options,
                make("net.minecraft.world.level.levelgen.WorldDimensions", dimensions));
        Object ops = call(access, "createSerializationContext", field("net.minecraft.nbt.NbtOps", "INSTANCE"));
        Object codec = field("net.minecraft.world.level.levelgen.WorldGenSettings", "CODEC");
        Object encoded = call(call(codec, "encodeStart", ops, settings), "getOrThrow");

        Object root = make("net.minecraft.nbt.CompoundTag");
        Object version = staticCall("net.minecraft.SharedConstants", "getCurrentVersion");
        int dataVersion = (int) call(call(version, "dataVersion"), "version");
        call(root, "putInt", "DataVersion", dataVersion);
        call(root, "put", "data", encoded);
        Path target = worldFolder(name).resolve("data/minecraft/world_gen_settings.dat");
        if (Files.exists(target)) throw new IOException("World settings already exist: " + target);
        Files.createDirectories(target.getParent());
        staticCall("net.minecraft.nbt.NbtIo", "writeCompressed", root, target);
    }

    static Path worldFolder(String name) {
        if (!isInvertedName(name) || !name.matches("sri_match_inv_[a-z0-9]+_(overworld|the_nether|the_end)")) {
            throw new IllegalArgumentException("Not an inverted match dimension: " + name);
        }
        try {
            Object server = staticCall("net.minecraft.server.MinecraftServer", "getServer");
            Object storage = server.getClass().getField("storageSource").get(server);
            return ((Path) call(storage, "getDimensionPath", key("DIMENSION", "minecraft", name))).toAbsolutePath();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Could not resolve inverted world folder", e);
        }
    }

    private static Object stem(Object access, String dimension, String climate, String noise)
            throws ReflectiveOperationException {
        Object source = value(access, "MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST",
                key("MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST", "minecraft", climate));
        List<?> original = (List<?>) call(call(source, "parameters"), "values");
        List<Object> points = new ArrayList<>(original.size());
        for (Object pair : original) {
            Object originalBiome = call(pair, "getSecond");
            Object biomeKey = ((Optional<?>) call(originalBiome, "unwrapKey")).orElseThrow();
            String path = (String) call(call(biomeKey, "identifier"), "getPath");
            Object biome = holder(access, "BIOME", key("BIOME", "inverted", path));
            points.add(staticCall("com.mojang.datafixers.util.Pair", "of", call(pair, "getFirst"), biome));
        }
        Object biomeSource = staticCall("net.minecraft.world.level.biome.MultiNoiseBiomeSource", "createFromList",
                make("net.minecraft.world.level.biome.Climate$ParameterList", points));
        Object dimensionType = holder(access, "DIMENSION_TYPE", key("DIMENSION_TYPE", "inverted", dimension));
        Object noiseSettings = holder(access, "NOISE_SETTINGS", key("NOISE_SETTINGS", "inverted", noise));
        return make("net.minecraft.world.level.dimension.LevelStem", dimensionType,
                make("net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator", biomeSource, noiseSettings));
    }

    private static Object holder(Object access, String registry, Object key) throws ReflectiveOperationException {
        return call(call(access, "lookupOrThrow", registryKey(registry)), "getOrThrow", key);
    }

    private static Object value(Object access, String registry, Object key) throws ReflectiveOperationException {
        return call(holder(access, registry, key), "value");
    }

    private static Object registryKey(String registry) throws ReflectiveOperationException {
        return field("net.minecraft.core.registries.Registries", registry);
    }

    private static Object key(String registry, String namespace, String path) throws ReflectiveOperationException {
        return staticCall("net.minecraft.resources.ResourceKey", "create", registryKey(registry),
                staticCall("net.minecraft.resources.Identifier", "fromNamespaceAndPath", namespace, path));
    }

    // Resolve only public methods/constructors and fail closed if the expected Paper 26.3
    // signatures are unavailable. Some codec/holder implementations have non-public classes,
    // so the public member may require accessibility on that implementation.
    private static Object field(String type, String name) throws ReflectiveOperationException {
        return Class.forName(type).getField(name).get(null);
    }

    private static Object staticCall(String type, String name, Object... args) throws ReflectiveOperationException {
        return invoke(Class.forName(type), null, name, args);
    }

    private static Object call(Object target, String name, Object... args) throws ReflectiveOperationException {
        return invoke(target.getClass(), target, name, args);
    }

    private static Object invoke(Class<?> type, Object target, String name, Object[] args)
            throws ReflectiveOperationException {
        for (Method method : type.getMethods()) {
            if (!method.getName().equals(name) || Modifier.isStatic(method.getModifiers()) != (target == null)
                    || !compatible(method.getParameterTypes(), args)) continue;
            if (!method.canAccess(target) && !method.trySetAccessible()) continue;
            return method.invoke(target, args);
        }
        throw new NoSuchMethodException(type.getName() + "." + name);
    }

    private static Object make(String type, Object... args) throws ReflectiveOperationException {
        for (Constructor<?> constructor : Class.forName(type).getConstructors()) {
            if (compatible(constructor.getParameterTypes(), args)) return constructor.newInstance(args);
        }
        throw new NoSuchMethodException(type + " constructor");
    }

    private static boolean compatible(Class<?>[] parameters, Object[] args) {
        if (parameters.length != args.length) return false;
        for (int i = 0; i < parameters.length; i++) {
            Class<?> parameter = parameters[i];
            if (parameter == long.class) parameter = Long.class;
            else if (parameter == int.class) parameter = Integer.class;
            else if (parameter == boolean.class) parameter = Boolean.class;
            if (!parameter.isInstance(args[i])) return false;
        }
        return true;
    }
}
