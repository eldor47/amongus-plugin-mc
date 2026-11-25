package com.eldor.speedrunimpostor.world;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.game.TaskManager;
import com.eldor.speedrunimpostor.util.SafeLocations;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.block.BlockFace;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.AsyncStructureSpawnEvent;
import org.bukkit.generator.structure.Structure;
import org.bukkit.util.StructureSearchResult;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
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
    /** How far from the village's first building the players start, in blocks. A village reaches about that far. */
    private static final int SPAWN_DISTANCE = 56;
    /** How far a village of the game's own may be for the spawn to be moved to it, in rings of the structure grid (about 500 blocks each). */
    private static final int VANILLA_REACH = 3;
    /** Ground that was there before any village: the players are not put on a roof when there is a choice. */
    private static final Set<Material> NATURAL = EnumSet.of(Material.GRASS_BLOCK, Material.DIRT, Material.COARSE_DIRT, Material.PODZOL,
            Material.SAND, Material.RED_SAND, Material.SNOW_BLOCK, Material.STONE, Material.GRAVEL, Material.TERRACOTTA, Material.MOSS_BLOCK,
            Material.MUD, Material.MYCELIUM, Material.ROOTED_DIRT, Material.SANDSTONE, Material.RED_SANDSTONE);

    private final SpeedrunImpostorPlugin plugin;
    /**
     * The match worlds made with custom generation on, by name, and whether each gets the
     * village at spawn. Read from the threads that generate chunks.
     */
    private final Map<String, Boolean> worlds = new ConcurrentHashMap<>();
    /** The datapack namespaces whose structures are switched per world. */
    private volatile Set<String> namespaces = Set.of(NAMESPACE);
    /** True when the server has loaded the plugin's datapack. */
    private boolean loaded;
    /** True when the datapack on disk is newer than what the server loaded at its start. */
    private boolean restartNeeded;

    public CustomGen(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
    }

    // ------------------------------------------------------------------ the datapack

    /** Called once at startup, with the plugin's own jar: puts the datapack in place when it is missing or older. */
    public void install(File jar) {
        loadSettings();
        loaded = structure(NAMESPACE, "village_plains") != null;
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
    private Path datapacks() {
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

    /**
     * A match world is about to be created. With custom generation on, the structures of the
     * listed datapacks may be built in it. Has to be called before the world exists: the chunks
     * around its spawn are generated while it is being made.
     */
    public boolean begin(String worldName) {
        if (!plugin.settings().customGen) {
            return false;
        }
        worlds.put(worldName, plugin.settings().spawnVillage);
        return true;
    }

    /** The world is gone, or was never made. */
    public void forget(String worldName) {
        worlds.remove(worldName);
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
        Boolean village = worlds.get(event.getWorld().getName());
        if (village == null) {
            // The lobby, or a match that is to be what its seed gives.
            event.setCancelled(true);
        } else if (!village && key.getNamespace().equals(NAMESPACE) && key.getKey().startsWith("village_")) {
            event.setCancelled(true);
        }
    }

    private static NamespacedKey key(Structure structure) {
        return RegistryAccess.registryAccess().getRegistry(RegistryKey.STRUCTURE).getKey(structure);
    }

    private static Structure structure(String namespace, String name) {
        Registry<Structure> registry = RegistryAccess.registryAccess().getRegistry(RegistryKey.STRUCTURE);
        return registry.get(new NamespacedKey(namespace, name));
    }

    // ------------------------------------------------------------------ the village at spawn

    /**
     * Moves the world's spawn next to a village: the one the datapack puts near the middle of
     * the world, or, where that one could not be built (open sea, or the datapack is not loaded
     * yet), the nearest village of the game's own. Without any village in reach the spawn stays.
     */
    public void placeSpawn(World world) {
        if (!Boolean.TRUE.equals(worlds.get(world.getName()))) {
            return;
        }
        Location middle = new Location(world, 0, 64, 0);
        Found village = nearest(middle, villages(true), 0);
        // Said in the log, so that a village far out is not taken for the datapack's.
        String which = "";
        if (village == null) {
            village = nearest(world.getSpawnLocation(), villages(false), VANILLA_REACH);
            which = loaded ? "the datapack's village could not be built in this seed. Using the nearest ordinary one, "
                    : "the datapack is not loaded yet. Using the nearest ordinary village, ";
        }
        if (village == null) {
            plugin.getLogger().info("Spawn village: no village in reach of the spawn of " + world.getName() + ". The spawn stays where it is.");
            return;
        }
        Location spot = spotBeside(village.at, world.getSpawnLocation());
        if (spot == null) {
            plugin.getLogger().info("Spawn village: no ground to stand on beside " + village.name + " at " + village.at.getBlockX() + ", "
                    + village.at.getBlockZ() + ". The spawn stays where it is.");
            return;
        }
        // Facing the village.
        float yaw = (float) Math.toDegrees(Math.atan2(-(village.at.getX() - spot.getX()), village.at.getZ() - spot.getZ()));
        world.setSpawnLocation(spot.getBlockX(), spot.getBlockY(), spot.getBlockZ(), yaw);
        plugin.getLogger().info("Spawn village: " + which + village.name + " at " + village.at.getBlockX() + ", " + village.at.getBlockZ()
                + ", " + Math.round(Math.hypot(village.at.getX(), village.at.getZ())) + " blocks from the middle of the world; the match starts at "
                + spot.getBlockX() + ", " + spot.getBlockY() + ", " + spot.getBlockZ() + ".");
    }

    private record Found(Location at, String name) {
    }

    /** The villages of the plugin's datapack, or those of the game. */
    private static List<Structure> villages(boolean ours) {
        List<Structure> found = new ArrayList<>();
        for (Structure structure : TaskManager.structuresStartingWith("village")) {
            NamespacedKey key = key(structure);
            if (key != null && key.getNamespace().equals(NAMESPACE) == ours && (ours || key.getNamespace().equals(NamespacedKey.MINECRAFT))) {
                found.add(structure);
            }
        }
        return found;
    }

    private static Found nearest(Location from, List<Structure> structures, int reach) {
        Found best = null;
        double bestDistance = Double.MAX_VALUE;
        for (Structure structure : structures) {
            StructureSearchResult result = from.getWorld().locateNearestStructure(from, structure, reach, false);
            if (result == null) {
                continue;
            }
            Location at = result.getLocation();
            double distance = Math.hypot(at.getX() - from.getX(), at.getZ() - from.getZ());
            if (distance < bestDistance) {
                bestDistance = distance;
                NamespacedKey key = key(result.getStructure());
                best = new Found(at, key == null ? "a village" : key.toString());
            }
        }
        return best;
    }

    /**
     * A place to stand a little outside the village, on the side the old spawn was on when
     * there is ground there, otherwise further round. Natural ground is taken before a roof.
     */
    private Location spotBeside(Location village, Location oldSpawn) {
        World world = village.getWorld();
        int ceiling = plugin.meetings().roomFloor(world) - 2;
        double towards = Math.atan2(oldSpawn.getZ() - village.getZ(), oldSpawn.getX() - village.getX());
        Location roof = null;
        for (int distance : new int[] {SPAWN_DISTANCE, SPAWN_DISTANCE + 16, SPAWN_DISTANCE - 16}) {
            for (int step = 0; step < 8; step++) {
                // 0, +45, -45, +90, -90, ... degrees from the side the old spawn was on.
                double angle = towards + Math.toRadians(45) * ((step + 1) / 2) * (step % 2 == 0 ? -1 : 1);
                int x = (int) Math.floor(village.getX() + Math.cos(angle) * distance);
                int z = (int) Math.floor(village.getZ() + Math.sin(angle) * distance);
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
}
