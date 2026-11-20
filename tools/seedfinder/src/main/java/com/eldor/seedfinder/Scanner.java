package com.eldor.seedfinder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.TreeMap;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;

import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Chest;
import org.bukkit.block.Container;
import org.bukkit.block.data.Levelled;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.IronGolem;
import org.bukkit.generator.structure.GeneratedStructure;
import org.bukkit.generator.structure.Structure;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.loot.Lootable;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.StructureSearchResult;

import com.eldor.seedfinder.Report.IronSite;
import com.eldor.seedfinder.StructureMath.NetherPair;
import com.eldor.seedfinder.StructureMath.Spot;
import com.eldor.seedfinder.StructureMath.Spread;

import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;

/**
 * Finds seeds in two passes. A background thread works through random seeds with
 * {@link StructureMath}, which costs almost nothing; the few that look right are then built as
 * real worlds on this server, where the game itself says what generated and what is in the chests.
 */
final class Scanner {

    private static final String PREFIX = "sf_";
    /** Structures whose chests are opened, nearest first. */
    private static final int MAX_LOOT_SITES = 3;
    /** A structure wider than this many chunks is only searched around its start. */
    private static final int MAX_STRUCTURE_SPAN = 14;
    private static final double RUINED_PORTAL_RANGE = 300;
    /** A lava pool is not measured past this size. */
    private static final int MAX_POOL_BLOCKS = 400;
    /** What the loot tables of each kind of structure have in their names. */
    private static final Map<String, String> LOOT_TABLES = Map.of(
            "village", "chests/village/",
            "shipwreck", "chests/shipwreck",
            "abandoned_camp", "abandoned_camp",
            "ruined_portal", "chests/ruined_portal",
            "desert_pyramid", "chests/desert_pyramid");

    private final SeedFinderPlugin plugin;
    private final Logger log;
    private final File resultsFile;
    private final File textFile;
    private final File foldersFile;

    private final Map<String, Structure> structures = new HashMap<>();
    private final Set<String> pendingDelete = ConcurrentHashMap.newKeySet();
    private final Set<String> worldParents = new HashSet<>();

    /** Seeds found so far, in this run and earlier ones. */
    private final List<Map<String, Object>> results = new ArrayList<>();

    private boolean busy;
    private volatile boolean searching;
    private Thread producer;
    private final BlockingQueue<Long> queue = new ArrayBlockingQueue<>(48);
    private final Set<Long> layoutsDone = new HashSet<>();
    private Criteria criteria;
    private int wanted;
    private int found;
    private Runnable whenDone;
    private CommandSender owner;
    private long startedAt;
    private long lastStatus;
    private final AtomicLong tested = new AtomicLong();
    private final AtomicLong promising = new AtomicLong();
    private int worldsBuilt;
    private final Map<String, Integer> rejections = new TreeMap<>();

    Scanner(SeedFinderPlugin plugin) {
        this.plugin = plugin;
        this.log = plugin.getLogger();
        this.resultsFile = new File(plugin.getDataFolder(), "results.yml");
        this.textFile = new File(plugin.getDataFolder(), "found-seeds.txt");
        this.foldersFile = new File(plugin.getDataFolder(), "world-folders.txt");
        loadResults();
    }

    // ------------------------------------------------------------------ commands

    boolean busy() {
        return busy;
    }

    File textFile() {
        return textFile;
    }

    void start(int count, CommandSender sender, Runnable done) {
        if (busy) {
            sender.sendMessage("SeedFinder is already working. Use /seedfinder stop first.");
            return;
        }
        plugin.reloadConfig();
        criteria = Criteria.load(plugin.getConfig(), log);
        wanted = Math.max(1, count);
        found = 0;
        whenDone = done;
        owner = sender;
        busy = true;
        searching = true;
        startedAt = System.currentTimeMillis();
        lastStatus = startedAt;
        tested.set(0);
        promising.set(0);
        worldsBuilt = 0;
        rejections.clear();
        queue.clear();
        layoutsDone.clear();
        tell("Looking for " + wanted + (wanted == 1 ? " seed" : " seeds") + " with " + criteria.describe() + ".");
        tell("Found seeds are written to " + textFile.getAbsolutePath());

        Criteria wantedCriteria = criteria;
        producer = new Thread(() -> produce(wantedCriteria), "SeedFinder-prefilter");
        producer.setDaemon(true);
        producer.start();
        later(this::pump);
    }

    void stop(String why) {
        if (!searching) {
            return;
        }
        searching = false;
        if (producer != null) {
            producer.interrupt();
        }
        queue.clear();
        busy = false;
        tell(why + " " + status());
        Runnable done = whenDone;
        whenDone = null;
        if (done != null) {
            done.run();
        }
    }

    String status() {
        if (startedAt == 0) {
            return "Nothing has been searched yet. " + results.size() + " seeds on file.";
        }
        long seconds = Math.max(1, (System.currentTimeMillis() - startedAt) / 1000);
        StringBuilder text = new StringBuilder(String.format(Locale.ROOT,
                "%d of %d found in %d:%02d. %,d layouts tried by maths, %,d looked promising, %d worlds built.",
                found, wanted, seconds / 60, seconds % 60, tested.get(), promising.get(), worldsBuilt));
        if (!rejections.isEmpty()) {
            text.append(" Turned down:");
            for (Map.Entry<String, Integer> entry : rejections.entrySet()) {
                text.append(' ').append(entry.getValue()).append(" x ").append(entry.getKey()).append(';');
            }
        }
        return text.toString();
    }

    /** Describes one seed, whether or not it meets the criteria. */
    void check(long seed, CommandSender sender) {
        if (busy) {
            sender.sendMessage("SeedFinder is already working. Use /seedfinder stop first.");
            return;
        }
        plugin.reloadConfig();
        Criteria real = Criteria.load(plugin.getConfig(), log);
        busy = true;
        sender.sendMessage("Checking seed " + seed + "...");
        new Evaluation(seed, real.relaxed(), report -> {
            busy = false;
            for (String line : report.lines(real)) {
                sender.sendMessage(line);
            }
            List<String> failures = report.failures(real);
            if (failures.isEmpty()) {
                sender.sendMessage("  This seed meets the criteria.");
            } else {
                for (String failure : failures) {
                    sender.sendMessage("  Does not qualify: " + failure);
                }
            }
        }).begin();
    }

    // ------------------------------------------------------------------ the search

    /** Background thread: random layouts through the maths, promising ones into the queue. */
    private void produce(Criteria wantedCriteria) {
        SplittableRandom random = new SplittableRandom();
        try {
            while (searching) {
                long layout = random.nextLong() & StructureMath.LOW_48;
                tested.incrementAndGet();
                if (!StructureMath.promising(layout, wantedCriteria)) {
                    continue;
                }
                promising.incrementAndGet();
                // The upper 16 bits change the terrain and the spawn but not where structures are tried.
                Set<Long> seeds = new HashSet<>();
                while (seeds.size() < wantedCriteria.variants()) {
                    seeds.add(((long) random.nextInt(1 << 16) << 48) | layout);
                }
                for (long seed : seeds) {
                    queue.put(seed);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Main thread: takes the next promising seed and builds it. */
    private void pump() {
        if (!searching) {
            return;
        }
        if (found >= wanted) {
            stop("Done.");
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastStatus >= 30_000) {
            lastStatus = now;
            log.info(status());
        }
        Long seed;
        do {
            seed = queue.poll();
        } while (seed != null && (layoutsDone.contains(seed & StructureMath.LOW_48) || known(seed)));
        if (seed == null) {
            Bukkit.getScheduler().runTaskLater(plugin, this::pump, 2L);
            return;
        }
        Criteria wantedCriteria = criteria;
        new Evaluation(seed, wantedCriteria, report -> {
            List<String> failures = report.failures(wantedCriteria);
            if (!searching) {
                return;
            }
            if (failures.isEmpty()) {
                found++;
                layoutsDone.add(report.seed & StructureMath.LOW_48);
                record(report, wantedCriteria);
                tell("Found " + found + " of " + wanted + ":");
                for (String line : report.lines(wantedCriteria)) {
                    tell(line);
                }
            } else {
                rejections.merge(category(failures.getFirst()), 1, Integer::sum);
            }
            later(this::pump);
        }).begin();
    }

    /** Groups rejection reasons, which carry numbers, under a short heading. */
    private static String category(String failure) {
        if (failure.startsWith("only ")) {
            return "too little iron";
        }
        if (failure.startsWith("the bastion is") || failure.startsWith("the fortress is")) {
            return "nether too far";
        }
        return failure;
    }

    private void tell(String message) {
        log.info(message);
        if (owner != null && owner != Bukkit.getConsoleSender()) {
            owner.sendMessage(message);
        }
    }

    private void later(Runnable action) {
        Bukkit.getScheduler().runTaskLater(plugin, action, 1L);
    }

    // ------------------------------------------------------------------ one seed

    /** Builds the worlds for one seed and fills in a {@link Report}, a step per tick. */
    private final class Evaluation {
        private final Criteria limits;
        private final Consumer<Report> done;
        private final Report report;
        private final Map<String, Boolean> seen = new HashMap<>();
        private World overworld;
        private World nether;
        private List<NetherPair> pairs = List.of();
        private int nextSite;
        private boolean finished;

        Evaluation(long seed, Criteria limits, Consumer<Report> done) {
            this.limits = limits;
            this.done = done;
            this.report = new Report(seed);
        }

        void begin() {
            step(this::overworldStep);
        }

        private void step(Runnable action) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> guarded(action), 1L);
        }

        private void guarded(Runnable action) {
            try {
                action.run();
            } catch (Throwable t) {
                log.log(Level.WARNING, "Seed " + report.seed + " could not be checked", t);
                fail("an error on the server");
            }
        }

        private void fail(String why) {
            report.rejected = why;
            finish();
        }

        private void finish() {
            if (finished) {
                return;
            }
            finished = true;
            discard(nether);
            discard(overworld);
            done.accept(report);
        }

        private void overworldStep() {
            overworld = create(World.Environment.NORMAL, report.seed);
            Location spawn = overworld.getSpawnLocation();
            report.spawnX = spawn.getBlockX();
            report.spawnY = spawn.getBlockY();
            report.spawnZ = spawn.getBlockZ();
            report.portalX = Math.floorDiv(report.spawnX, 8);
            report.portalZ = Math.floorDiv(report.spawnZ, 8);

            // The maths again, now with the real spawn rather than 0, 0.
            pairs = StructureMath.netherPairs(report.seed, report.portalX, report.portalZ,
                    limits.bastionMax(), limits.fortressMax());
            if (pairs.isEmpty()) {
                fail("the spawn is too far from the bastion");
                return;
            }
            for (Spread set : limits.ironSets()) {
                for (Spot spot : StructureMath.near(report.seed, set, report.spawnX, report.spawnZ, limits.ironMax())) {
                    String variant = generatedAt(overworld, set, spot);
                    if (variant != null) {
                        report.iron.add(new IronSite(set.name(), variant, spot, spot.distance(report.spawnX, report.spawnZ)));
                    }
                }
            }
            report.iron.sort(Comparator.comparingDouble(site -> site.distance));
            if (report.iron.isEmpty()) {
                fail("no iron structure generated near spawn");
                return;
            }
            step(this::netherStep);
        }

        private void netherStep() {
            nether = create(World.Environment.NETHER, report.seed);
            for (NetherPair pair : pairs) {
                if (present(nether, "bastion_remnant", pair.bastion()) && present(nether, "fortress", pair.fortress())) {
                    report.bastion = pair.bastion();
                    report.bastionDistance = pair.bastionDistance();
                    report.fortress = pair.fortress();
                    report.fortressDistance = pair.fortressDistance();
                    break;
                }
            }
            if (report.bastion == null) {
                fail("the bastion did not generate");
                return;
            }
            step(this::lootStep);
        }

        /** Generates the next iron structure and counts what its chests hold. */
        private void lootStep() {
            if (nextSite >= Math.min(report.iron.size(), MAX_LOOT_SITES)) {
                step(this::lavaStep);
                return;
            }
            IronSite site = report.iron.get(nextSite++);
            Structure structure = structure(site.variant);
            overworld.getChunkAtAsync(site.spot.chunkX(), site.spot.chunkZ()).whenComplete((chunk, error) -> step(() -> {
                BoundingBox box = null;
                if (chunk != null && structure != null) {
                    for (GeneratedStructure generated : chunk.getStructures(structure)) {
                        box = generated.getBoundingBox();
                        break;
                    }
                }
                if (box == null) {
                    lootStep();
                    return;
                }
                int minX = Math.max((int) Math.floor(box.getMinX()) >> 4, site.spot.chunkX() - MAX_STRUCTURE_SPAN / 2);
                int maxX = Math.min((int) Math.floor(box.getMaxX()) >> 4, site.spot.chunkX() + MAX_STRUCTURE_SPAN / 2);
                int minZ = Math.max((int) Math.floor(box.getMinZ()) >> 4, site.spot.chunkZ() - MAX_STRUCTURE_SPAN / 2);
                int maxZ = Math.min((int) Math.floor(box.getMaxZ()) >> 4, site.spot.chunkZ() + MAX_STRUCTURE_SPAN / 2);
                BoundingBox area = box.clone().expand(3);
                load(overworld, minX, minZ, maxX, maxZ, chunks -> {
                    countLoot(site, area, chunks);
                    lootStep();
                });
            }));
        }

        private void lavaStep() {
            if (report.iron(limits) < limits.minIron()) {
                finish();
                return;
            }
            if (!limits.lavaLook()) {
                step(this::lastStep);
                return;
            }
            int reach = (limits.lavaRadius() + 15) / 16;
            int chunkX = report.spawnX >> 4;
            int chunkZ = report.spawnZ >> 4;
            load(overworld, chunkX - reach, chunkZ - reach, chunkX + reach, chunkZ + reach, chunks -> {
                report.lavaLooked = true;
                report.lava = nearestLava(overworld, chunks, report.spawnX, report.spawnZ, limits.lavaRadius(), limits.lavaMinBlocks());
                lastStep();
            });
        }

        private void lastStep() {
            List<Spot> portals = StructureMath.near(report.seed, StructureMath.RUINED_PORTAL,
                    report.spawnX, report.spawnZ, RUINED_PORTAL_RANGE);
            portals.sort(Comparator.comparingDouble(spot -> spot.distance(report.spawnX, report.spawnZ)));
            for (Spot spot : portals) {
                if (generatedAt(overworld, StructureMath.RUINED_PORTAL, spot) != null) {
                    report.ruinedPortal = spot;
                    report.ruinedPortalDistance = spot.distance(report.spawnX, report.spawnZ);
                    break;
                }
            }
            finish();
        }

        /** Loads a square of chunks, generating them if needed, then carries on in the main thread. */
        private void load(World world, int minX, int minZ, int maxX, int maxZ, Consumer<List<Chunk>> then) {
            List<CompletableFuture<Chunk>> loading = new ArrayList<>();
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    loading.add(world.getChunkAtAsync(x, z));
                }
            }
            CompletableFuture.allOf(loading.toArray(new CompletableFuture[0])).whenComplete((nothing, error) -> step(() -> {
                List<Chunk> chunks = new ArrayList<>(loading.size());
                for (CompletableFuture<Chunk> future : loading) {
                    if (future.isDone() && !future.isCompletedExceptionally() && future.join() != null) {
                        chunks.add(future.join());
                    }
                }
                then.accept(chunks);
            }));
        }

        private boolean present(World world, String name, Spot spot) {
            return seen.computeIfAbsent(name + ' ' + spot.chunkX() + ' ' + spot.chunkZ(),
                    key -> locatedAt(world, structure(name), spot, true));
        }
    }

    // ------------------------------------------------------------------ asking the game

    private Structure structure(String name) {
        return structures.computeIfAbsent(name, key -> {
            Registry<Structure> registry = RegistryAccess.registryAccess().getRegistry(RegistryKey.STRUCTURE);
            Structure structure = registry.get(NamespacedKey.minecraft(key));
            if (structure == null) {
                log.warning("This server has no structure called " + key + "; is it Minecraft 26.3?");
            }
            return structure;
        });
    }

    /**
     * True when the game has this structure starting in exactly this chunk. With {@code strict} the
     * game generates the chunk's structure start and looks; without, it only asks whether the
     * structure could be built there, which is faster but ignores which structure of a set won.
     */
    private boolean locatedAt(World world, Structure structure, Spot spot, boolean strict) {
        if (structure == null) {
            return false;
        }
        Location from = new Location(world, spot.blockX(), 64, spot.blockZ());
        StructureSearchResult result = world.locateNearestStructure(from, structure, 0, strict);
        return result != null
                && result.getLocation().getBlockX() >> 4 == spot.chunkX()
                && result.getLocation().getBlockZ() >> 4 == spot.chunkZ();
    }

    /** Which structure of a set generated at a spot, or null when none did. */
    private String generatedAt(World world, Spread set, Spot spot) {
        for (String name : set.structures()) {
            if (locatedAt(world, structure(name), spot, true)) {
                return name;
            }
        }
        return null;
    }

    /** Opens every chest in the structure and counts the golems standing in it. */
    private void countLoot(IronSite site, BoundingBox area, List<Chunk> chunks) {
        site.looted = true;
        String marker = LOOT_TABLES.getOrDefault(site.set, "chests/");
        for (Chunk chunk : chunks) {
            for (BlockState state : chunk.getTileEntities(false)) {
                // Only left to right and front to back: ships and camps are moved down onto the
                // ground when they are built, below the box the game reports for them.
                if (!(state instanceof Container) || !(state instanceof Lootable lootable)
                        || !inside(area, state.getX() + 0.5, state.getZ() + 0.5)) {
                    continue;
                }
                // A dungeon under a village is not the village's loot.
                if (lootable.getLootTable() == null || !lootable.getLootTable().getKey().getKey().contains(marker)) {
                    continue;
                }
                site.chests++;
                long lootSeed = lootable.getSeed();
                if (lootSeed == 0) {
                    site.unseeded++;
                    continue;
                }
                // Reading the first slot makes the game fill the chest from its loot table, with the
                // seed the world gave it: exactly what the first player to open it would find.
                Inventory inventory = state instanceof Chest chest ? chest.getBlockInventory() : ((Container) state).getInventory();
                for (int slot = 0; slot < inventory.getSize(); slot++) {
                    tally(site, inventory.getItem(slot));
                }
            }
            for (Entity entity : chunk.getEntities()) {
                if (entity instanceof IronGolem && inside(area, entity.getLocation().getX(), entity.getLocation().getZ())) {
                    site.golems++;
                }
            }
        }
    }

    private static boolean inside(BoundingBox area, double x, double z) {
        return x >= area.getMinX() && x <= area.getMaxX() && z >= area.getMinZ() && z <= area.getMaxZ();
    }

    private static void tally(IronSite site, ItemStack item) {
        if (item == null || item.isEmpty()) {
            return;
        }
        Material type = item.getType();
        switch (type) {
            case IRON_NUGGET -> site.ninths += item.getAmount();
            case IRON_INGOT, RAW_IRON -> site.ninths += 9 * item.getAmount();
            case IRON_BLOCK, RAW_IRON_BLOCK -> site.ninths += 81 * item.getAmount();
            case BUCKET, WATER_BUCKET, LAVA_BUCKET, FLINT_AND_STEEL, OBSIDIAN, DIAMOND, ENDER_PEARL, GOLDEN_APPLE ->
                    site.extras.merge(type, item.getAmount(), Integer::sum);
            default -> {
                String name = type.name();
                if (name.startsWith("IRON_") && !name.equals("IRON_HORSE_ARMOR") && !name.equals("IRON_NAUTILUS_ARMOR")) {
                    site.extras.merge(type, item.getAmount(), Integer::sum);
                }
            }
        }
    }

    /**
     * The nearest pool of lava source blocks on the surface. Leaves do not count as cover: the
     * trees over a pool are not the same every time a seed is built, the lava is.
     */
    private static Report.Lava nearestLava(World world, List<Chunk> chunks, int spawnX, int spawnZ, int radius, int minBlocks) {
        Map<Long, Integer> columns = new HashMap<>();
        int minY = world.getMinHeight();
        for (Chunk chunk : chunks) {
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    int blockX = chunk.getX() * 16 + x;
                    int blockZ = chunk.getZ() * 16 + z;
                    int y = world.getHighestBlockYAt(blockX, blockZ, HeightMap.MOTION_BLOCKING_NO_LEAVES);
                    if (y < minY) {
                        continue;
                    }
                    Block top = chunk.getBlock(x, y, z);
                    if (top.getType() == Material.LAVA && top.getBlockData() instanceof Levelled levelled && levelled.getLevel() == 0) {
                        columns.put(key(blockX, blockZ), y);
                    }
                }
            }
        }
        Set<Long> loaded = new HashSet<>();
        for (Chunk chunk : chunks) {
            loaded.add(key(chunk.getX(), chunk.getZ()));
        }
        Report.Lava best = null;
        Set<Long> visited = new HashSet<>();
        for (Map.Entry<Long, Integer> start : columns.entrySet()) {
            if (visited.contains(start.getKey())) {
                continue;
            }
            // A pool is flat: spread out at its own level, under trees and ledges as well, so the
            // size does not depend on what happens to hang over it.
            int level = start.getValue();
            int blocks = 0;
            double nearest = Double.MAX_VALUE;
            long nearestKey = start.getKey();
            ArrayDeque<Long> open = new ArrayDeque<>();
            open.add(start.getKey());
            visited.add(start.getKey());
            while (!open.isEmpty() && blocks < MAX_POOL_BLOCKS) {
                long current = open.poll();
                int x = (int) (current >> 32);
                int z = (int) current;
                blocks++;
                Integer open2sky = columns.get(current);
                double distance = Math.hypot(x + 0.5 - spawnX, z + 0.5 - spawnZ);
                if (open2sky != null && open2sky == level && distance < nearest) {
                    nearest = distance;
                    nearestKey = current;
                }
                for (long next : new long[] {key(x + 1, z), key(x - 1, z), key(x, z + 1), key(x, z - 1)}) {
                    int nextX = (int) (next >> 32);
                    int nextZ = (int) next;
                    if (visited.contains(next) || !loaded.contains(key(nextX >> 4, nextZ >> 4))) {
                        continue;
                    }
                    Block block = world.getBlockAt(nextX, level, nextZ);
                    if (block.getType() == Material.LAVA && block.getBlockData() instanceof Levelled levelled && levelled.getLevel() == 0) {
                        visited.add(next);
                        open.add(next);
                    }
                }
            }
            if (blocks >= minBlocks && nearest <= radius && (best == null || nearest < best.distance())) {
                best = new Report.Lava((int) (nearestKey >> 32), level, (int) nearestKey, blocks, nearest);
            }
        }
        return best;
    }

    private static long key(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }

    // ------------------------------------------------------------------ worlds

    private World create(World.Environment environment, long seed) {
        String name = PREFIX + Long.toString(System.nanoTime(), 36);
        World world = new WorldCreator(name).environment(environment).seed(seed).generateStructures(true).createWorld();
        if (world == null) {
            throw new IllegalStateException("the server refused to create a world");
        }
        world.setAutoSave(false);
        worldsBuilt++;
        Path parent = world.getWorldPath().toAbsolutePath().getParent();
        if (parent != null && worldParents.add(parent.toString())) {
            saveFolders();
        }
        return world;
    }

    private void discard(World world) {
        if (world == null) {
            return;
        }
        String folder = world.getWorldPath().toAbsolutePath().toString();
        if (!Bukkit.unloadWorld(world, false)) {
            log.warning("Could not unload " + world.getName() + "; its folder is removed at the next start.");
            return;
        }
        pendingDelete.add(folder);
        if (plugin.isEnabled()) {
            Bukkit.getScheduler().runTaskAsynchronously(plugin, this::deletePending);
        }
    }

    private void deletePending() {
        for (String folder : new ArrayList<>(pendingDelete)) {
            Path path = Path.of(folder);
            // Never delete anything this plugin did not create.
            if (!path.getFileName().toString().startsWith(PREFIX)) {
                pendingDelete.remove(folder);
                continue;
            }
            try {
                deleteTree(path);
                pendingDelete.remove(folder);
            } catch (IOException e) {
                // Still held open by the server; tried again after the next seed.
            }
        }
    }

    /** On startup: removes worlds a crash or a closed window left behind. */
    void cleanup() {
        List<String> parents = new ArrayList<>();
        if (foldersFile.isFile()) {
            try {
                parents.addAll(Files.readAllLines(foldersFile.toPath(), StandardCharsets.UTF_8));
            } catch (IOException e) {
                log.warning("Could not read " + foldersFile.getName() + ": " + e.getMessage());
            }
        }
        Set<String> loaded = new HashSet<>();
        for (World world : Bukkit.getWorlds()) {
            loaded.add(world.getWorldPath().toAbsolutePath().toString());
        }
        int removed = 0;
        for (String parent : parents) {
            if (parent.isBlank()) {
                continue;
            }
            worldParents.add(parent);
            Path directory = Path.of(parent);
            if (!Files.isDirectory(directory)) {
                continue;
            }
            try (Stream<Path> children = Files.list(directory)) {
                for (Path child : children.toList()) {
                    if (child.getFileName().toString().startsWith(PREFIX) && Files.isDirectory(child)
                            && !loaded.contains(child.toAbsolutePath().toString())) {
                        try {
                            deleteTree(child);
                            removed++;
                        } catch (IOException e) {
                            log.warning("Could not delete " + child + ": " + e.getMessage());
                        }
                    }
                }
            } catch (IOException e) {
                log.warning("Could not look through " + directory + ": " + e.getMessage());
            }
        }
        if (removed > 0) {
            log.info("Removed " + removed + " leftover search worlds.");
        }
    }

    void shutdown() {
        searching = false;
        if (producer != null) {
            producer.interrupt();
        }
    }

    private void saveFolders() {
        try {
            plugin.getDataFolder().mkdirs();
            Files.write(foldersFile.toPath(), worldParents, StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.warning("Could not write " + foldersFile.getName() + ": " + e.getMessage());
        }
    }

    private static void deleteTree(Path root) throws IOException {
        if (!Files.exists(root)) {
            return;
        }
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path directory, IOException error) throws IOException {
                Files.delete(directory);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    // ------------------------------------------------------------------ results

    private boolean known(long seed) {
        String text = String.valueOf(seed);
        for (Map<String, Object> result : results) {
            if (text.equals(result.get("seed"))) {
                return true;
            }
        }
        return false;
    }

    private void loadResults() {
        if (!resultsFile.isFile()) {
            return;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(resultsFile);
        for (Map<?, ?> row : yaml.getMapList("seeds")) {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("seed", String.valueOf(row.get("seed")));
            result.put("rank", row.get("rank") instanceof Number number ? number.doubleValue() : 0.0);
            List<String> lines = new ArrayList<>();
            if (row.get("lines") instanceof List<?> list) {
                for (Object line : list) {
                    lines.add(String.valueOf(line));
                }
            }
            result.put("lines", lines);
            results.add(result);
        }
    }

    private void record(Report report, Criteria wantedCriteria) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("seed", String.valueOf(report.seed));
        result.put("rank", report.sortKey());
        result.put("lines", report.lines(wantedCriteria));
        results.add(result);
        results.sort(Comparator.comparingDouble(row -> (Double) row.get("rank")));

        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("seeds", results);
        try {
            yaml.save(resultsFile);
            Files.write(textFile.toPath(), text(wantedCriteria), StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.warning("Could not write the results: " + e.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    private List<String> text(Criteria wantedCriteria) {
        List<String> text = new ArrayList<>();
        text.add("Seeds for Minecraft Java 26.3, shortest trips first.");
        text.add("Last search: " + wantedCriteria.describe() + ".");
        text.add("Each seed was built on a real 26.3 server; the iron is what the chests there hold"
                + (wantedCriteria.countGolems() ? ", plus 3 for every iron golem." : "."));
        text.add("Positions are the middle of the chunk a structure starts in, so allow some blocks either way.");
        text.add("");
        int number = 1;
        for (Map<String, Object> result : results) {
            List<String> lines = (List<String>) result.get("lines");
            for (int i = 0; i < lines.size(); i++) {
                text.add(i == 0 ? number + ") " + lines.get(i) : "   " + lines.get(i));
            }
            text.add("");
            number++;
        }
        text.add("To play them, add each one in game with:  /impostor seed add <seed>");
        text.add("or put them in the SpeedrunImpostor config.yml:");
        text.add("");
        text.add("world:");
        text.add("  seeds:");
        for (Map<String, Object> result : results) {
            text.add("    - \"" + result.get("seed") + "\"");
        }
        return text;
    }

    // ------------------------------------------------------------------ self test

    /**
     * Compares the maths with the game on random seeds: for every spot the maths names, the game is
     * asked where the structure of that region really is.
     */
    void selfTest(int seeds, CommandSender sender) {
        if (busy) {
            sender.sendMessage("SeedFinder is already working. Use /seedfinder stop first.");
            return;
        }
        busy = true;
        int[] tally = new int[6];
        selfTestNext(Math.max(1, seeds), new SplittableRandom(), tally, sender);
    }

    private void selfTestNext(int left, SplittableRandom random, int[] tally, CommandSender sender) {
        if (left == 0) {
            busy = false;
            sender.sendMessage("Self test: overworld spots " + tally[0] + " agree, " + tally[1] + " disagree; Nether spots "
                    + tally[2] + " agree, " + tally[3] + " bastion turned fortress, " + tally[4] + " disagree, "
                    + tally[5] + " empty.");
            return;
        }
        later(() -> {
            long seed = random.nextLong();
            World overworld = null;
            World nether = null;
            try {
                overworld = create(World.Environment.NORMAL, seed);
                for (Spread set : StructureMath.OVERWORLD) {
                    for (int regionX = -1; regionX <= 0; regionX++) {
                        for (int regionZ = -1; regionZ <= 0; regionZ++) {
                            Spot spot = StructureMath.potential(seed, set, regionX, regionZ);
                            Location from = new Location(overworld, spot.blockX(), 64, spot.blockZ());
                            for (String name : set.structures()) {
                                StructureSearchResult result = overworld.locateNearestStructure(from, structure(name), 0, false);
                                if (result == null) {
                                    continue;
                                }
                                boolean same = result.getLocation().getBlockX() >> 4 == spot.chunkX()
                                        && result.getLocation().getBlockZ() >> 4 == spot.chunkZ();
                                tally[same ? 0 : 1]++;
                                if (!same) {
                                    sender.sendMessage("  seed " + seed + " " + name + ": maths " + spot + ", game "
                                            + result.getLocation().getBlockX() + ", " + result.getLocation().getBlockZ());
                                }
                            }
                        }
                    }
                }
                nether = create(World.Environment.NETHER, seed);
                for (int regionX = -1; regionX <= 0; regionX++) {
                    for (int regionZ = -1; regionZ <= 0; regionZ++) {
                        Spot spot = StructureMath.potential(seed, StructureMath.NETHER_COMPLEX, regionX, regionZ);
                        boolean wantFortress = StructureMath.fortressPicked(seed, spot);
                        boolean fortress = locatedAt(nether, structure("fortress"), spot, true);
                        boolean bastion = locatedAt(nether, structure("bastion_remnant"), spot, true);
                        if (!fortress && !bastion) {
                            tally[5]++;
                            sender.sendMessage("  seed " + seed + " Nether: nothing at " + spot);
                        } else if (wantFortress == fortress && wantFortress != bastion) {
                            tally[2]++;
                        } else if (!wantFortress && fortress && !bastion) {
                            tally[3]++;
                        } else {
                            tally[4]++;
                            sender.sendMessage("  seed " + seed + " Nether " + spot + ": maths says "
                                    + (wantFortress ? "fortress" : "bastion") + ", game fortress=" + fortress + " bastion=" + bastion);
                        }
                    }
                }
            } catch (Throwable t) {
                log.log(Level.WARNING, "Self test failed on seed " + seed, t);
            } finally {
                discard(nether);
                discard(overworld);
            }
            selfTestNext(left - 1, random, tally, sender);
        });
    }
}
