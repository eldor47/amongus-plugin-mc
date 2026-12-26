package com.eldor.speedrunimpostor.world;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.game.TaskManager;
import com.eldor.speedrunimpostor.util.SafeLocations;
import io.papermc.paper.datapack.Datapack;
import io.papermc.paper.datapack.DatapackSource;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Barrel;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.AsyncStructureSpawnEvent;
import org.bukkit.event.world.LootGenerateEvent;
import org.bukkit.generator.structure.GeneratedStructure;
import org.bukkit.generator.structure.Structure;
import org.bukkit.inventory.ItemStack;
import org.bukkit.loot.LootContext;
import org.bukkit.loot.LootTable;
import org.bukkit.loot.Lootable;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.StructureSearchResult;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitOption;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Custom world generation for match worlds.
 *
 * <p>The plugin carries a datapack and puts it in the server's {@code datapacks} folder. A
 * server reads what a datapack says about world generation only when it starts, and what it
 * read then holds for every world it has. So a datapack cannot be switched on for one match and
 * off for the next. What can be decided for each world is whether a structure is built: the
 * server asks before it starts one. That is the switch here. The structures of the datapacks
 * named in the settings are built in a match world made with custom generation on, and nowhere
 * else: not in the lobby, and not in a match that is to be exactly what its seed gives.
 *
 * <p>What a datapack changes about the terrain, the biomes or the game's own structures is out
 * of reach of that switch, and holds for every world.
 */
public final class CustomGen implements Listener {
    /** The namespace of the plugin's own datapack, and the name of its folder. */
    public static final String NAMESPACE = "speedrunimpostor";
    /** Kept in the installed folder: what the datapack in the jar looked like when it was copied. */
    private static final String MARK = "installed.sha256";
    private static final String IN_JAR = "datapack/";
    /** Ground that was there before any structure: the players are not put on a roof when there is a choice. */
    private static final Set<Material> NATURAL = EnumSet.of(Material.GRASS_BLOCK, Material.DIRT, Material.COARSE_DIRT, Material.PODZOL,
            Material.SAND, Material.RED_SAND, Material.SNOW_BLOCK, Material.STONE, Material.GRAVEL, Material.TERRACOTTA, Material.MOSS_BLOCK,
            Material.MUD, Material.MYCELIUM, Material.ROOTED_DIRT, Material.SANDSTONE, Material.RED_SANDSTONE);
    /** Where a lava pool is tried, in blocks from the start: six chunks out first, never more than eight. */
    private static final int[] POOL_DISTANCES = {96, 80, 112, 64, 124, 48, 32, 20};
    /** The same distances by how near they are, as places in that list. */
    private static final int[] NEAREST_FIRST = {7, 6, 5, 3, 1, 0, 2, 4};
    /** How many directions are tried at each distance. */
    private static final int POOL_TURNS = 16;
    /** Fewer columns than this ending in a tree within 40 blocks of the start, and trees are planted. */
    private static final int ENOUGH_CANOPY = 60;
    private static final int TREES = 4;
    /** Without a stronghold to start near, the datapack's structure stands within this many blocks of the middle of the world. */
    private static final int MIDDLE_REACH = 500;
    /** How far from a point the game is asked for the datapack's structure, in squares of its grid (12 chunks each). */
    private static final int GRID_REACH = 3;
    /** The datapack's two structures for the Nether, by the name they have there and in the game. */
    private static final String FORTRESS = "fortress";
    private static final String BASTION = "bastion_remnant";
    /**
     * How far from where the players come out the first building of a fortress or a bastion may
     * stand, in blocks: nine and a half chunks, so that its middle is within twelve.
     */
    private static final int NETHER_REACH = 152;
    /** How far apart the two are kept at the least, in chunks from first building to first building. */
    private static final int NETHER_APART = 5;
    /** A buried treasure under more ground than this is brought up, to two blocks under it. */
    private static final int TREASURE_DEPTH = 4;
    /** How long after the world is made its structure's chests are looked into, in ticks. */
    private static final long CHEST_DELAY = 60L;
    /**
     * How far outside the space of a structure one of its chests may stand, in blocks. The
     * space the game notes for a ruined portal is eight blocks square, and its chest was found
     * more than eight blocks outside it. What keeps other chests out is the name of their loot.
     */
    private static final int CHEST_MARGIN = 16;
    /**
     * The game puts at most one structure of a kind in each square of a grid, and in the Overworld
     * no grid is finer than this, in blocks: the ocean ruins' 20 chunks. A village has 34.
     */
    public static final int GRID = 20 * 16;
    /** But for these, which may be in any chunk. */
    private static final Set<String> ANY_CHUNK = Set.of("mineshaft", "mineshaft_mesa", "buried_treasure");

    private final SpeedrunImpostorPlugin plugin;
    /**
     * The match worlds made with custom generation on, by name, and the seed type each was
     * made for. Read from the threads that generate chunks.
     */
    private final Map<String, Plan> worlds = new ConcurrentHashMap<>();
    /** What was found and built for each match Overworld, by name. */
    private final Map<String, Site> sites = new ConcurrentHashMap<>();
    /** Starts with no seed type that got a lava pool all the same: where the seed put the spawn. */
    private final Map<String, Site> plain = new ConcurrentHashMap<>();
    /** Where each of the datapack's structures that was built stands: world name -> structure id -> its middle. */
    private final Map<String, Map<String, Location>> places = new ConcurrentHashMap<>();
    /** The fortress and the bastion built for each match Nether, by its name, until they have been opened up. */
    private final Map<String, Map<String, GeneratedStructure>> netherBuilt = new ConcurrentHashMap<>();
    /** An admin's choice for the next match, or null. */
    private SeedType forced;
    /** The datapack namespaces whose structures are switched per world. */
    private volatile Set<String> namespaces = Set.of(NAMESPACE);
    /** True when the server has loaded the plugin's datapack. */
    private boolean loaded;
    /** True when the datapack on disk is newer than what the server loaded at its start. */
    private boolean restartNeeded;
    /** True when the game's own structures stand on the grids the game gives them, as far as can be told. */
    private boolean usualGrids;

    public CustomGen(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
    }

    // ------------------------------------------------------------------ the datapack

    /** Called once at startup, with the plugin's own jar: puts the datapack in place when it is missing or older. */
    public void install(File jar) {
        loadSettings();
        loaded = structure(NAMESPACE, "village_plains") != null;
        usualGrids = usualGrids();
        if (!plugin.settings().customGen) {
            return;
        }
        try {
            Path folder = datapacks().resolve(NAMESPACE);
            Map<String, byte[]> files = read(jar);
            if (files.isEmpty()) {
                plugin.getLogger().warning("Custom world generation: this jar carries no datapack.");
                return;
            }
            String fingerprint = fingerprint(files);
            Path mark = folder.resolve(MARK);
            String installed = Files.isRegularFile(mark) ? Files.readString(mark, StandardCharsets.UTF_8).trim() : "";
            if (!installed.equals(fingerprint)) {
                deleteTree(folder);
                for (Map.Entry<String, byte[]> file : files.entrySet()) {
                    Path target = folder.resolve(file.getKey());
                    Files.createDirectories(target.getParent());
                    Files.write(target, file.getValue());
                }
                Files.writeString(mark, fingerprint + "\n", StandardCharsets.UTF_8);
                restartNeeded = true;
            }
            if (restartNeeded || !loaded) {
                plugin.getLogger().warning("Custom world generation: the datapack " + (restartNeeded ? "was put in " : "is in ") + folder
                        + (loaded ? ". The server still runs the older one: restart it once to load this one."
                        : ". The server reads datapacks only when it starts: restart it once. Until then match worlds are plain ones."));
            }
        } catch (IOException | RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "Custom world generation: the datapack could not be put in place. Match worlds stay plain.", e);
        }
    }

    /** Reads the setting that can change on a reload. */
    public void loadSettings() {
        Set<String> wanted = ConcurrentHashMap.newKeySet();
        wanted.add(NAMESPACE);
        for (String name : plugin.settings().customNamespaces) {
            if (name.equals(NamespacedKey.MINECRAFT)) {
                plugin.getLogger().warning("world.custom-generation.namespaces: 'minecraft' cannot be listed. The game's own structures are never switched off.");
            } else {
                wanted.add(name);
            }
        }
        namespaces = wanted;
    }

    /** True when the server has loaded the plugin's datapack, so that its structures can be built. */
    public boolean loaded() {
        return loaded;
    }

    /** One line for an admin about where custom generation stands, or null when there is nothing to say. */
    public String notice() {
        if (!plugin.settings().customGen || !plugin.settings().freshWorld) {
            return null;
        }
        if (!loaded) {
            return "<yellow>Custom world generation is on, but the server has not loaded its datapack yet: <white>restart the server once</white>.";
        }
        return restartNeeded ? "<yellow>A newer datapack for world generation is installed: <white>restart the server once</white> to load it." : null;
    }

    /** The folder the server reads datapacks from: next to the level.dat of its first world. */
    public Path datapacks() {
        World first = Bukkit.getWorlds().get(0);
        Path at = first.getWorldPath().toAbsolutePath();
        for (int up = 0; up < 5 && at != null; up++, at = at.getParent()) {
            if (Files.isRegularFile(at.resolve("level.dat"))) {
                return at.resolve("datapacks");
            }
        }
        return Bukkit.getWorldContainer().toPath().toAbsolutePath().resolve(first.getName()).resolve("datapacks");
    }

    /** The datapack's files in the jar: path inside the pack -> contents, in a fixed order. */
    private static Map<String, byte[]> read(File jar) throws IOException {
        Map<String, byte[]> files = new TreeMap<>();
        try (ZipFile zip = new ZipFile(jar)) {
            for (ZipEntry entry : zip.stream().toList()) {
                if (entry.isDirectory() || !entry.getName().startsWith(IN_JAR)) {
                    continue;
                }
                try (InputStream in = zip.getInputStream(entry)) {
                    files.put(entry.getName().substring(IN_JAR.length()), in.readAllBytes());
                }
            }
        }
        return files;
    }

    private static String fingerprint(Map<String, byte[]> files) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (Map.Entry<String, byte[]> file : files.entrySet()) {
                digest.update(file.getKey().getBytes(StandardCharsets.UTF_8));
                digest.update((byte) 0);
                digest.update(file.getValue());
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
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

    // ------------------------------------------------------------------ which world gets what

    /** What a match world was made for. The type is null when no seed type is wanted. */
    private static final class Plan {
        private static final long NOWHERE = Long.MIN_VALUE;
        final SeedType type;
        /**
         * The chunk in which the datapack's structure of that type was let through. The
         * datapack offers a place in every 12 by 12 chunks and one is to be built: the first
         * that is asked about inside the area. Set from the threads that generate chunks.
         */
        final AtomicLong built = new AtomicLong(NOWHERE);
        /**
         * The area: block x and z of a point, and how near to it and how far from it the
         * structure may stand. Round the middle of the world, or a ring round a stronghold.
         * Null while it is not known, and then nothing is let through.
         */
        volatile double[] zone;
        /** The stronghold the match starts near, or null. */
        volatile Location stronghold;
        /** For the log, when nothing was built: how many places of the seed type the game asked about, and how many lay in the area. */
        final java.util.concurrent.atomic.AtomicInteger startAsked = new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicInteger startInArea = new java.util.concurrent.atomic.AtomicInteger();

        Plan(SeedType type) {
            this.type = type;
        }

        SeedType type() {
            return type;
        }

        /** True for the first chunk inside the area that asks, and for that chunk ever after. */
        synchronized boolean mayBuild(int chunkX, int chunkZ) {
            double[] area = zone;
            startAsked.incrementAndGet();
            if (area == null) {
                return false;
            }
            double away = Math.hypot(chunkX * 16 + 8 - area[0], chunkZ * 16 + 8 - area[1]);
            if (away < area[2] || away > area[3]) {
                return false;
            }
            startInArea.incrementAndGet();
            long here = ((long) chunkX << 32) | (chunkZ & 0xFFFFFFFFL);
            if (built.get() != NOWHERE) {
                return built.get() == here;
            }
            built.set(here);
            return true;
        }

        /**
         * Where a portal at the match's start comes out in the Nether, block x and z. Null until
         * the start is decided, which is after the Nether has been made: until then none of the
         * datapack's places there is let through.
         */
        volatile int[] netherPoint;
        /** For the log, when nothing could be built: how many places the game asked about, and when. */
        final java.util.concurrent.atomic.AtomicInteger askedEarly = new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicInteger asked = new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicInteger fortressNear = new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicInteger bastionNear = new java.util.concurrent.atomic.AtomicInteger();
        final AtomicLong fortress = new AtomicLong(NOWHERE);
        final AtomicLong bastion = new AtomicLong(NOWHERE);

        /**
         * One fortress and one bastion: each the first of its kind that is asked about within
         * reach of where the players come out, and not within a few chunks of the other.
         *
         * <p>A place that is refused is gone for good: the game does not ask about a chunk
         * twice. So nothing is refused that does not have to be. Keeping the two on opposite
         * sides of a line through the spot was tried and threw half the places away: a seed
         * with six places for a fortress in reach had all six on the bastion's side. One at a
         * time, because two threads may be asking.
         */
        synchronized boolean mayBuildNether(boolean isFortress, int chunkX, int chunkZ) {
            int[] point = netherPoint;
            (point == null ? askedEarly : asked).incrementAndGet();
            if (point == null || Math.hypot(chunkX * 16 + 8 - point[0], chunkZ * 16 + 8 - point[1]) > NETHER_REACH) {
                return false;
            }
            (isFortress ? fortressNear : bastionNear).incrementAndGet();
            AtomicLong mine = isFortress ? fortress : bastion;
            long here = ((long) chunkX << 32) | (chunkZ & 0xFFFFFFFFL);
            if (mine.get() != NOWHERE) {
                return mine.get() == here;
            }
            long other = (isFortress ? bastion : fortress).get();
            if (other != NOWHERE && Math.hypot(chunkX - (int) (other >> 32), chunkZ - (int) other) < NETHER_APART) {
                return false;
            }
            mine.set(here);
            return true;
        }
    }

    /**
     * Match worlds are about to be created. With custom generation on, the structures of the
     * listed datapacks may be built in them, and a seed type is picked. Has to be called before
     * the worlds exist: the chunks around their spawn are generated while they are made.
     */
    public boolean begin(List<String> worldNames) {
        if (!plugin.settings().customGen) {
            return false;
        }
        List<SeedType> types = plugin.settings().seedTypes;
        SeedType type = forced != null ? forced : types.isEmpty() ? null : types.get(ThreadLocalRandom.current().nextInt(types.size()));
        forced = null;
        Plan plan = new Plan(type);
        // Near the middle of the world the area is known now, and has to be: making the world
        // asks about the places there. Near a stronghold it is known once the world exists,
        // and nothing out there is asked about before that.
        if (plugin.settings().strongholdDistance[1] <= 0) {
            plan.zone = new double[] {0, 0, 0, MIDDLE_REACH};
        }
        for (String name : worldNames) {
            worlds.put(name, plan);
        }
        return true;
    }

    /** The seed type of the next match, whatever the settings say. Null gives the choice back to them. */
    public void forceNext(SeedType type) {
        forced = type;
    }

    public SeedType forced() {
        return forced;
    }

    /** The world is gone, or was never made. */
    public void forget(String worldName) {
        worlds.remove(worldName);
        sites.remove(worldName);
        plain.remove(worldName);
        places.remove(worldName);
        netherBuilt.remove(worldName);
    }

    /** True for a structure of the plugin's datapack. Those are not to be searched for: see {@link #where}. */
    public boolean owns(Structure structure) {
        NamespacedKey key = key(structure);
        return key != null && key.getNamespace().equals(NAMESPACE);
    }

    /**
     * Where the one of this structure that was built in this world stands, or null when none
     * was. The compass, the hints and the tasks ask here instead of asking the game.
     */
    public Location where(World world, Structure structure) {
        NamespacedKey key = key(structure);
        Map<String, Location> built = world == null || key == null ? null : places.get(world.getName());
        Location at = built == null ? null : built.get(key.toString());
        return at == null ? null : at.clone();
    }

    /** True for a structure that stands on a grid in this world, and on one whose squares are no smaller than {@link #GRID}. */
    public boolean onGrid(World world, Structure structure) {
        if (!usualGrids || world.getEnvironment() != World.Environment.NORMAL) {
            return false;
        }
        NamespacedKey key = key(structure);
        return key != null && key.getNamespace().equals(NamespacedKey.MINECRAFT) && !ANY_CHUNK.contains(key.getKey());
    }

    /**
     * False when a datapack may have put the game's structures closer together: one that has
     * structure sets, whatever is in them, or one that cannot be looked into, such as another
     * plugin's. The plugin's own has them for its own structures only. Asked once, at startup,
     * as that is when the server reads them.
     */
    private boolean usualGrids() {
        for (Datapack pack : Bukkit.getDatapackManager().getPacks()) {
            String name = pack.getName();
            boolean ofTheGame = pack.getSource() == DatapackSource.BUILT_IN || pack.getSource() == DatapackSource.FEATURE;
            if (!ofTheGame && !name.equals("file/" + NAMESPACE)
                    && (!name.startsWith("file/") || structureSets(datapacks().resolve(name.substring(5))))) {
                return false;
            }
        }
        return true;
    }

    /** True for a datapack, a folder or a .zip, that has structure sets, and for one that cannot be read. */
    private static boolean structureSets(Path pack) {
        try {
            if (Files.isDirectory(pack)) {
                try (Stream<Path> walk = Files.walk(pack, FileVisitOption.FOLLOW_LINKS)) {
                    return walk.anyMatch(path -> path.endsWith(Path.of("worldgen", "structure_set")));
                }
            }
            try (ZipFile zip = new ZipFile(pack.toFile())) {
                return zip.stream().anyMatch(entry -> entry.getName().contains("/worldgen/structure_set/"));
            }
        } catch (IOException | RuntimeException e) {
            return true;
        }
    }

    /** True for a match world that was made with custom generation on. */
    public boolean custom(World world) {
        return world != null && worlds.containsKey(world.getName());
    }

    /** Runs on whichever thread is generating the chunk: only reads. */
    @EventHandler(ignoreCancelled = true)
    public void onStructure(AsyncStructureSpawnEvent event) {
        NamespacedKey key = key(event.getStructure());
        if (key == null || !namespaces.contains(key.getNamespace())) {
            return;
        }
        Plan plan = worlds.get(event.getWorld().getName());
        if (plan == null) {
            // The lobby, or a match that is to be what its seed gives.
            event.setCancelled(true);
        } else if (key.getNamespace().equals(NAMESPACE)) {
            // Of the plugin's own structures only those of the seed type this world was made for.
            SeedType type = plan.type();
            boolean fortress = key.getKey().equals(FORTRESS);
            if (fortress || key.getKey().equals(BASTION)) {
                if (!plan.mayBuildNether(fortress, event.getChunkX(), event.getChunkZ())) {
                    event.setCancelled(true);
                }
            } else if (type == null || !type.inDatapack || !key.getKey().startsWith(type.prefix)
                    || !plan.mayBuild(event.getChunkX(), event.getChunkZ())) {
                event.setCancelled(true);
            }
        }
    }

    private static NamespacedKey key(Structure structure) {
        return RegistryAccess.registryAccess().getRegistry(RegistryKey.STRUCTURE).getKey(structure);
    }

    private static Structure structure(String namespace, String name) {
        Registry<Structure> registry = RegistryAccess.registryAccess().getRegistry(RegistryKey.STRUCTURE);
        return registry.get(new NamespacedKey(namespace, name));
    }

    // ------------------------------------------------------------------ the seed type

    /** What a match starts next to, and what was built around it. */
    private static final class Site {
        final SeedType type;
        final String structure;
        final BoundingBox box;
        final Location centre;
        final Location spawn;
        /** Ingots still owed to the first chest that is opened in the structure. */
        int ironOwed;
        final List<Location> pools = new ArrayList<>();
        /** True when a pool is the plain kind, not a lake as the game makes them. */
        boolean dug;
        int trees;

        Site(SeedType type, String structure, BoundingBox box, Location centre, Location spawn) {
            this.type = type;
            this.structure = structure;
            this.box = box;
            this.centre = centre;
            this.spawn = spawn;
        }
    }

    private record Found(Location at, Structure structure, String name) {
    }

    /**
     * Moves the world's spawn next to a structure of the seed type the world was made for. For
     * a village and a ruined portal that is the one the datapack puts near the middle of the
     * world; for the others, and where the datapack's could not be used, the nearest one the
     * seed has. A type with nothing usable in reach gives way to another from the list.
     */
    public void settle(World world) {
        Plan plan = worlds.get(world.getName());
        if (plan == null) {
            return;
        }
        if (plan.type() != null) {
            settleStart(world, plan);
        }
        // Known before the Nether is made, and that matters: making a world asks about every
        // structure within some eight chunks of its middle, which is where the players come
        // out. Asked before this is known, all those places would be refused for good.
        if (plugin.settings().netherStructures) {
            Location start = world.getSpawnLocation();
            plan.netherPoint = new int[] {Math.floorDiv(start.getBlockX(), 8), Math.floorDiv(start.getBlockZ(), 8)};
        }
    }

    /**
     * A fortress and a bastion near where the players come out of their portal, which is the
     * start divided by eight. The datapack offers a place every few chunks, and the first of
     * each kind that the game asks about within reach is let through: while the Nether is
     * made, or here, when the game is asked for the nearest of each.
     */
    public void settleNether(World world, World nether) {
        Plan plan = worlds.get(world.getName());
        if (plan == null || plan.netherPoint == null || nether == null) {
            return;
        }
        int x = plan.netherPoint[0];
        int z = plan.netherPoint[1];
        Location out = new Location(nether, x, 64, z);
        StringBuilder said = new StringBuilder("Nether: a portal at the start comes out near " + x + ", " + z + ".");
        Map<String, GeneratedStructure> built = new TreeMap<>();
        for (String name : new String[] {FORTRESS, BASTION}) {
            String label = name.equals(FORTRESS) ? "fortress" : "bastion";
            Structure structure = structure(NAMESPACE, name);
            StructureSearchResult found = structure == null ? null : nether.locateNearestStructure(out, structure, 0, false);
            if (found == null) {
                said.append(structure == null ? " The datapack's " + label + " is not loaded." : " No place for a " + label + " within reach of it"
                        + " (the game asked about " + plan.asked.get() + " places; within reach were "
                        + (name.equals(FORTRESS) ? plan.fortressNear : plan.bastionNear).get() + " for a " + label + ", each too close to the other structure; and about "
                        + plan.askedEarly.get() + " before the start was known).");
                continue;
            }
            Location at = found.getLocation();
            for (GeneratedStructure one : nether.getStructures(at.getBlockX() >> 4, at.getBlockZ() >> 4, structure)) {
                built.put(label, one);
                at = new Location(nether, one.getBoundingBox().getCenterX(), 64, one.getBoundingBox().getCenterZ());
                break;
            }
            places.computeIfAbsent(nether.getName(), unused -> new ConcurrentHashMap<>()).put(NAMESPACE + ":" + name, at.clone());
            said.append(" A ").append(label).append(" at ").append(at.getBlockX()).append(", ").append(at.getBlockZ()).append(", ")
                    .append(Math.round(distance(at, out))).append(" blocks from there.");
        }
        netherBuilt.put(nether.getName(), built);
        plugin.getLogger().info(said.toString());
    }

    /**
     * Opens up part of the fortress and the bastion where rock covers them, in the background.
     * Called when the match world is ready; the work starts a little later, so that it does not
     * take the server's attention while the players arrive in the Overworld.
     */
    public void openNether(World nether) {
        Map<String, GeneratedStructure> built = netherBuilt.remove(nether.getName());
        if (built == null || built.isEmpty() || !plugin.settings().netherOpen) {
            return;
        }
        Random random = new Random(nether.getSeed() ^ 0x0be7L);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (Bukkit.getWorld(nether.getUID()) == null) {
                return;
            }
            for (Map.Entry<String, GeneratedStructure> one : built.entrySet()) {
                try {
                    NetherOpening.open(plugin, nether, one.getKey(), one.getValue(), random, line -> plugin.getLogger().info(line));
                } catch (RuntimeException e) {
                    plugin.getLogger().log(Level.WARNING, "Nether: the " + one.getKey() + " could not be opened up.", e);
                }
            }
        }, 200L);
    }

    private void settleStart(World world, Plan plan) {
        Location oldSpawn = world.getSpawnLocation();
        int[] band = plugin.settings().strongholdDistance;
        // The strongholds of the first ring, nearest first. A village, a ruined portal or a
        // desert temple is built beside the nearest. A shipwreck or a buried treasure has to
        // be there already, and strongholds lie inland: so all three are tried for one.
        List<Location> holds = band[1] > 0 ? strongholds(world, oldSpawn) : List.of();
        Location hold = null;
        Location around = new Location(world, 0, 64, 0);
        Site site = null;
        if (holds.isEmpty()) {
            plan.zone = new double[] {0, 0, 0, MIDDLE_REACH};
            if (band[1] > 0) {
                plugin.getLogger().info("Stronghold: the game named none for " + world.getName() + ", so the match starts near the middle of the world.");
            }
            site = find(world, plan.type(), true, around, null, band);
        }
        for (int i = 0; i < holds.size() && site == null; i++) {
            Location tried = holds.get(i);
            // The point the start is looked for around: a place at the distance wanted from the
            // stronghold, in a direction of the seed's own.
            double turn = new Random(world.getSeed() ^ 0x57a27L).nextDouble() * Math.PI * 2;
            double out = (band[0] + band[1]) / 2.0;
            Location from = tried.clone().add(Math.cos(turn) * out, 0, Math.sin(turn) * out);
            plan.zone = new double[] {tried.getX(), tried.getZ(), band[0], band[1]};
            site = find(world, plan.type(), true, from, tried, band);
            if (site != null || i == 0) {
                hold = tried;
                around = from;
            }
        }
        if (hold != null) {
            // Whatever is built or found from here on is beside this one.
            plan.stronghold = hold;
            plan.zone = new double[] {hold.getX(), hold.getZ(), band[0], band[1]};
        }
        if (site == null) {
            // Another type instead, and of those the one whose structure is nearest: an ordinary
            // village a few hundred blocks off rather than a desert temple four thousand away.
            Location near = hold == null ? oldSpawn : around;
            Location beside = hold;
            Location about = around;
            for (SeedType type : plugin.settings().seedTypes) {
                Site other = type == plan.type() ? null : find(world, type, false, about, beside, band);
                if (other != null && (site == null || distance(other.centre, near) < distance(site.centre, near))) {
                    site = other;
                }
            }
            plugin.getLogger().info("Seed type " + plan.type().display + ": none in reach of " + (hold == null ? "the middle" : "the stronghold") + " of "
                    + world.getName() + " with ground to start on" + (plan.type().inDatapack ? " (the game asked about " + plan.startAsked.get()
                    + " places of the datapack's, " + plan.startInArea.get() + " of them in the area)" : "") + "."
                    + (site == null ? " Nor any other type: the spawn stays where it is."
                    : " The nearest other is a " + site.type.display.toLowerCase(Locale.ROOT) + "."));
        }
        if (site != null) {
            SeedType type = site.type;
            sites.put(world.getName(), site);
            if (site.structure.startsWith(NAMESPACE + ":")) {
                places.computeIfAbsent(world.getName(), name -> new ConcurrentHashMap<>()).put(site.structure, site.centre.clone());
            }
            site.ironOwed = plugin.settings().seedIron;
            // Facing the structure.
            float yaw = (float) Math.toDegrees(Math.atan2(-(site.centre.getX() - site.spawn.getX()), site.centre.getZ() - site.spawn.getZ()));
            world.setSpawnLocation(site.spawn.getBlockX(), site.spawn.getBlockY(), site.spawn.getBlockZ(), yaw);
            String why = !type.inDatapack || site.structure.startsWith(NAMESPACE + ":") ? ""
                    : type != plan.type() ? " (the nearest ordinary one: the world was made for a " + plan.type().display.toLowerCase(Locale.ROOT) + ")"
                    : loaded ? " (the datapack's could not be built in this seed; this is the nearest ordinary one)"
                    : " (the datapack is not loaded yet; this is the nearest ordinary one)";
            plugin.getLogger().info("Seed type: " + type.display + ". " + site.structure + " at " + site.centre.getBlockX() + ", " + site.centre.getBlockZ()
                    + ", " + Math.round(Math.hypot(site.centre.getX(), site.centre.getZ())) + " blocks from the middle of the world" + why
                    + "; the match starts at " + site.spawn.getBlockX() + ", " + site.spawn.getBlockY() + ", " + site.spawn.getBlockZ() + ".");
        }
        if (hold != null) {
            plugin.getLogger().info("Stronghold: the nearest is at " + hold.getBlockX() + ", " + hold.getBlockZ() + ", "
                    + Math.round(distance(hold, world.getSpawnLocation())) + " blocks from the start.");
        }
    }

    /**
     * The game's own stronghold nearest to this place. Nothing is built or moved for it: the
     * start goes to the stronghold, not the stronghold to the start, so that an eye of ender
     * and everything that reckons with where strongholds can be goes on working.
     */
    private Location nearestStronghold(World world, Location from) {
        try {
            StructureSearchResult found = world.locateNearestStructure(from, Structure.STRONGHOLD, 200, false);
            return found == null ? null : found.getLocation().add(8, 0, 8);
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "Stronghold: the game could not be asked where one is.", e);
            return null;
        }
    }

    /** The strongholds of the first ring, the nearest to this place first: the game puts three there, a third of a turn apart. */
    private List<Location> strongholds(World world, Location from) {
        List<Location> all = new ArrayList<>();
        Location first = nearestStronghold(world, from);
        if (first == null) {
            return all;
        }
        all.add(first);
        Location middle = new Location(world, 0, first.getY(), 0);
        for (int turn : new int[] {120, 240}) {
            Location next = nearestStronghold(world, turned(first, middle, turn));
            boolean known = next == null;
            for (Location one : all) {
                known |= next != null && distance(one, next) < 200;
            }
            if (!known) {
                all.add(next);
            }
        }
        return all;
    }

    /** The stronghold the match in this Overworld starts near, or null when it starts near the middle of the world. */
    public Location stronghold(World world) {
        Plan plan = world == null ? null : worlds.get(world.getName());
        return plan == null ? null : plan.stronghold;
    }

    /** This point, carried round another by so many degrees. */
    private static Location turned(Location point, Location round, double degrees) {
        double dx = point.getX() - round.getX();
        double dz = point.getZ() - round.getZ();
        double cos = Math.cos(Math.toRadians(degrees));
        double sin = Math.sin(Math.toRadians(degrees));
        return new Location(point.getWorld(), round.getX() + dx * cos - dz * sin, point.getY(), round.getZ() + dx * sin + dz * cos);
    }

    /**
     * A structure of this type to start beside. {@code around} is where it is looked for; with
     * a stronghold to start near, that is one point on a circle round it, and the others on
     * that circle are tried as well.
     */
    private Site find(World world, SeedType type, boolean chosen, Location around, Location hold, int[] band) {
        Location oldSpawn = hold == null ? world.getSpawnLocation() : around;
        List<Found> candidates = new ArrayList<>();
        // The datapack's is only there when the world was made for this type. Asking the game
        // for the nearest is what gets it built: the first place asked about inside the area.
        if (type.inDatapack && chosen) {
            for (int quarter = 0; quarter < (hold == null ? 1 : 4) && candidates.isEmpty(); quarter++) {
                candidates.addAll(locate(hold == null ? around : turned(around, hold, 90 * quarter), structures(type, true), GRID_REACH));
            }
        }
        boolean coast = type == SeedType.SHIPWRECK || type == SeedType.BURIED_TREASURE;
        if (candidates.isEmpty()) {
            List<Location> from = new ArrayList<>(List.of(oldSpawn));
            if (hold != null) {
                // All the way round the stronghold, at the distance wanted, and for a coast further out too.
                for (int i = 1; i < 4; i++) {
                    from.add(turned(around, hold, 90 * i));
                }
                if (coast) {
                    for (int i = 0; i < 4; i++) {
                        Location out = turned(around, hold, 45 + 90 * i);
                        from.add(hold.clone().add((out.getX() - hold.getX()) * 1.8, 0, (out.getZ() - hold.getZ()) * 1.8));
                    }
                }
            } else if (coast) {
                // One in the ice is passed over, so the nearest one is not enough: the game is
                // asked from eight more places around the start as well.
                for (int i = 0; i < 8; i++) {
                    from.add(oldSpawn.clone().add(Math.cos(Math.toRadians(45 * i)) * 480, 0, Math.sin(Math.toRadians(45 * i)) * 480));
                }
            }
            Set<String> seen = new HashSet<>();
            for (Location origin : from) {
                for (Found found : locate(origin, structures(type, false), type.reach)) {
                    if (seen.add(found.at().getBlockX() + "," + found.at().getBlockZ())) {
                        candidates.add(found);
                    }
                }
            }
            if (hold != null) {
                // Not on top of the stronghold and not far off: the nearer to the distance wanted, the better.
                double out = (band[0] + band[1]) / 2.0;
                // A coast is where it is: a wreck or a treasure may be twice as far out as a village.
                int furthest = band[1] + (coast ? band[1] : 300);
                candidates.removeIf(found -> distance(found.at(), hold) < Math.max(150, band[0] - 200) || distance(found.at(), hold) > furthest);
                candidates.sort(Comparator.comparingDouble(found -> Math.abs(distance(found.at(), hold) - out)));
            } else {
                candidates.sort(Comparator.comparingDouble(found -> Math.hypot(found.at().getX() - oldSpawn.getX(), found.at().getZ() - oldSpawn.getZ())));
            }
        }
        for (Found found : candidates) {
            // A wreck under an ice sheet or a chest under a frozen beach is no start for a run.
            if (coast && icy(world, found.at().getBlockX(), found.at().getBlockZ())) {
                continue;
            }
            BoundingBox box = box(world, found);
            // A village is found by its first building, and that is its middle. The others by a corner.
            Location centre = type == SeedType.VILLAGE ? found.at().clone()
                    : new Location(world, box.getCenterX(), box.getCenterY(), box.getCenterZ());
            // Half of the game's own ruined portals are under the ground, where nobody would find them.
            Block above = type == SeedType.RUINED_PORTAL ? Landscaping.ground(world, centre.getBlockX(), centre.getBlockZ()) : null;
            if (above != null && box.getMaxY() < above.getY() - 2) {
                continue;
            }
            Location spot = spotBeside(type, centre, box, oldSpawn);
            if (spot != null && !(coast && icy(world, spot.getBlockX(), spot.getBlockZ()))) {
                return new Site(type, found.name(), box, centre, spot);
            }
        }
        return null;
    }

    /** True where the biome at sea level is one of ice and snow. Read from the seed: no chunk is loaded for it. */
    private static boolean icy(World world, int x, int z) {
        String biome = world.getBiome(x, 63, z).getKey().getKey();
        return biome.contains("frozen") || biome.contains("snowy") || biome.contains("ice") || biome.equals("grove") || biome.equals("jagged_peaks");
    }

    /** The structures of this type: the plugin's datapack's, or the game's. */
    private static List<Structure> structures(SeedType type, boolean ours) {
        List<Structure> found = new ArrayList<>();
        for (Structure structure : TaskManager.structuresStartingWith(type.prefix)) {
            NamespacedKey key = key(structure);
            if (key == null || key.getKey().endsWith("_nether")) {
                continue;
            }
            if (ours ? key.getNamespace().equals(NAMESPACE) : key.getNamespace().equals(NamespacedKey.MINECRAFT)) {
                found.add(structure);
            }
        }
        return found;
    }

    /** The nearest of each of these structures, where there is one in reach. */
    private static List<Found> locate(Location from, List<Structure> structures, int reach) {
        List<Found> all = new ArrayList<>();
        for (Structure structure : structures) {
            StructureSearchResult result = from.getWorld().locateNearestStructure(from, structure, reach, false);
            if (result != null) {
                NamespacedKey key = key(result.getStructure());
                all.add(new Found(result.getLocation(), result.getStructure(), key == null ? "a structure" : key.toString()));
            }
        }
        return all;
    }

    /** The space the structure takes up, or a chunk's worth around where it was found when the game does not say. */
    private static BoundingBox box(World world, Found found) {
        for (GeneratedStructure built : world.getStructures(found.at().getBlockX() >> 4, found.at().getBlockZ() >> 4, found.structure())) {
            return built.getBoundingBox().clone();
        }
        return BoundingBox.of(found.at().clone().add(8, 0, 8), 8, 32, 8);
    }

    /**
     * A place to stand beside the structure: at the first of the type's distances that has
     * ground, on the side the old spawn was on when there is ground there, otherwise further
     * round. Natural ground is taken before a roof, and nothing inside the structure itself,
     * except in a village, which is all around.
     */
    private Location spotBeside(SeedType type, Location centre, BoundingBox box, Location oldSpawn) {
        World world = centre.getWorld();
        int ceiling = plugin.meetings().roomFloor(world) - 2;
        double towards = Math.atan2(oldSpawn.getZ() - centre.getZ(), oldSpawn.getX() - centre.getX());
        Location roof = null;
        for (int distance : startDistances(type, world)) {
            for (int step = 0; step < 8; step++) {
                // 0, +45, -45, +90, -90, ... degrees from the side the old spawn was on.
                double angle = towards + Math.toRadians(45) * ((step + 1) / 2) * (step % 2 == 0 ? -1 : 1);
                int x = (int) Math.floor(centre.getX() + Math.cos(angle) * distance);
                int z = (int) Math.floor(centre.getZ() + Math.sin(angle) * distance);
                if (type != SeedType.VILLAGE && box.clone().expand(1, 400, 1).contains(x + 0.5, box.getCenterY(), z + 0.5)) {
                    continue;
                }
                Location ground = SafeLocations.surface(world, x, z, ceiling);
                if (ground == null) {
                    continue;
                }
                if (NATURAL.contains(ground.getBlock().getRelative(BlockFace.DOWN).getType())) {
                    return ground;
                }
                if (roof == null) {
                    roof = ground;
                }
            }
        }
        return roof;
    }

    /**
     * How far from the structure the start is looked for, nearest choice first. A village, a
     * ruined portal and a desert temple are built wherever the plugin wants them, and right
     * beside the start they are found before anyone has looked: so the start is put somewhere
     * between beside it and world.custom-generation.structure-distance blocks away, a distance
     * of its own for every seed. A shipwreck and a buried treasure stay where they are found.
     */
    private int[] startDistances(SeedType type, World world) {
        int near = type.spawnDistances[0];
        int far = plugin.settings().structureDistance;
        if (!type.inDatapack || far <= near) {
            return type.spawnDistances;
        }
        int picked = near + new Random(world.getSeed() ^ 0xd157L).nextInt(far - near + 1);
        List<Integer> tried = new ArrayList<>(List.of(picked));
        for (int step = 12; step <= far - near; step += 12) {
            if (picked - step >= near) {
                tried.add(picked - step);
            }
            if (picked + step <= far) {
                tried.add(picked + step);
            }
        }
        for (int distance : type.spawnDistances) {
            tried.add(distance);
        }
        return tried.stream().mapToInt(Integer::intValue).toArray();
    }

    /** The chunks the structure stands in, to be loaded before the match starts: {x, z} each. */
    public List<int[]> chunksToLoad(World world) {
        Site site = sites.get(world.getName());
        List<int[]> chunks = new ArrayList<>();
        if (site == null) {
            return chunks;
        }
        // With some room around it: a ruined portal's chest can stand a few blocks outside what
        // the game notes as the portal's space.
        int minX = (int) Math.floor(site.box.getMinX() - CHEST_MARGIN) >> 4;
        int maxX = (int) Math.floor(site.box.getMaxX() + CHEST_MARGIN) >> 4;
        int minZ = (int) Math.floor(site.box.getMinZ() - CHEST_MARGIN) >> 4;
        int maxZ = (int) Math.floor(site.box.getMaxZ() + CHEST_MARGIN) >> 4;
        // A village is the largest, at some ten chunks a side. More than that is not a structure to wait for.
        if ((maxX - minX + 1) * (maxZ - minZ + 1) > 196) {
            return chunks;
        }
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                chunks.add(new int[] {x, z});
            }
        }
        return chunks;
    }

    /**
     * Called when the chunks around the start are loaded: the lava pool, trees where there are
     * none, and a look into the structure's chests for the iron.
     */
    public void finish(World world) {
        // Custom generation is on for this world when it was planned for (begin).
        boolean custom = worlds.containsKey(world.getName());
        Site site = sites.containsKey(world.getName()) ? sites.get(world.getName()) : plainStart(world, custom);
        if (site == null) {
            return;
        }
        Random random = new Random(world.getSeed() ^ 0x5eedL);
        // Trees may stand among a village's houses. Lava may not.
        BoundingBox keepClear = site.type == SeedType.VILLAGE ? null : site.box;
        int wanted = plugin.settings().lavaPools;
        double first = random.nextDouble() * Math.PI * 2;
        // A lake as the game makes them, with its stone around it. Only where none fits anywhere
        // near, on a small island for one, is a plain pool dug instead.
        // Four goes: a lake; a plain pool on level ground; a plain pool wherever there is land at
        // all, on a slope if it must be; and where even that finds nothing, a basin of stone
        // built on whatever is there, the nearest place first. A rock in the sea has little else.
        for (int go = 0; go < 4; go++) {
            boolean lake = go == 0;
            for (int n = 0; n < POOL_DISTANCES.length && site.pools.size() < wanted; n++) {
                int d = go == 3 ? NEAREST_FIRST[n] : n;
                for (int step = 0; step < POOL_TURNS && site.pools.size() < wanted; step++) {
                    double angle = first + Math.PI * 2 * step / POOL_TURNS;
                    int x = site.spawn.getBlockX() + (int) Math.round(Math.cos(angle) * POOL_DISTANCES[d]);
                    int z = site.spawn.getBlockZ() + (int) Math.round(Math.sin(angle) * POOL_DISTANCES[d]);
                    boolean near = false;
                    for (Location pool : site.pools) {
                        near |= Math.hypot(pool.getX() - x, pool.getZ() - z) < 40;
                    }
                    if (near || Math.hypot(site.centre.getX() - x, site.centre.getZ() - z) < 24
                            || (go < 3 && Landscaping.ground(world, x, z) == null)) {
                        continue;
                    }
                    Integer level = lake ? Landscaping.lavaLake(world, x, z, site.box, random)
                            : go == 3 ? Landscaping.lavaBasin(world, x, z, site.box)
                            : Landscaping.lavaPool(world, x, z, site.box, go == 1 ? 3 : 8);
                    if (level != null) {
                        site.pools.add(new Location(world, x, level, z));
                        site.dug |= !lake;
                    }
                }
            }
        }
        if (custom && plugin.settings().seedWood && Landscaping.canopy(world, site.spawn, 40) < ENOUGH_CANOPY) {
            site.trees = Landscaping.plantTrees(world, site.spawn, TREES, keepClear, random).size();
        }
        if (site.ironOwed > 0) {
            // Not yet. A chunk that was made while the world was created, put away and fetched
            // again does not list its chests for a moment: a ruined portal by the middle of the
            // world had none when it was looked at straight away, and its chest three seconds
            // later. So the chunks are held and looked into then, well before anyone is there.
            List<int[]> held = chunksToLoad(world);
            for (int[] at : held) {
                world.addPluginChunkTicket(at[0], at[1], plugin);
            }
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (Bukkit.getWorld(world.getUID()) == null) {
                    return;
                }
                try {
                    if (sites.get(world.getName()) == site && site.ironOwed > 0) {
                        checkIron(world, site, random);
                    }
                } catch (RuntimeException e) {
                    // The first chest that is opened is still given the iron.
                    plugin.getLogger().log(Level.WARNING, "Seed type: " + site.type.display + ". Its chests could not be looked into.", e);
                } finally {
                    for (int[] at : held) {
                        world.removePluginChunkTicket(at[0], at[1], plugin);
                    }
                }
            }, CHEST_DELAY);
        }
        StringBuilder said = new StringBuilder(site.type == null ? "No seed type: the start is where the seed puts it"
                + (custom ? "." : " (custom generation is off).") : "Seed type: " + site.type.display + ".");
        if (wanted > 0) {
            said.append(site.pools.isEmpty() ? " No level ground for a lava pool within 8 chunks of the start."
                    : site.dug ? " Lava pool (a plain one: no room for a lake here) at" : " Lava pool at");
            for (Location pool : site.pools) {
                said.append(' ').append(pool.getBlockX()).append(", ").append(pool.getBlockY()).append(", ").append(pool.getBlockZ())
                        .append(" (").append(Math.round(distance(pool, site.spawn))).append(" blocks from the start)");
            }
            said.append(site.pools.isEmpty() ? "" : ".");
        }
        if (site.trees > 0) {
            said.append(" Trees planted by the start: ").append(site.trees).append('.');
        }
        plugin.getLogger().info(said.toString());
    }

    /**
     * True for a place above, in or below the structure, with this much room around it. The
     * height is left out: the game notes a buried treasure at a height its chest is not at.
     */
    private static boolean over(BoundingBox box, Location at, int margin) {
        return at.getX() >= box.getMinX() - margin && at.getX() <= box.getMaxX() + margin
                && at.getZ() >= box.getMinZ() - margin && at.getZ() <= box.getMaxZ() + margin;
    }

    private static double distance(Location a, Location b) {
        return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ());
    }

    /**
     * The structure's chests are looked into when the world is made: each one's loot is rolled
     * now instead of when somebody opens it, which is the only way to know what it holds. A
     * village has many, and most hold bread; a desert temple has four. When none of them has
     * the iron, the one that has the most is given the rest, in a village a smith's chest
     * before another. A village without a single chest gets a barrel beside its bell.
     */
    private void checkIron(World world, Site site, Random random) {
        int wanted = site.ironOwed;
        Location bell = null;
        Block best = null;
        int bestIron = -1;
        boolean bestSmith = false;
        int chests = 0;
        int chunks = 0;
        int looked = 0;
        List<String> others = new ArrayList<>();
        for (int[] at : chunksToLoad(world)) {
            chunks++;
            // Generated a moment ago, when the chunks around the start were loaded, but a chunk
            // that nobody is near is put away again at once: so it is fetched, not asked for.
            if (!world.isChunkGenerated(at[0], at[1])) {
                continue;
            }
            looked++;
            for (BlockState state : world.getChunkAt(at[0], at[1]).getTileEntities()) {
                if (!over(site.box, state.getLocation(), CHEST_MARGIN)) {
                    continue;
                }
                if (state.getType() == Material.BELL && (bell == null || distance(state.getLocation(), site.centre) < distance(bell, site.centre))) {
                    bell = state.getLocation();
                }
                if (!(state instanceof Lootable lootable) || !(state instanceof Container container) || !belongs(lootable.getLootTable(), site.type)) {
                    // Named in the log when no chest of the structure turns up, to show what was there instead.
                    if (state instanceof Container && others.size() < 4) {
                        LootTable loot = state instanceof Lootable other ? other.getLootTable() : null;
                        others.add(state.getType().name().toLowerCase(Locale.ROOT) + " at " + state.getX() + ", " + state.getY() + ", " + state.getZ()
                                + (loot == null ? " without loot to roll" : " with " + loot.getKey().getKey()));
                    }
                    continue;
                }
                LootTable table = lootable.getLootTable();
                table.fillInventory(container.getSnapshotInventory(), random, new LootContext.Builder(state.getLocation()).build());
                lootable.setLootTable(null);
                state.update(true, false);
                chests++;
                int iron = ingots(container.getSnapshotInventory().getContents());
                String name = table.getKey().getKey();
                boolean smith = name.contains("smith") || name.contains("armorer");
                if (iron > bestIron || (iron == bestIron && smith && !bestSmith)) {
                    best = state.getBlock();
                    bestIron = iron;
                    bestSmith = smith;
                }
            }
        }
        String type = "Seed type: " + site.type.display + ". ";
        if (best == null) {
            if (site.type == SeedType.VILLAGE) {
                site.ironOwed = 0;
                barrel(world, site, bell != null ? bell : site.centre, wanted);
            } else {
                // Left owed: the first of its chests that is opened is given the iron then.
                plugin.getLogger().info(type + "None of its chests was found (" + looked + " of " + chunks + " chunks looked into, over "
                        + Math.round(site.box.getWidthX()) + " by " + Math.round(site.box.getWidthZ()) + " blocks at "
                        + Math.round(site.box.getMinX()) + ", " + Math.round(site.box.getMinZ())
                        + (others.isEmpty() ? "" : "; there instead: " + String.join("; ", others))
                        + "), so the first one that is opened is given the iron.");
            }
            return;
        }
        // Decided here: the chest that is opened first is not given anything more.
        site.ironOwed = 0;
        int sky = plugin.meetings().roomFloor(world) - 2;
        int lay = site.type == SeedType.BURIED_TREASURE ? cover(best, sky) : 0;
        if (lay > TREASURE_DEPTH) {
            best = raise(best, lay);
        }
        String where = best.getX() + ", " + best.getY() + ", " + best.getZ();
        if (lay > TREASURE_DEPTH) {
            where += " (it lay under " + lay + " blocks and was brought up to under 2)";
        }
        // A ruined portal sinks into the ground until it stands firm, and its chest with it.
        if (site.type == SeedType.RUINED_PORTAL && uncover(best, sky)) {
            where += " (it was buried, and has been dug out)";
        }
        if (bestIron >= wanted) {
            plugin.getLogger().info(type + "Chests: " + chests + ". The one at " + where + " holds " + bestIron + " iron ingots.");
        } else if (best.getState() instanceof Container container) {
            container.getSnapshotInventory().addItem(new ItemStack(Material.IRON_INGOT, wanted - bestIron));
            container.update(true, false);
            plugin.getLogger().info(type + "Chests: " + chests + ". None held " + wanted + " iron ingots: the one at "
                    + where + " had " + bestIron + " and was given " + (wanted - bestIron) + " more.");
        }
    }

    /**
     * True for the loot of a chest of this structure, going by its name ("chests/village/...",
     * "chests/shipwreck_supply"). A mineshaft can run under a village, and its chests are not
     * the village's.
     */
    private static boolean belongs(LootTable table, SeedType type) {
        return table != null && table.getKey().getKey().contains(type.prefix);
    }

    /**
     * How many blocks of ground lie over this chest, water and trees not counted. Nothing at or
     * above {@code sky} is ground: the meeting room hangs up there, right over a treasure that
     * the match starts beside, and its floor was once taken for the ground the chest lay under.
     */
    private static int cover(Block chest, int sky) {
        World world = chest.getWorld();
        int top = Math.min(world.getHighestBlockYAt(chest.getX(), chest.getZ(), HeightMap.OCEAN_FLOOR), sky - 1);
        for (; top > chest.getY(); top--) {
            Material type = world.getBlockAt(chest.getX(), top, chest.getZ()).getType();
            if (type.isSolid() && !Tag.LOGS.isTagged(type) && !Tag.LEAVES.isTagged(type)) {
                break;
            }
        }
        return top - chest.getY();
    }

    /**
     * A buried treasure can lie a long way down where the ground rose over it. This moves the
     * chest, with what is in it, up to two blocks under the ground, and puts stone where it was.
     */
    private static Block raise(Block chest, int lay) {
        Block up = chest.getRelative(0, lay - 2, 0);
        if (!(chest.getState() instanceof Container from)) {
            return chest;
        }
        ItemStack[] contents = from.getSnapshotInventory().getContents();
        org.bukkit.block.data.BlockData data = chest.getBlockData();
        from.getSnapshotInventory().clear();
        from.update(true, false);
        chest.setType(Material.STONE, false);
        up.setBlockData(data, false);
        if (up.getState() instanceof Container to) {
            to.getSnapshotInventory().setContents(contents);
            to.update(true, false);
        }
        return up;
    }

    /**
     * Takes away the ground over a chest, three blocks wide, up to the open air: earth, sand,
     * stone, leaves and plants, and nothing a ruin is built of. True when the chest was covered.
     */
    private static boolean uncover(Block chest, int sky) {
        World world = chest.getWorld();
        boolean covered = false;
        int top = Math.max(Math.min(world.getHighestBlockYAt(chest.getX(), chest.getZ(), HeightMap.MOTION_BLOCKING), sky - 1), chest.getY() + 2);
        for (int y = chest.getY() + 1; y <= top; y++) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    Block block = world.getBlockAt(chest.getX() + dx, y, chest.getZ() + dz);
                    Material type = block.getType();
                    boolean ground = Tag.DIRT.isTagged(type) || Tag.SAND.isTagged(type) || Tag.BASE_STONE_OVERWORLD.isTagged(type)
                            || Tag.LEAVES.isTagged(type) || Tag.SNOW.isTagged(type) || Tag.TERRACOTTA.isTagged(type)
                            || type == Material.GRAVEL || type == Material.SANDSTONE || type == Material.RED_SANDSTONE || type == Material.CLAY;
                    boolean plant = !type.isAir() && !type.isSolid() && !block.isLiquid() && type != Material.FIRE;
                    if (ground || plant) {
                        covered |= ground && dx == 0 && dz == 0 && y == chest.getY() + 1;
                        block.setType(Material.AIR, false);
                    }
                }
            }
        }
        return covered;
    }

    private static int ingots(ItemStack[] items) {
        int have = 0;
        for (ItemStack item : items) {
            if (item != null && item.getType() == Material.IRON_INGOT) {
                have += item.getAmount();
            }
        }
        return have;
    }

    private void barrel(World world, Site site, Location beside, int iron) {
        for (int[] offset : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {2, 0}, {0, 2}, {-2, 0}, {0, -2}}) {
            Block ground = Landscaping.ground(world, beside.getBlockX() + offset[0], beside.getBlockZ() + offset[1]);
            if (ground == null || !ground.getRelative(BlockFace.UP).getType().isAir()) {
                continue;
            }
            Block block = ground.getRelative(BlockFace.UP);
            block.setType(Material.BARREL, false);
            if (block.getState() instanceof Barrel barrel) {
                barrel.getInventory().addItem(new ItemStack(Material.IRON_INGOT, iron));
                plugin.getLogger().info("Seed type: Village. No chest in this village, so " + iron + " iron ingots are in a barrel at "
                        + block.getX() + ", " + block.getY() + ", " + block.getZ() + ".");
            }
            return;
        }
    }

    /**
     * Only where the structure's chests could not be looked into when the world was made: the
     * first of them that is opened holds at least the iron for a bucket and a flint and steel.
     */
    @EventHandler(ignoreCancelled = true)
    public void onLoot(LootGenerateEvent event) {
        Site site = sites.get(event.getWorld().getName());
        // Not the loot the plugin rolls itself, when it looks into a village's chests.
        if (site == null || site.ironOwed <= 0 || event.getInventoryHolder() == null || event.isPlugin()) {
            return;
        }
        Location at = event.getLootContext().getLocation();
        if (at == null || !over(site.box, at, CHEST_MARGIN) || !belongs(event.getLootTable(), site.type)) {
            return;
        }
        List<ItemStack> loot = new ArrayList<>(event.getLoot());
        int have = ingots(loot.toArray(new ItemStack[0]));
        if (have < site.ironOwed) {
            loot.add(new ItemStack(Material.IRON_INGOT, site.ironOwed - have));
            event.setLoot(loot);
        }
        plugin.getLogger().info("Seed type: " + site.type.display + ". The chest at " + at.getBlockX() + ", " + at.getBlockY() + ", " + at.getBlockZ()
                + " had " + have + " iron ingot(s)" + (have < site.ironOwed ? " and was given " + (site.ironOwed - have) + " more." : "."));
        site.ironOwed = 0;
    }

    /**
     * What everyone is shown in the middle of the screen while the match counts down: the seed
     * type, large, and a line under it. Null without a seed type.
     */
    public String[] startTitle(World world) {
        Site site = world == null ? null : sites.get(world.getName());
        if (site == null) {
            return null;
        }
        String under = site.type == SeedType.BURIED_TREASURE
                ? "<gray>Seed type <dark_gray>· <white>buried within " + (int) (Math.ceil(distance(site.centre, site.spawn)) + 2) + " blocks of here"
                : "<gray>Seed type";
        return new String[] {"<gold><bold>" + site.type.display.toUpperCase(Locale.ROOT), under};
    }

    /** One line for everyone when the match begins, or null without a seed type. */
    public String startLine(World world) {
        Site site = world == null ? null : sites.get(world.getName());
        if (site == null) {
            // No seed type, but a lava pool: only that is worth a line.
            Site start = world == null ? null : plain.get(world.getName());
            return start == null || start.pools.isEmpty() ? null : poolLine(start).trim();
        }
        String line = "<gold>Seed type: <white>" + site.type.display + "</white>.";
        if (site.type == SeedType.BURIED_TREASURE) {
            line += " <gray>It is buried within <white>" + (int) (Math.ceil(distance(site.centre, site.spawn)) + 2) + "</white> blocks of here.";
        }
        return line + poolLine(site);
    }

    /**
     * A start with no seed type: none in the list, none found, or custom generation off. The
     * lava pool is made all the same, around the spawn the seed gives; with custom generation
     * off only if lava-pools-when-off says so. Null when there is nothing to make.
     */
    private Site plainStart(World world, boolean custom) {
        if (plugin.settings().lavaPools <= 0 && !(custom && plugin.settings().seedWood)
                || !custom && !plugin.settings().lavaPoolsWhenOff) {
            return null;
        }
        Location spawn = world.getSpawnLocation();
        Site site = new Site(null, "", null, spawn.clone(), spawn.clone());
        plain.put(world.getName(), site);
        return site;
    }

    /** " A lava pool is within 60 blocks.", or "" without one. */
    private static String poolLine(Site site) {
        if (site.pools.isEmpty()) {
            return "";
        }
        double nearest = Double.MAX_VALUE;
        for (Location pool : site.pools) {
            nearest = Math.min(nearest, distance(pool, site.spawn));
        }
        return " <gray>A lava pool is within <white>" + (int) (Math.ceil(nearest / 10) * 10) + "</white> blocks.";
    }
}
