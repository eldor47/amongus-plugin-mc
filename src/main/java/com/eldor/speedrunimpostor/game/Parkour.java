package com.eldor.speedrunimpostor.game;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.hooks.WorldEditHook;
import com.eldor.speedrunimpostor.hooks.WorldGuardHook;
import com.eldor.speedrunimpostor.util.SafeLocations;
import com.eldor.speedrunimpostor.util.Teleports;
import com.eldor.speedrunimpostor.util.Text;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;

/**
 * The Parkour House: a site that is a building with a course in it. One stands in the Overworld
 * of a match, near the first set of sites. It is a schematic of the owner's, pasted with
 * WorldEdit, or a tower the plugin builds when there is none to use.
 *
 * <p>A course starts at one kind of plate and ends at another. Whoever steps on the start and
 * then reaches the end without leaving the house has finished it, which is what a PARKOUR task
 * asks for. A player with such a task can be taken to the house, after standing still for a
 * moment, and is taken back to where they were afterwards. While they are away a figure of
 * them stands where they left, so that the others can see where they have gone.
 *
 * <p>Nothing in the house can be broken or built on, nothing spawns in it and a fall in it does
 * not hurt. With WorldGuard on the server a region is laid over it as well.
 */
public final class Parkour implements Listener {

    /** A house as it will stand: how big it is, and how it is put up. */
    private interface Design {
        String name();

        int width();

        int height();

        int length();

        /** Puts it up with its lowest corner at this block. The space is empty when this is called. */
        void raise(World world, int x, int y, int z) throws Exception;
    }

    private record Spot(int x, int y, int z) {
        static Spot of(Block block) {
            return new Spot(block.getX(), block.getY(), block.getZ());
        }
    }

    private final class House {
        final World world;
        final String name;
        final int minX;
        final int minY;
        final int minZ;
        final int maxX;
        final int maxY;
        final int maxZ;
        final Set<Spot> starts = new HashSet<>();
        final Set<Spot> finishes = new HashSet<>();
        /** What was here before, kept only in a world that outlives the match. */
        final Map<Spot, BlockData> before = new LinkedHashMap<>();
        Sites.Site site;
        Location arrival;
        /** The name of the WorldGuard region over it, or null. */
        String region;

        House(World world, Design design, int x, int y, int z) {
            this.world = world;
            this.name = design.name();
            this.minX = x;
            this.minY = y;
            this.minZ = z;
            this.maxX = x + design.width() - 1;
            this.maxY = y + design.height() - 1;
            this.maxZ = z + design.length() - 1;
        }

        /** True for a block of the house or of the air over its roof. */
        boolean covers(Block block) {
            return block.getWorld() == world && block.getX() >= minX && block.getX() <= maxX && block.getZ() >= minZ && block.getZ() <= maxZ
                    && block.getY() >= minY && block.getY() <= maxY + HEADROOM;
        }

        /** True for someone standing in the house or on it. */
        boolean inside(Location at) {
            return at.getWorld() == world && at.getX() >= minX - 0.3 && at.getX() <= maxX + 1.3 && at.getZ() >= minZ - 0.3 && at.getZ() <= maxZ + 1.3
                    && at.getY() >= minY - 0.5 && at.getY() <= maxY + 1 + HEADROOM;
        }

        boolean claims(int x, int z, int margin) {
            return x >= minX - margin && x <= maxX + margin && z >= minZ - margin && z <= maxZ + margin;
        }
    }

    /** A player in the house. */
    private static final class Visit {
        House house;
        /** Where they were when they were taken here, or null for someone who walked in. */
        Location back;
        /** True from the start plate until the course is finished or given up. */
        boolean running;
        long startedAt;
        /** When a finished visitor is taken back, or 0. */
        long backAt;
        /** What they stood on a moment ago: 0 nothing, 1 a start plate, 2 a finish plate. */
        int plate;
        /** What stands where they left: the figure and the line over it. */
        UUID figure;
        UUID sign;
        /** True when this visit is what keeps the figure's chunk loaded. */
        boolean ticket;
    }

    /** A player who asked to be taken to the house, or back, and has to stand still for it first. */
    private static final class Warmup {
        final Location from;
        final long until;
        final boolean leaving;
        /** The second of the countdown that was shown last. */
        int shown = -1;

        Warmup(Location from, long until, boolean leaving) {
            this.from = from;
            this.until = until;
            this.leaving = leaving;
        }
    }

    private static final String REGION = "sri_parkour";
    /** How many places are tried before a match goes without a house. */
    private static final int ATTEMPTS = 40;
    /** How far above the roof the house still counts, for a course that ends on top of it. */
    private static final int HEADROOM = 4;
    /** A schematic bigger than this across or higher than this is not used. */
    private static final int WIDEST = 64;
    private static final int HIGHEST = 96;

    private final SpeedrunImpostorPlugin plugin;
    private final TaskManager tasks;
    private final Sites sites;
    private final File folder;
    private final List<House> houses = new ArrayList<>();
    /** Worlds a house is being placed in. */
    private final Set<UUID> pending = new HashSet<>();
    private final Map<UUID, Visit> visits = new HashMap<>();
    private final Map<UUID, Warmup> warming = new HashMap<>();
    private final Map<UUID, Long> readyAt = new HashMap<>();
    private final Map<UUID, Long> told = new HashMap<>();
    /** What the console has been told about already, so that it is told once. */
    private final Set<String> warned = new HashSet<>();

    private boolean enabled;
    private boolean useSchematics;
    private boolean builtIn;
    private int jumps;
    private Material start = Material.LIGHT_WEIGHTED_PRESSURE_PLATE;
    private Material finish = Material.HEAVY_WEIGHTED_PRESSURE_PLATE;
    private boolean fallDamage;
    private boolean teleport;
    private int cooldownSeconds;
    private int returnSeconds;
    private int warmupSeconds;
    private boolean figures;
    private boolean guard;
    private Map<String, String> flags = Map.of();

    Parkour(SpeedrunImpostorPlugin plugin, TaskManager tasks, Sites sites) {
        this.plugin = plugin;
        this.tasks = tasks;
        this.sites = sites;
        this.folder = new File(plugin.getDataFolder(), "parkour");
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 40L, 2L);
    }

    void load(YamlConfiguration file) {
        enabled = file.getBoolean("sites.parkour.enabled", true);
        useSchematics = file.getBoolean("sites.parkour.schematics", true);
        builtIn = file.getBoolean("sites.parkour.built-in", true);
        jumps = Math.max(4, Math.min(24, file.getInt("sites.parkour.jumps", 12)));
        start = block(file, "sites.parkour.start", Material.LIGHT_WEIGHTED_PRESSURE_PLATE);
        finish = block(file, "sites.parkour.finish", Material.HEAVY_WEIGHTED_PRESSURE_PLATE);
        if (start == finish) {
            plugin.getLogger().warning("tasks.yml: sites.parkour.start and sites.parkour.finish are the same block; the usual plates are used.");
            start = Material.LIGHT_WEIGHTED_PRESSURE_PLATE;
            finish = Material.HEAVY_WEIGHTED_PRESSURE_PLATE;
        }
        fallDamage = file.getBoolean("sites.parkour.fall-damage", false);
        teleport = file.getBoolean("sites.parkour.teleport", true);
        cooldownSeconds = Math.max(0, file.getInt("sites.parkour.teleport-cooldown-seconds", 30));
        returnSeconds = Math.max(0, Math.min(30, file.getInt("sites.parkour.return-seconds", 2)));
        warmupSeconds = Math.max(0, Math.min(30, file.getInt("sites.parkour.teleport-warmup-seconds", 3)));
        figures = file.getBoolean("sites.parkour.figure", true);
        guard = file.getBoolean("sites.parkour.worldguard.enabled", true);
        Map<String, String> asked = new LinkedHashMap<>();
        ConfigurationSection section = file.getConfigurationSection("sites.parkour.worldguard.flags");
        if (section == null) {
            asked.put("interact", "allow");
            asked.put("pvp", "allow");
            asked.put("mob-spawning", "deny");
            asked.put("creeper-explosion", "deny");
            asked.put("other-explosion", "deny");
            asked.put("tnt", "deny");
            asked.put("fire-spread", "deny");
        } else {
            for (String key : section.getKeys(false)) {
                asked.put(key, String.valueOf(section.get(key)));
            }
        }
        flags = asked;
        warned.clear();
        if (enabled && !folder.isDirectory() && folder.mkdirs()) {
            try {
                Files.writeString(new File(folder, "how-to.txt").toPath(), String.join(System.lineSeparator(),
                        "Parkour houses for SpeedrunImpostor",
                        "",
                        "Put WorldEdit schematics (.schem) in this folder. A match picks one of them at",
                        "random and pastes it in its Overworld; with none here, the plugin builds a",
                        "tower of its own. WorldEdit has to be on the server for a schematic to be used.",
                        "",
                        "A house needs at least one " + words(start) + " (the start) and at least one",
                        words(finish) + " (the finish). Build it, select all of it with the wand,",
                        "//copy, //schem save <name>, and copy the file from plugins/WorldEdit/schematics",
                        "to here. The lowest layer of what you copied is laid level with the ground.",
                        "",
                        "/impostor parkour lists the files here and says which of them can be used.",
                        ""), StandardCharsets.UTF_8);
            } catch (IOException ignored) {
                // The folder is what matters.
            }
        }
    }

    private Material block(YamlConfiguration file, String path, Material usual) {
        String asked = file.getString(path, usual.name());
        Material material = Material.matchMaterial(asked == null ? "" : asked.trim());
        if (material == null || !material.isBlock() || material.isAir()) {
            plugin.getLogger().warning("tasks.yml: " + path + " is not a block (" + asked + "); " + words(usual) + " is used.");
            return usual;
        }
        return material;
    }

    private static String words(Material material) {
        return material.name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    /** True when players with a parkour task can be taken to the house. */
    public boolean teleports() {
        return enabled && teleport;
    }

    // ------------------------------------------------------------------ a match

    /** Every house goes. In a world that stays, the ground is put back as it was. */
    void clear(boolean restore) {
        for (House house : houses) {
            if (Bukkit.getWorld(house.world.getUID()) == null) {
                continue;
            }
            release(house);
            if (restore) {
                restore(house);
            }
        }
        for (Visit visit : List.copyOf(visits.values())) {
            unstand(visit);
        }
        houses.clear();
        pending.clear();
        visits.clear();
        warming.clear();
        readyAt.clear();
        told.clear();
        if (guard) {
            try {
                if (worldGuard() && plugin.worlds().hasWorlds()) {
                    WorldGuardHook.tidy(com.eldor.speedrunimpostor.world.MatchWorlds.PREFIX);
                }
            } catch (Throwable problem) {
                once("tidy", "Parkour: could not tidy WorldGuard's folders of old match worlds: " + problem);
            }
        }
    }

    private void restore(House house) {
        for (Map.Entry<Spot, BlockData> was : house.before.entrySet()) {
            Spot spot = was.getKey();
            house.world.getBlockAt(spot.x(), spot.y(), spot.z()).setBlockData(was.getValue(), false);
        }
        house.before.clear();
    }

    private void release(House house) {
        if (house.region == null) {
            return;
        }
        try {
            WorldGuardHook.release(house.world, REGION);
        } catch (Throwable problem) {
            once("release", "Parkour: could not remove the WorldGuard region: " + problem);
        }
        house.region = null;
    }

    private void once(String key, String message) {
        if (warned.add(key)) {
            plugin.getLogger().warning(message);
        }
    }

    private House houseIn(World world) {
        for (House house : houses) {
            if (house.world == world) {
                return house;
            }
        }
        return null;
    }

    private House houseAt(Block block) {
        for (House house : houses) {
            if (house.covers(block)) {
                return house;
            }
        }
        return null;
    }

    private House houseAt(Location at) {
        for (House house : houses) {
            if (house.inside(at)) {
                return house;
            }
        }
        return null;
    }

    /** True when a house stands on this column or within this many blocks of it. */
    boolean claims(World world, int x, int z, int margin) {
        for (House house : houses) {
            if (house.world == world && house.claims(x, z, margin)) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ which house

    /** The house this match gets: one of the owner's schematics, or the plugin's tower; null for none. */
    private Design design() {
        List<Design> found = new ArrayList<>();
        File[] files = useSchematics ? schematics() : new File[0];
        if (files.length > 0) {
            if (!worldEdit()) {
                once("no-worldedit", "Parkour: there are schematics in " + folder.getPath() + ", but WorldEdit is not on the server, so they are not used.");
            } else {
                for (File file : files) {
                    try {
                        WorldEditHook.Schematic schematic = WorldEditHook.read(file, List.of(start, finish));
                        String problem = problem(schematic);
                        if (problem == null) {
                            found.add(new Pasted(schematic));
                        } else {
                            once(file.getName() + file.lastModified(), "Parkour: " + file.getName() + " is not used: " + problem);
                        }
                    } catch (Throwable problem) {
                        once(file.getName() + file.lastModified(), "Parkour: " + file.getName() + " could not be read: " + problem);
                    }
                }
            }
        }
        if (!found.isEmpty()) {
            return found.get(ThreadLocalRandom.current().nextInt(found.size()));
        }
        return builtIn ? new Tower(jumps, start, finish) : null;
    }

    private File[] schematics() {
        File[] files = folder.listFiles((dir, name) -> {
            String lower = name.toLowerCase(Locale.ROOT);
            return lower.endsWith(".schem") || lower.endsWith(".schematic");
        });
        if (files == null) {
            return new File[0];
        }
        Arrays.sort(files);
        return files;
    }

    /** True when WorldEdit, or FastAsyncWorldEdit in its place, is running. */
    private static boolean worldEdit() {
        return Bukkit.getPluginManager().isPluginEnabled("WorldEdit") || Bukkit.getPluginManager().isPluginEnabled("FastAsyncWorldEdit");
    }

    private static boolean worldGuard() {
        return Bukkit.getPluginManager().isPluginEnabled("WorldGuard");
    }

    /** Why a schematic cannot be a house, or null when it can. */
    private String problem(WorldEditHook.Schematic schematic) {
        if (schematic.count(start) == 0) {
            return "it has no " + words(start) + ", which is where a course starts.";
        }
        if (schematic.count(finish) == 0) {
            return "it has no " + words(finish) + ", which is where a course ends.";
        }
        if (schematic.width > WIDEST || schematic.length > WIDEST || schematic.height > HIGHEST) {
            return "it is " + schematic.width + " x " + schematic.height + " x " + schematic.length + " blocks; the most is " + WIDEST + " x "
                    + HIGHEST + " x " + WIDEST + ".";
        }
        return null;
    }

    /** A schematic of the owner's. */
    private static final class Pasted implements Design {
        private final WorldEditHook.Schematic schematic;

        Pasted(WorldEditHook.Schematic schematic) {
            this.schematic = schematic;
        }

        @Override
        public String name() {
            return schematic.name;
        }

        @Override
        public int width() {
            return schematic.width;
        }

        @Override
        public int height() {
            return schematic.height;
        }

        @Override
        public int length() {
            return schematic.length;
        }

        @Override
        public void raise(World world, int x, int y, int z) throws Exception {
            schematic.paste(world, x, y, z);
        }
    }

    /**
     * The plugin's own house: a square tower, nine blocks across, with single blocks going round
     * the inside of its walls and up, and a ledge at the top. The start plate is in the middle of
     * the floor, the door is in the south wall and there is a strip of paving in front of it.
     *
     * <p>From one block to the next it is one of three jumps, each of which can be made from a
     * standing start: one block of air and one up, two blocks of air on the level, two blocks of
     * air and one up. No block hangs lower than five above another, so nobody hits their head.
     */
    private static final class Tower implements Design {
        private static final int SIDE = 9;
        private static final int PORCH = 2;
        /** The cells along the inside of the walls, in the order they are climbed. */
        private static final int[][] RING = ring();
        /** Where the ring passes the door. */
        private static final int DOOR = 22;
        private static final Material[] COLOURS = {Material.LIME_CONCRETE, Material.YELLOW_CONCRETE, Material.ORANGE_CONCRETE,
                Material.RED_CONCRETE, Material.MAGENTA_CONCRETE, Material.PURPLE_CONCRETE, Material.BLUE_CONCRETE,
                Material.LIGHT_BLUE_CONCRETE, Material.CYAN_CONCRETE};

        /** {how far along the ring, how high, 0 a block of the course | 1 the ledge | 2 the ledge's end with the plate} */
        private final List<int[]> blocks;
        private final int height;
        private final Material start;
        private final Material finish;

        Tower(int jumps, Material start, Material finish) {
            this.start = start;
            this.finish = finish;
            List<int[]> made = null;
            for (int attempt = 0; attempt < 60 && made == null; attempt++) {
                made = course(jumps, attempt >= 50);
            }
            this.blocks = made == null ? course(Math.min(jumps, 8), true) : made;
            this.height = blocks.get(blocks.size() - 1)[1] + 6;
        }

        private static int[][] ring() {
            List<int[]> cells = new ArrayList<>();
            cells.add(new int[] {1, 6});
            for (int z = 6; z >= 0; z--) {
                cells.add(new int[] {0, z});
            }
            for (int x = 1; x <= 6; x++) {
                cells.add(new int[] {x, 0});
            }
            for (int z = 1; z <= 6; z++) {
                cells.add(new int[] {6, z});
            }
            for (int x = 5; x >= 2; x--) {
                cells.add(new int[] {x, 6});
            }
            return cells.toArray(new int[0][]);
        }

        /** A course of this many jumps, or null when this one would have a block in somebody's way. */
        private static List<int[]> course(int jumps, boolean plain) {
            ThreadLocalRandom random = ThreadLocalRandom.current();
            List<int[]> list = new ArrayList<>();
            int at = 0;
            int level = 1;
            list.add(new int[] {at, level, 0});
            boolean flat = false;
            for (int jump = 1; jump < jumps; jump++) {
                int roll = plain ? 0 : random.nextInt(10);
                int cells;
                int rise;
                if (roll < 4 || (flat && roll < 7)) {
                    cells = 2;
                    rise = 1;
                } else if (roll < 7) {
                    cells = 3;
                    rise = 0;
                } else {
                    cells = 3;
                    rise = 1;
                }
                flat = rise == 0;
                at += cells;
                level += rise;
                list.add(new int[] {at, level, 0});
            }
            at += 2;
            level += 1;
            list.add(new int[] {at, level, 1});
            list.add(new int[] {at + 1, level, 1});
            list.add(new int[] {at + 2, level, 2});
            return fits(list) ? list : null;
        }

        private static boolean fits(List<int[]> list) {
            for (int i = 0; i < list.size(); i++) {
                int[] a = list.get(i);
                if (a[0] % RING.length == DOOR && a[1] < 4) {
                    return false;
                }
                // Straight above another block: far enough up that nobody under it hits their head.
                for (int j = i + 1; j < list.size(); j++) {
                    int[] b = list.get(j);
                    if (a[0] % RING.length == b[0] % RING.length && b[1] - a[1] < 5) {
                        return false;
                    }
                }
                if (i + 1 >= list.size()) {
                    continue;
                }
                // And nothing in the way of the jump from this block to the next.
                int[] next = list.get(i + 1);
                for (int cell = a[0]; cell <= next[0]; cell++) {
                    for (int[] other : list) {
                        if (other != a && other != next && other[0] % RING.length == cell % RING.length && other[1] > a[1] && other[1] < a[1] + 5) {
                            return false;
                        }
                    }
                }
            }
            return true;
        }

        @Override
        public String name() {
            return "the plugin's own tower";
        }

        @Override
        public int width() {
            return SIDE;
        }

        @Override
        public int height() {
            return height;
        }

        @Override
        public int length() {
            return SIDE + PORCH;
        }

        @Override
        public void raise(World world, int x, int y, int z) {
            int top = height - 1;
            for (int dx = 0; dx < SIDE; dx++) {
                for (int dz = 0; dz < SIDE + PORCH; dz++) {
                    if (dz >= SIDE) {
                        world.getBlockAt(x + dx, y, z + dz).setType(Material.STONE_BRICKS, false);
                        continue;
                    }
                    boolean wall = dx == 0 || dz == 0 || dx == SIDE - 1 || dz == SIDE - 1;
                    boolean corner = (dx == 0 || dx == SIDE - 1) && (dz == 0 || dz == SIDE - 1);
                    // How far along its side a block of the wall is.
                    int along = dz == 0 || dz == SIDE - 1 ? dx : dz;
                    for (int dy = 0; dy <= top; dy++) {
                        Material material;
                        if (corner) {
                            material = Material.SPRUCE_LOG;
                        } else if (dy == 0) {
                            material = wall ? Material.STONE_BRICKS : Material.SPRUCE_PLANKS;
                        } else if (dy == top) {
                            material = !wall && dx >= 3 && dx <= 5 && dz >= 3 && dz <= 5 ? Material.GLASS : Material.SPRUCE_PLANKS;
                        } else if (!wall) {
                            continue;
                        } else if (along >= 3 && along <= 5 && (dy % 4 == 2 || dy % 4 == 3)) {
                            material = Material.GLASS;
                        } else if ((along == 2 || along == 6) && dy % 4 == 0) {
                            material = Material.SHROOMLIGHT;
                        } else {
                            material = Material.STONE_BRICKS;
                        }
                        world.getBlockAt(x + dx, y + dy, z + dz).setType(material, false);
                    }
                }
            }
            // The door, in the middle of the south wall.
            world.getBlockAt(x + 4, y + 1, z + SIDE - 1).setType(Material.AIR, false);
            world.getBlockAt(x + 4, y + 2, z + SIDE - 1).setType(Material.AIR, false);
            world.getBlockAt(x + 4, y + 1, z + 4).setType(start, false);
            int count = 0;
            for (int[] block : blocks) {
                int[] cell = RING[block[0] % RING.length];
                Block at = world.getBlockAt(x + 1 + cell[0], y + block[1], z + 1 + cell[1]);
                at.setType(block[2] == 0 ? COLOURS[count++ % COLOURS.length] : Material.SMOOTH_QUARTZ, false);
                if (block[2] == 2) {
                    at.getRelative(0, 1, 0).setType(finish, false);
                }
            }
        }
    }

    // ------------------------------------------------------------------ placing

    /**
     * A set of sites was begun around this spot. The first one in the Overworld gets the house,
     * and a later one tries again if that one found no room.
     */
    void raise(Location centre, int set, int serial) {
        World world = centre.getWorld();
        if (!enabled || world == null || world.getEnvironment() != World.Environment.NORMAL || houseIn(world) != null
                || pending.contains(world.getUID())) {
            return;
        }
        Design design = design();
        if (design == null) {
            once("none", "Parkour: there is no schematic to use in " + folder.getPath()
                    + " and the plugin's own tower is switched off (tasks.yml, sites.parkour.built-in), so matches have no Parkour House.");
            return;
        }
        pending.add(world.getUID());
        attempt(centre, set, serial, design, 0);
    }

    private void attempt(Location centre, int set, int serial, Design design, int attempt) {
        World world = centre.getWorld();
        if (serial != sites.generation() || Bukkit.getWorld(world.getUID()) == null) {
            return;
        }
        if (attempt >= ATTEMPTS) {
            pending.remove(world.getUID());
            plugin.getLogger().warning("Parkour: found no level ground for " + design.name() + " (" + design.width() + " x " + design.length()
                    + " blocks) around " + centre.getBlockX() + ", " + centre.getBlockZ() + " in " + world.getName() + "; this set has no Parkour House.");
            return;
        }
        ThreadLocalRandom random = ThreadLocalRandom.current();
        double angle = random.nextDouble(Math.PI * 2);
        double reach = Math.max(design.width(), design.length()) / 2.0;
        double distance = sites.minDistance() + reach + random.nextDouble() * (sites.maxDistance() - sites.minDistance());
        int minX = (int) Math.floor(centre.getX() + Math.cos(angle) * distance - design.width() / 2.0);
        int minZ = (int) Math.floor(centre.getZ() + Math.sin(angle) * distance - design.length() / 2.0);
        int maxX = minX + design.width() - 1;
        int maxZ = minZ + design.length() - 1;
        List<CompletableFuture<?>> chunks = new ArrayList<>();
        for (int cx = (minX - 1) >> 4; cx <= (maxX + 1) >> 4; cx++) {
            for (int cz = (minZ - 1) >> 4; cz <= (maxZ + 1) >> 4; cz++) {
                chunks.add(world.getChunkAtAsync(cx, cz));
            }
        }
        CompletableFuture.allOf(chunks.toArray(new CompletableFuture[0])).whenComplete((done, failed) -> {
            Runnable next = () -> {
                if (serial != sites.generation() || Bukkit.getWorld(world.getUID()) == null) {
                    return;
                }
                Integer base = failed != null ? null : base(world, minX, minZ, maxX, maxZ, design);
                if (base == null || !build(world, set, design, minX, base, minZ)) {
                    attempt(centre, set, serial, design, attempt + 1);
                }
            };
            if (Bukkit.isPrimaryThread()) {
                next.run();
            } else {
                Bukkit.getScheduler().runTask(plugin, next);
            }
        });
    }

    /** The top of the ground in this column, under any tree; null for water or lava. */
    private static Integer surface(World world, int x, int z) {
        int y = world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
        Block block = world.getBlockAt(x, y, z);
        while (y > world.getMinHeight() + 1 && !block.isLiquid()
                && (!block.isSolid() || Tag.LOGS.isTagged(block.getType()) || Tag.LEAVES.isTagged(block.getType()))) {
            block = world.getBlockAt(x, --y, z);
        }
        return block.isLiquid() ? null : y;
    }

    /**
     * The height the floor of a house goes at when it stands on these columns: the usual height of
     * the ground there. Null when this is no place for one: over water, on a slope too steep to
     * build out of, down a pit, across the border or on top of another site.
     */
    private Integer base(World world, int minX, int minZ, int maxX, int maxZ, Design design) {
        for (int[] corner : new int[][] {{minX - 2, minZ - 2}, {maxX + 2, maxZ + 2}, {minX - 2, maxZ + 2}, {maxX + 2, minZ - 2}}) {
            if (!world.getWorldBorder().isInside(new Location(world, corner[0], 64, corner[1]))) {
                return null;
            }
        }
        if (sites.near(world, minX, minZ, maxX, maxZ, 10)) {
            return null;
        }
        int[] heights = new int[design.width() * design.length()];
        int count = 0;
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                Integer top = surface(world, x, z);
                if (top == null) {
                    return null;
                }
                heights[count++] = top;
            }
        }
        Arrays.sort(heights);
        int allowed = 5 + Math.max(design.width(), design.length()) / 8;
        if (heights[heights.length - 1] - heights[0] > allowed) {
            return null;
        }
        int base = heights[heights.length / 2];
        if (heights[0] - 10 <= world.getMinHeight() || base + design.height() + 24 >= world.getMaxHeight()) {
            return null;
        }
        // Not at the bottom of a pit or the mouth of a cave that happens to be open to the sky.
        if (base < world.getSeaLevel() - 6) {
            return null;
        }
        return base;
    }

    private void change(House house, Block block, BlockData data, boolean keep) {
        if (keep) {
            house.before.putIfAbsent(Spot.of(block), block.getBlockData());
        }
        block.setBlockData(data, false);
    }

    /** Puts the house up here. False when it could not be done, and then nothing of it is left. */
    private boolean build(World world, int set, Design design, int minX, int base, int minZ) {
        House house = new House(world, design, minX, base, minZ);
        // What was here is only worth remembering in a world that is still there after the match.
        boolean keep = !plugin.worlds().hasWorlds();
        BlockData air = Material.AIR.createBlockData();
        BlockData stone = Material.COBBLESTONE.createBlockData();
        for (int x = house.minX; x <= house.maxX; x++) {
            for (int z = house.minZ; z <= house.maxZ; z++) {
                // Built out from a slope, and cut into one: whatever stands over the roof goes too.
                for (int down = 1; down <= 12; down++) {
                    Block under = world.getBlockAt(x, base - down, z);
                    if (under.isSolid()) {
                        break;
                    }
                    change(house, under, stone, keep);
                }
                int top = Math.min(world.getMaxHeight() - 1, world.getHighestBlockYAt(x, z, HeightMap.WORLD_SURFACE));
                for (int y = house.minY; y <= Math.max(top, house.maxY); y++) {
                    Block block = world.getBlockAt(x, y, z);
                    if (keep && y <= house.maxY) {
                        house.before.putIfAbsent(Spot.of(block), block.getBlockData());
                    }
                    if (!block.getType().isAir()) {
                        change(house, block, air, keep);
                    }
                }
            }
        }
        try {
            design.raise(world, house.minX, house.minY, house.minZ);
        } catch (Throwable problem) {
            plugin.getLogger().log(Level.WARNING, "Parkour: " + design.name() + " could not be put up", problem);
            undo(house, keep);
            pending.remove(world.getUID());
            return true;
        }
        for (int x = house.minX; x <= house.maxX; x++) {
            for (int y = house.minY; y <= house.maxY; y++) {
                for (int z = house.minZ; z <= house.maxZ; z++) {
                    Material material = world.getBlockAt(x, y, z).getType();
                    if (material == start) {
                        house.starts.add(new Spot(x, y, z));
                    } else if (material == finish) {
                        house.finishes.add(new Spot(x, y, z));
                    }
                }
            }
        }
        if (house.starts.isEmpty() || house.finishes.isEmpty()) {
            plugin.getLogger().warning("Parkour: " + design.name() + " stands without " + (house.starts.isEmpty() ? "a start" : "a finish")
                    + " plate, so it is taken down again.");
            undo(house, keep);
            pending.remove(world.getUID());
            return true;
        }
        // Where a player arrives: the lowest start plate, and of those the one nearest the middle.
        double midX = (house.minX + house.maxX + 1) / 2.0;
        double midZ = (house.minZ + house.maxZ + 1) / 2.0;
        Spot first = null;
        for (Spot spot : house.starts) {
            if (first == null || spot.y() < first.y() || (spot.y() == first.y()
                    && Math.hypot(spot.x() + 0.5 - midX, spot.z() + 0.5 - midZ) < Math.hypot(first.x() + 0.5 - midX, first.z() + 0.5 - midZ))) {
                first = spot;
            }
        }
        // A plate is stood in, a block is stood on.
        int feet = start.isCollidable() ? first.y() + 1 : first.y();
        house.arrival = new Location(world, first.x() + 0.5, feet, first.z() + 0.5);
        if (Math.hypot(midX - house.arrival.getX(), midZ - house.arrival.getZ()) > 1) {
            house.arrival.setDirection(new Location(world, midX, feet, midZ).toVector().subtract(house.arrival.toVector()));
            house.arrival.setPitch(0f);
        }
        house.site = sites.addHouse(set, world.getBlockAt(first.x(), feet - 1, first.z()), house.arrival,
                new Location(world, midX, house.maxY + 2.6, midZ), house.maxY);
        if (house.site == null) {
            undo(house, keep);
            pending.remove(world.getUID());
            return true;
        }
        houses.add(house);
        pending.remove(world.getUID());
        String guarded = "";
        if (guard) {
            try {
                if (worldGuard()) {
                    Map<String, String> wanted = new LinkedHashMap<>(flags);
                    if (!fallDamage) {
                        wanted.putIfAbsent("fall-damage", "deny");
                    }
                    String id = REGION + "_" + set;
                    for (String problem : WorldGuardHook.guard(world, REGION, id, new int[] {house.minX, house.minY, house.minZ},
                            new int[] {house.maxX, Math.min(world.getMaxHeight() - 1, house.maxY + HEADROOM), house.maxZ}, wanted)) {
                        plugin.getLogger().warning("Parkour: " + problem);
                    }
                    house.region = id;
                    guarded = ", guarded by the WorldGuard region " + id;
                }
            } catch (Throwable problem) {
                once("guard", "Parkour: could not make a WorldGuard region over the house: " + problem);
            }
        }
        plugin.getLogger().info("Sites, set " + set + " in " + world.getName() + ": Parkour House (" + design.name() + ") at "
                + house.site.coords() + guarded);
        return true;
    }

    /** Takes a house that came to nothing away again. */
    private void undo(House house, boolean keep) {
        if (keep) {
            restore(house);
        }
    }

    // ------------------------------------------------------------------ the course

    private boolean playing(Player player) {
        PlayerData pd = plugin.game().get(player);
        return pd != null && pd.alive && plugin.game().isRunning() && !player.isDead();
    }

    private void hint(Player player, String message) {
        long now = System.currentTimeMillis();
        Long last = told.get(player.getUniqueId());
        if (last != null && now - last < 3000) {
            return;
        }
        told.put(player.getUniqueId(), now);
        player.sendActionBar(Text.mm(message));
    }

    /** 1 for a player standing on a start plate, 2 on a finish plate, 0 on neither. */
    private int plate(House house, Player player) {
        Location at = player.getLocation();
        int found = 0;
        for (double[] corner : new double[][] {{0, 0}, {-0.25, -0.25}, {0.25, 0.25}, {-0.25, 0.25}, {0.25, -0.25}}) {
            int x = (int) Math.floor(at.getX() + corner[0]);
            int z = (int) Math.floor(at.getZ() + corner[1]);
            // In the block for a plate, on it for anything solid.
            for (int y = (int) Math.floor(at.getY() + 0.01); y >= (int) Math.floor(at.getY() - 0.2); y--) {
                Spot spot = new Spot(x, y, z);
                if (house.finishes.contains(spot)) {
                    return 2;
                }
                if (house.starts.contains(spot)) {
                    found = 1;
                }
            }
        }
        return found;
    }

    private void tick() {
        if (houses.isEmpty()) {
            return;
        }
        boolean meeting = plugin.meetings().active();
        long now = System.currentTimeMillis();
        warmups(now);
        for (House house : houses) {
            for (Player player : List.copyOf(house.world.getPlayers())) {
                PlayerData pd = plugin.game().get(player);
                // Sat down at a meeting: they are put back where they were, and the visit goes on.
                if (meeting || (pd != null && pd.returnLocation != null)) {
                    continue;
                }
                Visit visit = visits.get(player.getUniqueId());
                if (!house.inside(player.getLocation())) {
                    if (visit != null) {
                        if (visit.back != null && playing(player)) {
                            back(player, visit, "<gray>You left the Parkour House, and are back where you came from.");
                        } else {
                            drop(player.getUniqueId());
                        }
                    }
                    continue;
                }
                if (!playing(player) || (player.getGameMode() != GameMode.SURVIVAL && player.getGameMode() != GameMode.ADVENTURE)) {
                    continue;
                }
                if (visit == null) {
                    visit = new Visit();
                    visit.house = house;
                    visits.put(player.getUniqueId(), visit);
                }
                if (visit.backAt > 0) {
                    if (now >= visit.backAt) {
                        back(player, visit, null);
                    }
                    continue;
                }
                if (visit.running && (player.isGliding() || player.isInsideVehicle())) {
                    visit.running = false;
                }
                int on = plate(house, player);
                if (on == visit.plate) {
                    continue;
                }
                visit.plate = on;
                if (on == 1) {
                    visit.running = true;
                    visit.startedAt = now;
                    player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.7f, 1.4f);
                    player.sendActionBar(Text.mm("<green>Go! <gray>The course ends at the " + words(finish) + "."));
                } else if (on == 2) {
                    if (visit.running) {
                        finished(player, visit, now);
                    } else {
                        hint(player, "<gray>A course starts at the <white>" + words(start) + "</white>. Step on it first.");
                    }
                }
            }
        }
        for (Map.Entry<UUID, Visit> entry : List.copyOf(visits.entrySet())) {
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player == null || (!meeting && player.getWorld() != entry.getValue().house.world)) {
                drop(entry.getKey());
            }
        }
    }

    /**
     * Whoever asked to be taken somewhere stands still until it happens. A step, a jump or a hit
     * calls it off, so that it is no way out of a fight.
     */
    private void warmups(long now) {
        for (Iterator<Map.Entry<UUID, Warmup>> entries = warming.entrySet().iterator(); entries.hasNext();) {
            Map.Entry<UUID, Warmup> entry = entries.next();
            Warmup warmup = entry.getValue();
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player == null) {
                entries.remove();
                continue;
            }
            Location at = player.getLocation();
            if (at.getWorld() != warmup.from.getWorld() || Math.hypot(at.getX() - warmup.from.getX(), at.getZ() - warmup.from.getZ()) > 0.3
                    || Math.abs(at.getY() - warmup.from.getY()) > 0.6) {
                entries.remove();
                called(player, "<red>You moved. <gray>You stay where you are.");
                continue;
            }
            long left = warmup.until - now;
            if (left > 0) {
                int seconds = (int) Math.ceil(left / 1000.0);
                if (seconds != warmup.shown) {
                    warmup.shown = seconds;
                    player.sendActionBar(Text.mm("<gray>Hold still: " + (warmup.leaving ? "back where you came from" : "to the Parkour House")
                            + " in <white>" + seconds));
                    player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 0.6f, 1f);
                }
                continue;
            }
            entries.remove();
            Visit visit = visits.get(entry.getKey());
            if (warmup.leaving) {
                if (visit != null && visit.back != null && visit.backAt == 0) {
                    back(player, visit, "<gray>You are back where you came from.");
                }
                continue;
            }
            String refusal = refusal(player);
            if (refusal != null) {
                player.sendMessage(Text.prefixed(refusal));
            } else {
                go(player);
            }
        }
    }

    /** The trip is off. */
    private void called(Player player, String why) {
        player.sendActionBar(Text.mm(why));
        player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.6f, 0.8f);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHurt(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player && event.getFinalDamage() > 0 && warming.remove(player.getUniqueId()) != null) {
            called(player, "<red>You were hurt. <gray>You stay where you are.");
        }
    }

    // ------------------------------------------------------------------ the figure left behind

    /**
     * Puts a figure of the player where they stood, with a line over it that says where they are.
     * It looks the way the others see the player right now and cannot be hurt. Its chunk is kept
     * loaded for as long as it stands, so that it is there for whoever comes by later.
     */
    private void stand(Player player, Visit visit) {
        Location spot = visit.back.clone();
        spot.setPitch(0f);
        World world = spot.getWorld();
        visit.ticket = world.addPluginChunkTicket(spot.getBlockX() >> 4, spot.getBlockZ() >> 4, plugin);
        visit.figure = world.spawn(spot, Mannequin.class, entity -> {
            entity.setProfile(ResolvableProfile.resolvableProfile(player.getPlayerProfile()));
            entity.setDescription(Component.empty());
            entity.setCustomNameVisible(false);
            entity.setImmovable(true);
            entity.setInvulnerable(true);
            entity.setGravity(false);
            entity.setSilent(true);
            entity.setCollidable(false);
            entity.setMainHand(player.getMainHand());
            entity.setRotation(spot.getYaw(), 0f);
            entity.setBodyYaw(spot.getYaw());
            if (entity.getEquipment() != null) {
                entity.getEquipment().setArmorContents(player.getInventory().getArmorContents());
                entity.getEquipment().setItemInMainHand(player.getInventory().getItemInMainHand().clone());
                entity.getEquipment().setItemInOffHand(player.getInventory().getItemInOffHand().clone());
            }
            // Never saved with the chunk, so one cannot be left standing after a crash.
            entity.setPersistent(false);
            plugin.tag(entity);
        }).getUniqueId();
        String shown = player.getPlayerProfile().getName();
        Component where = Text.mm("<green>At the Parkour House");
        Component text = plugin.hud().nametagsHidden() ? where
                : Component.text(shown != null ? shown : player.getName(), NamedTextColor.WHITE).append(Component.newline()).append(where);
        visit.sign = world.spawn(spot.clone().add(0, 2.3, 0), TextDisplay.class, entity -> {
            entity.text(text);
            entity.setBillboard(Display.Billboard.CENTER);
            entity.setShadowed(true);
            entity.setBrightness(new Display.Brightness(15, 15));
            entity.setPersistent(false);
            plugin.tag(entity);
        }).getUniqueId();
    }

    private void unstand(Visit visit) {
        for (UUID id : new UUID[] {visit.figure, visit.sign}) {
            Entity entity = id == null ? null : Bukkit.getEntity(id);
            if (entity != null) {
                entity.remove();
            }
        }
        boolean stood = visit.figure != null;
        visit.figure = null;
        visit.sign = null;
        if (!stood || visit.back == null) {
            return;
        }
        World world = visit.back.getWorld();
        int chunkX = visit.back.getBlockX() >> 4;
        int chunkZ = visit.back.getBlockZ() >> 4;
        // The chunk stays loaded for another figure in it, and a site in it keeps it loaded for itself.
        for (Visit other : visits.values()) {
            if (other != visit && other.figure != null && other.back.getWorld() == world && other.back.getBlockX() >> 4 == chunkX
                    && other.back.getBlockZ() >> 4 == chunkZ) {
                other.ticket |= visit.ticket;
                visit.ticket = false;
            }
        }
        if (visit.ticket && Bukkit.getWorld(world.getUID()) != null && !sites.keeps(world, chunkX, chunkZ)) {
            world.removePluginChunkTicket(chunkX, chunkZ, plugin);
        }
        visit.ticket = false;
    }

    /** Ends a visit and takes away what stood for it. */
    private Visit drop(UUID id) {
        Visit visit = visits.remove(id);
        if (visit != null) {
            unstand(visit);
        }
        return visit;
    }

    private void finished(Player player, Visit visit, long now) {
        visit.running = false;
        long tenths = (now - visit.startedAt) / 100;
        String time = (tenths / 600) + ":" + String.format(Locale.ROOT, "%02d.%d", (tenths / 10) % 60, tenths % 10);
        player.showTitle(Title.title(Component.empty(), Text.mm("<green>Course finished <gray>in <white>" + time),
                Title.Times.times(Duration.ofMillis(150), Duration.ofMillis(1800), Duration.ofMillis(400))));
        player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.2f);
        // A task that could not count just now (a sabotage) is still theirs: they stay, to do it again.
        boolean held = tasks.holds(player, visit.house.site);
        boolean counted = tasks.parkoured(player, visit.house.site);
        if (visit.back != null && (counted || !held)) {
            visit.backAt = now + returnSeconds * 1000L;
        }
    }

    // ------------------------------------------------------------------ there and back

    /** The house of a parkour task this player holds, or null. */
    private House destination(Player player) {
        PlayerData pd = plugin.game().get(player);
        if (pd == null) {
            return null;
        }
        for (TaskManager.PlayerTask task : pd.tasks) {
            if (task.def.type != TaskManager.TaskType.PARKOUR || task.site == null) {
                continue;
            }
            for (House house : houses) {
                if (house.site == task.site) {
                    return house;
                }
            }
        }
        return null;
    }

    /** The realm the player is actually running in, even during a temporary parkour visit. */
    World rewardWorld(Player player) {
        Visit visit = visits.get(player.getUniqueId());
        return visit != null && visit.back != null ? visit.back.getWorld() : player.getWorld();
    }

    /** True when this player came to the house by teleport and has not been taken back yet. */
    public boolean visiting(Player player) {
        Visit visit = visits.get(player.getUniqueId());
        return visit != null && visit.back != null;
    }

    /** Why this player cannot be taken to the house right now (MiniMessage), or null when they can. */
    public String refusal(Player player) {
        if (!teleports()) {
            return "<gray>Going to the Parkour House by teleport is switched off on this server.";
        }
        PlayerData pd = plugin.game().get(player);
        if (pd == null || !pd.alive || !plugin.game().isRunning() || player.isDead() || plugin.meetings().active() || pd.returnLocation != null) {
            return "<red>You cannot go there right now.";
        }
        House house = destination(player);
        if (house == null) {
            return "<gray>None of your tasks is at the Parkour House.";
        }
        if (player.getWorld() != house.world) {
            return "<gray>The Parkour House is in the Overworld, and you can only be taken there from the Overworld.";
        }
        if (house.inside(player.getLocation())) {
            return "<gray>You are at the Parkour House already.";
        }
        long wait = readyAt.getOrDefault(player.getUniqueId(), 0L) - System.currentTimeMillis();
        if (wait > 0) {
            return "<red>Ready again in " + Text.time((int) Math.ceil(wait / 1000.0)) + ".";
        }
        return null;
    }

    /** /parkour: to the house for a player with a task there, and back for one who was taken there. */
    public void command(Player player, String[] args) {
        if (warming.containsKey(player.getUniqueId())) {
            player.sendActionBar(Text.mm("<gray>Hold still. A step calls it off."));
            return;
        }
        Visit visit = visits.get(player.getUniqueId());
        if (visit != null && visit.back != null) {
            if (visit.backAt > 0) {
                return;
            }
            if (warmupSeconds > 0) {
                wait(player, true);
            } else {
                back(player, visit, "<gray>You are back where you came from.");
            }
            return;
        }
        if (args.length > 0 && (args[0].equalsIgnoreCase("leave") || args[0].equalsIgnoreCase("back"))) {
            player.sendMessage(Text.prefixed("<gray>You were not taken to the Parkour House, so there is nowhere to take you back to."));
            return;
        }
        String refusal = refusal(player);
        if (refusal != null) {
            player.sendMessage(Text.prefixed(refusal));
            return;
        }
        if (warmupSeconds > 0) {
            wait(player, false);
        } else {
            go(player);
        }
    }

    private void wait(Player player, boolean leaving) {
        player.closeInventory();
        warming.put(player.getUniqueId(), new Warmup(player.getLocation(), System.currentTimeMillis() + warmupSeconds * 1000L, leaving));
    }

    /** Takes the player to the house, and leaves a figure of them where they stood. */
    private void go(Player player) {
        House house = destination(player);
        Visit next = new Visit();
        next.house = house;
        next.back = player.getLocation();
        if (figures) {
            stand(player, next);
        }
        visits.put(player.getUniqueId(), next);
        player.closeInventory();
        player.leaveVehicle();
        player.setFallDistance(0f);
        Teleports.go(plugin, player, house.arrival.clone());
        player.setFallDistance(0f);
        player.playSound(house.arrival, Sound.ENTITY_ENDERMAN_TELEPORT, 0.6f, 1f);
        player.sendMessage(Text.prefixed("<green>You are at the Parkour House. <gray>Reach the <white>" + words(finish)
                + "</white> and you are taken back; <white>/parkour</white> takes you back now."));
    }

    private void back(Player player, Visit visit, String message) {
        drop(player.getUniqueId());
        readyAt.put(player.getUniqueId(), System.currentTimeMillis() + cooldownSeconds * 1000L);
        Location to = SafeLocations.resolveReturn(visit.back);
        player.closeInventory();
        player.leaveVehicle();
        player.setFallDistance(0f);
        Teleports.go(plugin, player, to == null ? visit.back : to);
        player.setFallDistance(0f);
        PlayerData pd = plugin.game().get(player);
        if (pd != null) {
            pd.protectedUntil = System.currentTimeMillis() + plugin.settings().returnProtection * 1000L;
        }
        player.playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.6f, 1f);
        if (message != null) {
            player.sendMessage(Text.prefixed(message));
        }
    }

    /**
     * Something else moved a visitor out of the house: a checkpoint, a command. They went where
     * they meant to go, so they are not taken back. A meeting is different: it puts them back.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        Player player = event.getPlayer();
        Visit visit = visits.get(player.getUniqueId());
        if (visit == null) {
            return;
        }
        PlayerTeleportEvent.TeleportCause cause = event.getCause();
        boolean thrown = cause == PlayerTeleportEvent.TeleportCause.ENDER_PEARL || cause == PlayerTeleportEvent.TeleportCause.CONSUMABLE_EFFECT;
        if (thrown) {
            // A pearl is no way through a course, and no way out of the house either.
            if (visit.running) {
                visit.running = false;
                hint(player, "<gray>A pearl does not count. Start again at the <white>" + words(start) + "</white>.");
            }
            return;
        }
        if (visit.back == null || (cause != PlayerTeleportEvent.TeleportCause.PLUGIN && cause != PlayerTeleportEvent.TeleportCause.COMMAND)) {
            return;
        }
        PlayerData pd = plugin.game().get(player);
        boolean seated = plugin.meetings().active() || (pd != null && pd.returnLocation != null);
        if (!seated && !visit.house.inside(event.getTo())) {
            drop(player.getUniqueId());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        Visit visit = drop(player.getUniqueId());
        told.remove(player.getUniqueId());
        warming.remove(player.getUniqueId());
        // Whoever leaves the server from the house comes back to where they were taken from.
        if (visit != null && visit.back != null && houses.contains(visit.house)) {
            Location to = SafeLocations.resolveReturn(visit.back);
            player.teleport(to == null ? visit.back : to);
        }
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        drop(event.getEntity().getUniqueId());
        warming.remove(event.getEntity().getUniqueId());
    }

    // ------------------------------------------------------------------ what the house is spared

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (!fallDamage && event.getCause() == EntityDamageEvent.DamageCause.FALL && event.getEntity() instanceof Player player
                && houseAt(player.getLocation()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent event) {
        CreatureSpawnEvent.SpawnReason reason = event.getSpawnReason();
        if (reason != CreatureSpawnEvent.SpawnReason.CUSTOM && reason != CreatureSpawnEvent.SpawnReason.COMMAND
                && reason != CreatureSpawnEvent.SpawnReason.SPAWNER_EGG && houseAt(event.getLocation()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (houseAt(event.getBlock()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (houseAt(event.getBlock()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent event) {
        if (houseAt(event.getBlock()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent event) {
        if (houseAt(event.getBlock()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        event.blockList().removeIf(block -> houseAt(block) != null);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        event.blockList().removeIf(block -> houseAt(block) != null);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent event) {
        if (houseAt(event.getBlock()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onEntityChange(EntityChangeBlockEvent event) {
        if (!(event.getEntity() instanceof Player) && houseAt(event.getBlock()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        if (houseAt(event.getBlock()) == null && event.getBlocks().stream().anyMatch(block -> houseAt(block) != null)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        if (houseAt(event.getBlock()) == null && event.getBlocks().stream().anyMatch(block -> houseAt(block) != null)) {
            event.setCancelled(true);
        }
    }

    // ------------------------------------------------------------------ for whoever runs the server

    /** /impostor parkour: what the folder holds, what can be used, and where the house of this match is. */
    public void report(CommandSender sender) {
        if (!enabled) {
            sender.sendMessage(Text.prefixed("<gray>The Parkour House is switched off (tasks.yml, sites.parkour.enabled)."));
            return;
        }
        if (!tasks.usesSite(Sites.Kind.PARKOUR)) {
            sender.sendMessage(Text.prefixed("<gray>The list of tasks has none of type PARKOUR, so no house is built. Add one to the pool in tasks.yml."));
        }
        boolean edit = worldEdit();
        boolean wg = worldGuard();
        sender.sendMessage(Text.prefixed("<gray>WorldEdit: " + (edit ? "<green>found" : "<red>not on the server") + "<gray>. WorldGuard: "
                + (wg ? (guard ? "<green>found" : "<yellow>found, not used") : "<red>not on the server") + "<gray>."));
        File[] files = schematics();
        if (files.length == 0) {
            sender.sendMessage(Text.prefixed("<gray>No schematics in <white><folder></white>: " + (builtIn ? "matches get the plugin's own tower."
                    : "matches have no Parkour House."), "folder", folder.getPath()));
        }
        for (File file : files) {
            String state;
            if (!useSchematics) {
                state = "<yellow>not used: sites.parkour.schematics is off";
            } else if (!edit) {
                state = "<yellow>not used: WorldEdit is not on the server";
            } else {
                try {
                    WorldEditHook.Schematic schematic = WorldEditHook.read(file, List.of(start, finish));
                    String problem = problem(schematic);
                    state = problem != null ? "<red>not used: " + problem : "<green>usable<gray>, " + schematic.width + " x " + schematic.height
                            + " x " + schematic.length + ", " + schematic.count(start) + " start and " + schematic.count(finish) + " finish";
                } catch (Throwable problem) {
                    state = "<red>could not be read: " + problem.getMessage();
                }
            }
            sender.sendMessage(Text.mm("<gray>  <white><file></white> " + state, "file", file.getName()));
        }
        for (House house : houses) {
            Spot end = house.finishes.stream().min((a, b) -> a.y() != b.y() ? Integer.compare(b.y(), a.y())
                    : a.x() != b.x() ? Integer.compare(a.x(), b.x()) : Integer.compare(a.z(), b.z())).orElseThrow();
            sender.sendMessage(Text.prefixed("<gray>This match: <white><name></white>, start at <white><coords></white>, finish at <white><end></white>,"
                            + " from <white><min></white> to <white><max></white><region>.", "name", house.name, "coords", house.site.coords(),
                    "end", end.x() + ", " + end.y() + ", " + end.z(), "min", house.minX + ", " + house.minY + ", " + house.minZ,
                    "max", house.maxX + ", " + house.maxY + ", " + house.maxZ, "region", house.region == null ? "" : ", region " + house.region));
        }
    }
}
