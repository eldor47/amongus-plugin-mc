package com.eldor.speedrunimpostor.game;

import com.destroystokyo.paper.ParticleBuilder;
import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.type.Campfire;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.world.PortalCreateEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Sites: marked places where tasks are done. A set of them (a depot, a signal fire, a dig site
 * and a bounty den) is built around wherever the run has got to, and a new set whenever a
 * player has moved out of reach of every set there is: around spawn, around the portal in the
 * Nether, on the way to the stronghold, on the main island of the End. Everyone sees the same
 * sites, which is what makes "I was at the Depot" something that can be checked.
 *
 * <p>A site is a few blocks, a name floating above it and a column of particles. Its blocks
 * cannot be broken, burnt or blown up, and in a world that outlives the match they are put
 * back the way they were when it ends.
 */
public final class Sites implements Listener {

    public enum Kind {
        DEPOT("Depot", Material.BARREL, 0xE8C05A, "<yellow>", 1, 3.5),
        FIRE("Signal Fire", Material.CAMPFIRE, 0xFF8A3D, "<gold>", 1, 3.9),
        DIG("Dig Site", Material.IRON_SHOVEL, 0xB98A5A, "<#c9a27a>", 1, 2.4),
        DEN("Bounty Den", Material.SKELETON_SKULL, 0xE0483A, "<red>", 2, 4.4),
        /** A building with a course in it, which {@link Parkour} puts up. */
        PARKOUR("Parkour House", Material.GOLDEN_BOOTS, 0x5BD16A, "<green>", 0, 1);

        /** "Depot": what the site is called. In a sentence it is "the Depot". */
        public final String title;
        public final Material icon;
        private final Color beam;
        /** The MiniMessage colour its name is written in. */
        public final String color;
        /** Half the width of what is built: 1 = three blocks across. */
        private final int radius;
        private final double labelHeight;
        /** The texture of the game that stands for the kind on the locator bar, unless tasks.yml names another. */
        private final String texture;

        Kind(String title, Material icon, int beam, String color, int radius, double labelHeight) {
            this.title = title;
            this.icon = icon;
            this.beam = Color.fromRGB(beam);
            this.color = color;
            this.radius = radius;
            this.labelHeight = labelHeight;
            this.texture = switch (name()) {
                case "DEPOT" -> "block/barrel_side";
                case "FIRE" -> "item/campfire";
                case "DIG" -> "item/iron_shovel";
                case "PARKOUR" -> "item/golden_boots";
                default -> "item/bone";
            };
        }

        public String configKey() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    private record Pos(UUID world, int x, int y, int z) {
        static Pos of(Block block) {
            return new Pos(block.getWorld().getUID(), block.getX(), block.getY(), block.getZ());
        }
    }

    /** What a set of sites is built from, which differs with the dimension. */
    private record Palette(Material depotFloor, Material fireFloor, Material[] denFloor, Material post, Material light,
                           Material foundation, Material digTop, Material digDeep) {
    }

    private static final Palette OVERWORLD = new Palette(Material.SPRUCE_PLANKS, Material.COBBLESTONE,
            new Material[] {Material.COBBLESTONE, Material.MOSSY_COBBLESTONE, Material.COBBLED_DEEPSLATE},
            Material.COBBLESTONE_WALL, Material.SOUL_LANTERN, Material.COBBLESTONE, Material.COARSE_DIRT, Material.COBBLESTONE);
    private static final Palette NETHER = new Palette(Material.POLISHED_BLACKSTONE_BRICKS, Material.BLACKSTONE,
            new Material[] {Material.NETHER_BRICKS, Material.CRACKED_NETHER_BRICKS, Material.BLACKSTONE},
            Material.NETHER_BRICK_WALL, Material.SOUL_LANTERN, Material.BLACKSTONE, Material.SOUL_SOIL, Material.BLACKSTONE);
    private static final Palette END = new Palette(Material.PURPUR_BLOCK, Material.END_STONE_BRICKS,
            new Material[] {Material.END_STONE_BRICKS, Material.OBSIDIAN, Material.PURPUR_BLOCK},
            Material.END_STONE_BRICK_WALL, Material.SOUL_LANTERN, Material.END_STONE, Material.END_STONE, Material.END_STONE);

    /** One marked place. */
    public final class Site {
        public final Kind kind;
        /** "2-depot": the set it belongs to and what it is. */
        public final String id;
        private final World world;
        /** The ground block in the middle of the site; what is built stands on it. */
        private final int x;
        private final int y;
        private final int z;
        /** What was here before, so that it can be put back. */
        private final Map<Pos, BlockData> before = new LinkedHashMap<>();
        /** What the site is made of. */
        private final Map<Pos, BlockData> built = new LinkedHashMap<>();
        /** DIG: the blocks over the cache, which are there to be dug out. */
        private final Set<Pos> fill = new HashSet<>();
        /** The block that is clicked: the depot's barrel, the fire, the buried cache. */
        private Pos feature;
        private UUID label;
        /** What stands for the site on the locator bar: something that cannot be seen, in the middle of it. */
        private UUID mark;
        /** FIRE: the match second at which it goes out by itself, or -1. */
        private int burnUntil = -1;
        /** DIG: the match second at which the ground is put back, or -1. */
        private int refillAt = -1;
        /** DIG: true from the moment the cache is taken until the ground is back. */
        private boolean emptied;
        /** PARKOUR: where a player is set down in the house. */
        private Location arrive;
        /** The height the column of light starts over: the ground, or the roof of a house. */
        private int top;
        /** DIG: how far under the ground the cache lies. */
        private int depth;
        /** A site pasted from a schematic: the space it takes up, {minX, minY, minZ, maxX, maxY, maxZ}. Null for the plugin's own. */
        private int[] box;
        /** How far it reaches from its middle, beyond the plugin's own build. */
        private int extent;
        /** The schematic it was pasted from, or null. */
        private String from;

        private Site(Kind kind, int set, Block ground) {
            this.kind = kind;
            this.id = set + "-" + kind.configKey();
            this.world = ground.getWorld();
            this.x = ground.getX();
            this.y = ground.getY();
            this.z = ground.getZ();
            this.top = ground.getY();
        }

        public World world() {
            return world;
        }

        /** Where a player stands when they are there. */
        public Location location() {
            return arrive != null ? arrive.clone() : new Location(world, x + 0.5, y + 1, z + 0.5);
        }

        /** "120, 64, -80" */
        public String coords() {
            return x + ", " + (y + 1) + ", " + z;
        }

        /** "the Depot" */
        public String name() {
            return "the " + kind.title;
        }

        public boolean burning() {
            return burnUntil >= 0;
        }

        /** True for a block inside the space the site takes up, built on or not. */
        private boolean covers(Block block) {
            if (box != null) {
                return block.getWorld() == world && block.getX() >= box[0] && block.getX() <= box[3] && block.getZ() >= box[2]
                        && block.getZ() <= box[5] && block.getY() >= box[1] && block.getY() <= box[4] + 3;
            }
            // A house looks after its own blocks.
            if (kind == Kind.PARKOUR || block.getWorld() != world || Math.abs(block.getX() - x) > kind.radius || Math.abs(block.getZ() - z) > kind.radius) {
                return false;
            }
            return block.getY() >= y - (kind == Kind.DIG ? depth : 0) && block.getY() <= y + 5;
        }
    }

    private final class Zone {
        final int number;
        final World world;
        final Location centre;
        final List<Site> sites = new ArrayList<>();
        boolean ready;

        Zone(int number, Location centre) {
            this.number = number;
            this.world = centre.getWorld();
            this.centre = centre;
        }
    }

    private static final String[] COMPASS = {"north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west"};
    private static final String[] ARROWS = {"↑", "↗", "→", "↘", "↓", "↙", "←", "↖"};
    /** How many spots are tried for one site before it is left out of its set. */
    private static final int ATTEMPTS = 40;
    /** How many of those are for an owner's build, before the plugin builds its own in its place. */
    private static final int OWN_BUILD_TRIES = 25;
    /** Sites of one world keep at least this far apart. */
    private static final int APART = 30;
    /**
     * A bounty den keeps this far from every Nether portal and from the checkpoint, and no portal
     * is placed this close to a den: its mob is out whenever a player is within 40 blocks of it,
     * and players come out of portals and respawn at the checkpoint.
     */
    public static final int DEN_CLEAR = 64;
    /** Every other site keeps this far from a portal, beyond its own size, so no build sits on one. */
    private static final int PORTAL_CLEAR = 8;
    /** How far a site's column of particles is shown. */
    private static final int BEAM_RANGE = 200;
    /** Seconds without digging and without anyone near before a dig site that was left half dug is put back. */
    private static final int ABANDONED = 30;
    /** Seconds between a cache being taken and its ground being put back. */
    private static final int REBURY = 6;

    private final SpeedrunImpostorPlugin plugin;
    private final TaskManager tasks;
    private final Parkour parkour;
    private final SiteSchematics schematics;
    private final List<Zone> zones = new ArrayList<>();
    /** The middle of every Nether portal of the match seen so far: lit, built by the game, or walked through. */
    private final List<Location> portals = new ArrayList<>();
    private final Map<Pos, Site> owned = new HashMap<>();
    /** Counts up whenever the sites are cleared, so that a set still being placed knows it is no longer wanted. */
    private int generation;
    /** When each player was last given a hint at a site, so that clicking is not a stream of messages. */
    private final Map<UUID, Long> told = new HashMap<>();

    private boolean enabled;
    /** False when the list of tasks has none that is done at a site: then there is nothing to build. */
    private boolean used;
    private int minDistance;
    private int maxDistance;
    private int reach;
    private int maxPerWorld;
    private boolean beams;
    private boolean locator;
    /** The texture of the game that stands for each kind on the locator bar: kind -> "minecraft:item/campfire". */
    private Map<String, String> locatorIcons = Map.of();
    private int fireSeconds;
    private int digDepth;

    Sites(SpeedrunImpostorPlugin plugin, TaskManager tasks) {
        this.plugin = plugin;
        this.tasks = tasks;
        this.parkour = new Parkour(plugin, tasks, this);
        this.schematics = new SiteSchematics(plugin);
    }

    /** /impostor schematics: the owner's builds for the sites, and the Parkour House's. */
    public void reportSchematics(CommandSender sender) {
        schematics.report(sender);
        parkour.report(sender);
    }

    /** The Parkour House: the site that is a building. */
    public Parkour parkour() {
        return parkour;
    }

    int generation() {
        return generation;
    }

    int minDistance() {
        return minDistance;
    }

    int maxDistance() {
        return maxDistance;
    }

    /** True when a site keeps this chunk loaded for its place on the locator bar. */
    boolean keeps(World world, int chunkX, int chunkZ) {
        for (Zone zone : zones) {
            for (Site site : zone.sites) {
                if (site.mark != null && site.world == world && site.x >> 4 == chunkX && site.z >> 4 == chunkZ) {
                    return true;
                }
            }
        }
        return false;
    }

    /** True when a site stands in this rectangle or within this many blocks of it. */
    boolean near(World world, int minX, int minZ, int maxX, int maxZ, int margin) {
        for (Zone zone : zones) {
            for (Site site : zone.sites) {
                int reach = margin + site.extent;
                if (site.world == world && site.x >= minX - reach && site.x <= maxX + reach && site.z >= minZ - reach && site.z <= maxZ + reach) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * A house was put up for this set: it becomes one of its sites, with a name over its roof, a
     * place on the locator bar and a column of light like the others. Null when the set is gone.
     */
    Site addHouse(int set, Block under, Location arrive, Location labelAt, int top) {
        Zone zone = null;
        for (Zone candidate : zones) {
            if (candidate.number == set && candidate.world == under.getWorld()) {
                zone = candidate;
            }
        }
        if (zone == null) {
            return null;
        }
        Site site = new Site(Kind.PARKOUR, set, under);
        site.arrive = arrive.clone();
        site.top = top;
        label(site, labelAt);
        if (locator) {
            mark(site);
        }
        zone.sites.add(site);
        if (zone.ready) {
            tasks.sitesReady(zone.world);
        }
        return site;
    }

    void load(YamlConfiguration file) {
        enabled = file.getBoolean("sites.enabled", true);
        minDistance = Math.max(16, Math.min(400, file.getInt("sites.min-distance", 50)));
        maxDistance = Math.max(minDistance + 10, file.getInt("sites.max-distance", 120));
        reach = Math.max(maxDistance + 40, file.getInt("sites.reach", 250));
        maxPerWorld = Math.max(1, file.getInt("sites.max-per-world", 6));
        beams = file.getBoolean("sites.beams", true);
        locator = file.getBoolean("sites.locator-bar", true);
        Map<String, String> icons = new LinkedHashMap<>();
        for (Kind kind : Kind.values()) {
            String asked = file.getString("sites.locator-icons." + kind.configKey(), kind.texture).trim().toLowerCase(Locale.ROOT);
            if (asked.endsWith(".png")) {
                asked = asked.substring(0, asked.length() - 4);
            }
            if (!asked.matches("([a-z0-9_.-]+:)?[a-z0-9_./-]+")) {
                plugin.getLogger().warning("tasks.yml: sites.locator-icons." + kind.configKey() + " is not the name of a texture (" + asked
                        + "); the usual one is used: " + kind.texture);
                asked = kind.texture;
            }
            icons.put(kind.configKey(), asked.contains(":") ? asked : "minecraft:" + asked);
        }
        locatorIcons = locator ? Map.copyOf(icons) : Map.of();
        if (plugin.faces() != null) {
            plugin.faces().sitesChanged();
        }
        parkour.load(file);
        schematics.load(file);
        fireSeconds = Math.max(5, file.getInt("sites.fire-seconds", 45));
        digDepth = Math.max(2, Math.min(12, file.getInt("sites.dig-depth", 6)));
        used = false;
        for (Kind kind : Kind.values()) {
            used |= tasks.usesSite(kind);
        }
    }

    public boolean enabled() {
        return enabled && used && plugin.settings().tasksEnabled;
    }

    /** The texture of the game that stands for each kind of site on the locator bar; empty when the sites are not on it. */
    public Map<String, String> locatorIcons() {
        return locatorIcons;
    }

    /** How far from a site a task for it is still worth keeping. */
    public int leaveRange() {
        return reach + maxDistance;
    }

    // ------------------------------------------------------------------ a match

    /** A new match: nothing is left of the last one's sites, and the first set goes up around the spawn. */
    void begin(Location spawn) {
        clear(false);
        if (enabled() && spawn != null && spawn.getWorld() != null) {
            found(anchor(spawn));
        }
    }

    /**
     * Takes every site away. In a world that is deleted after the match there is nothing to put
     * back; in one that stays, the ground is restored to what it was.
     */
    void clear(boolean restore) {
        generation++;
        parkour.clear(restore);
        for (Zone zone : zones) {
            for (Site site : zone.sites) {
                Entity label = site.label == null ? null : Bukkit.getEntity(site.label);
                if (label != null) {
                    label.remove();
                }
                Entity mark = site.mark == null ? null : Bukkit.getEntity(site.mark);
                if (mark != null) {
                    mark.remove();
                }
                if (site.mark != null && Bukkit.getWorld(site.world.getUID()) != null) {
                    site.world.removePluginChunkTicket(site.x >> 4, site.z >> 4, plugin);
                }
                if (restore && Bukkit.getWorld(site.world.getUID()) != null) {
                    for (Map.Entry<Pos, BlockData> was : site.before.entrySet()) {
                        Pos pos = was.getKey();
                        site.world.getBlockAt(pos.x(), pos.y(), pos.z()).setBlockData(was.getValue(), false);
                    }
                }
            }
        }
        zones.clear();
        owned.clear();
        told.clear();
        portals.clear();
    }

    private boolean inMatch(World world) {
        return !plugin.worlds().hasWorlds() || plugin.worlds().isMatchWorld(world);
    }

    /** The middle of a new set for someone standing here. In the End that is the middle of the main island. */
    private static Location anchor(Location at) {
        if (at.getWorld().getEnvironment() == World.Environment.THE_END && Math.hypot(at.getX(), at.getZ()) < 300) {
            return new Location(at.getWorld(), 0.5, 64, 0.5);
        }
        return at.clone();
    }

    private static double flat(Location a, Location b) {
        return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ());
    }

    /** Once per match second. */
    void tick(int now) {
        if (!enabled()) {
            return;
        }
        if (now % 5 == 0) {
            lookForNewGround();
        }
        for (Zone zone : zones) {
            for (Site site : zone.sites) {
                if (site.burnUntil >= 0 && now >= site.burnUntil) {
                    site.burnUntil = -1;
                    light(site, false);
                }
                if (site.refillAt >= 0 && now >= site.refillAt) {
                    rebury(site, now);
                }
                if (beams) {
                    beam(site);
                }
            }
        }
    }

    /** A new set of sites for any living player who is out of reach of every set in their world. */
    private void lookForNewGround() {
        for (PlayerData pd : plugin.game().living()) {
            Player player = pd.player();
            if (player == null || player.isDead() || !inMatch(player.getWorld())) {
                continue;
            }
            Location here = anchor(player.getLocation());
            int inWorld = 0;
            boolean covered = false;
            for (Zone zone : zones) {
                if (zone.world == here.getWorld()) {
                    inWorld++;
                    covered |= flat(zone.centre, here) <= reach;
                }
            }
            if (!covered && inWorld < maxPerWorld) {
                found(here);
            }
        }
    }

    // ------------------------------------------------------------------ placing

    private void found(Location centre) {
        Zone zone = new Zone(zones.size() + 1, centre);
        zones.add(zone);
        List<Kind> kinds = new ArrayList<>();
        for (Kind kind : Kind.values()) {
            if (kind != Kind.PARKOUR && tasks.usesSite(kind)) {
                kinds.add(kind);
            }
        }
        if (tasks.usesSite(Kind.PARKOUR)) {
            parkour.raise(centre, zone.number, generation);
        }
        List<SiteSchematics.Plan> plans = new ArrayList<>();
        for (Kind kind : kinds) {
            plans.add(schematics.pick(kind));
        }
        place(zone, kinds, plans, 0, 0, ThreadLocalRandom.current().nextDouble(Math.PI * 2), generation);
    }

    /**
     * Places the sites of a set one after the other, each in its own direction from the middle.
     * A spot is looked at once its chunk is there, which the server fetches in the background.
     */
    private void place(Zone zone, List<Kind> kinds, List<SiteSchematics.Plan> plans, int index, int attempt, double turn, int serial) {
        if (serial != generation || Bukkit.getWorld(zone.world.getUID()) == null) {
            return;
        }
        if (index >= kinds.size()) {
            zone.ready = true;
            StringBuilder list = new StringBuilder();
            for (Site site : zone.sites) {
                list.append(list.isEmpty() ? "" : "; ").append(site.kind.title).append(" at ").append(site.coords());
            }
            plugin.getLogger().info("Sites, set " + zone.number + " in " + zone.world.getName() + ": " + (list.isEmpty() ? "none" : list));
            tasks.sitesReady(zone.world);
            return;
        }
        Kind kind = kinds.get(index);
        if (attempt >= ATTEMPTS) {
            plugin.getLogger().warning("Sites: found no ground for a " + kind.title + " around " + zone.centre.getBlockX() + ", "
                    + zone.centre.getBlockZ() + " in " + zone.world.getName() + "; this set has none.");
            place(zone, kinds, plans, index + 1, 0, turn, serial);
            return;
        }
        // An owner's build that keeps finding no room gives way to the plugin's own, which needs little.
        SiteSchematics.Plan plan = attempt < OWN_BUILD_TRIES ? plans.get(index) : null;
        if (attempt == OWN_BUILD_TRIES && plans.get(index) != null) {
            plugin.getLogger().warning("Sites: found no room for " + kind.configKey() + "/" + plans.get(index).name + " around " + zone.centre.getBlockX()
                    + ", " + zone.centre.getBlockZ() + " in " + zone.world.getName() + "; the plugin's own " + kind.title + " is built there instead.");
        }
        ThreadLocalRandom random = ThreadLocalRandom.current();
        double slice = Math.PI * 2 / kinds.size();
        // Its own direction first; when that keeps failing (a lake, a cliff, the edge of an island), any.
        double angle = attempt < ATTEMPTS / 2 ? turn + slice * index + (random.nextDouble() - 0.5) * slice * 0.8
                : random.nextDouble(Math.PI * 2);
        double distance = minDistance + random.nextDouble() * (maxDistance - minDistance);
        int rawX = (int) Math.floor(zone.centre.getX() + Math.cos(angle) * distance);
        int rawZ = (int) Math.floor(zone.centre.getZ() + Math.sin(angle) * distance);
        // Away from the chunk's edge, so that the whole site lies in the one chunk that is fetched.
        int x = (rawX >> 4 << 4) + Math.max(3, Math.min(12, rawX & 15));
        int z = (rawZ >> 4 << 4) + Math.max(3, Math.min(12, rawZ & 15));
        // An owner's build is laid out with its middle on the spot; every chunk under it is fetched.
        int minX = plan == null ? x : x - plan.width / 2;
        int minZ = plan == null ? z : z - plan.length / 2;
        int maxX = plan == null ? x : minX + plan.width - 1;
        int maxZ = plan == null ? z : minZ + plan.length - 1;
        List<CompletableFuture<?>> chunks = new ArrayList<>();
        for (int cx = minX >> 4; cx <= maxX >> 4; cx++) {
            for (int cz = minZ >> 4; cz <= maxZ >> 4; cz++) {
                chunks.add(zone.world.getChunkAtAsync(cx, cz));
            }
        }
        CompletableFuture.allOf(chunks.toArray(new CompletableFuture[0])).whenComplete((done, failed) -> {
            Runnable next = () -> {
                if (serial != generation || Bukkit.getWorld(zone.world.getUID()) == null) {
                    return;
                }
                boolean built = false;
                if (failed != null) {
                    built = false;
                } else if (plan != null) {
                    Integer base = tooNear(kind, zone.world, (minX + maxX) / 2, (minZ + maxZ) / 2, plan.extent()) ? null
                            : base(zone, plan, minX, minZ, maxX, maxZ);
                    built = base != null && paste(zone, kind, plan, minX, base, minZ);
                } else {
                    Block ground = ground(zone, kind, x, z);
                    if (ground != null) {
                        build(zone, kind, ground);
                        built = true;
                    }
                }
                place(zone, kinds, plans, built ? index + 1 : index, built ? 0 : attempt + 1, turn, serial);
            };
            if (Bukkit.isPrimaryThread()) {
                next.run();
            } else {
                Bukkit.getScheduler().runTask(plugin, next);
            }
        });
    }

    /** True when another site, or the house, is too close to a site that reaches this far from this spot. */
    private boolean crowded(World world, int x, int z, int extent) {
        for (Zone other : zones) {
            for (Site site : other.sites) {
                if (site.world == world && Math.hypot(site.x - x, site.z - z) < APART + site.extent + extent) {
                    return true;
                }
            }
        }
        return parkour.claims(world, x, z, 10 + extent);
    }

    /** True when a site of this kind here would be too close to a portal, or a den to the checkpoint. */
    private boolean tooNear(Kind kind, World world, int x, int z, int extent) {
        int clear = (kind == Kind.DEN ? DEN_CLEAR : PORTAL_CLEAR) + extent;
        for (Location portal : portals) {
            if (portal.getWorld() == world && Math.hypot(portal.getX() - x, portal.getZ() - z) < clear) {
                return true;
            }
        }
        Location checkpoint = plugin.checkpoints().location();
        return kind == Kind.DEN && checkpoint != null && checkpoint.getWorld() == world
                && Math.hypot(checkpoint.getX() - x, checkpoint.getZ() - z) < clear;
    }

    // ------------------------------------------------------------------ portals

    private void portalAt(Location at) {
        if (at == null || at.getWorld() == null || !inMatch(at.getWorld())) {
            return;
        }
        for (Location known : portals) {
            if (known.getWorld() == at.getWorld() && known.distanceSquared(at) < 16) {
                return;
            }
        }
        portals.add(at.clone());
    }

    /** True when a portal of the match is known within this many blocks, sideways, of a spot. */
    public boolean portalNear(Location at, int radius) {
        for (Location known : portals) {
            if (known.getWorld() == at.getWorld() && Math.hypot(known.getX() - at.getX(), known.getZ() - at.getZ()) <= radius) {
                return true;
            }
        }
        return false;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPortalCreate(PortalCreateEvent event) {
        double x = 0;
        double y = 0;
        double z = 0;
        int count = 0;
        for (org.bukkit.block.BlockState block : event.getBlocks()) {
            if (block.getType() == Material.NETHER_PORTAL) {
                x += block.getX() + 0.5;
                y += block.getY();
                z += block.getZ() + 0.5;
                count++;
            }
        }
        if (count > 0) {
            portalAt(new Location(event.getWorld(), x / count, y / count, z / count));
        }
    }

    /** A portal that was there before anyone lit it in this match (a world that outlives matches), and the one they come out of. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPortalUse(PlayerPortalEvent event) {
        if (event.getCause() != org.bukkit.event.player.PlayerTeleportEvent.TeleportCause.NETHER_PORTAL) {
            return;
        }
        portalAt(event.getFrom());
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline() && player.getLocation().getBlock().getType() == Material.NETHER_PORTAL) {
                portalAt(player.getLocation());
            }
        });
    }

    /**
     * Where to aim a new portal so that it comes out well away from every bounty den: the spot
     * itself, or that spot pushed straight away from a den that is too close.
     */
    public Location awayFromDens(Location to) {
        Location out = to.clone();
        for (int round = 0; round < 4; round++) {
            Site close = null;
            for (Zone zone : zones) {
                for (Site site : zone.sites) {
                    if (site.kind == Kind.DEN && site.world == out.getWorld()
                            && Math.hypot(site.x + 0.5 - out.getX(), site.z + 0.5 - out.getZ()) < DEN_CLEAR + site.extent) {
                        close = site;
                    }
                }
            }
            if (close == null) {
                return out;
            }
            double dx = out.getX() - (close.x + 0.5);
            double dz = out.getZ() - (close.z + 0.5);
            double length = Math.hypot(dx, dz);
            if (length < 1) {
                double angle = ThreadLocalRandom.current().nextDouble(Math.PI * 2);
                dx = Math.cos(angle);
                dz = Math.sin(angle);
                length = 1;
            }
            double far = DEN_CLEAR + close.extent + 6;
            out.setX(close.x + 0.5 + dx / length * far);
            out.setZ(close.z + 0.5 + dz / length * far);
        }
        return out;
    }

    /** True when a portal must not stand on this column: too close to a den, or on or against any other site. */
    public boolean keepsClear(World world, int x, int z) {
        for (Zone zone : zones) {
            for (Site site : zone.sites) {
                if (site.world == world && Math.hypot(site.x - x, site.z - z)
                        < (site.kind == Kind.DEN ? DEN_CLEAR : 4) + site.extent) {
                    return true;
                }
            }
        }
        return false;
    }

    /** The top of the ground in this column, under any tree; null for water, lava or the void. */
    private static Integer surface(World world, int x, int z, int near) {
        if (world.getEnvironment() == World.Environment.NETHER) {
            Block floor = netherFloor(world, x, z, near);
            return floor == null ? null : floor.getY();
        }
        int y = world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
        Block block = world.getBlockAt(x, y, z);
        while (y > world.getMinHeight() + 1 && !block.isLiquid()
                && (!block.isSolid() || Tag.LOGS.isTagged(block.getType()) || Tag.LEAVES.isTagged(block.getType()))) {
            block = world.getBlockAt(x, --y, z);
        }
        return block.isLiquid() || !block.isSolid() ? null : y;
    }

    /**
     * The height the ground layer of an owner's build goes at on these columns: the usual height of
     * the ground there. Null when this is no place for it: over water, on a slope too steep, across
     * the border or too close to another site.
     */
    private Integer base(Zone zone, SiteSchematics.Plan plan, int minX, int minZ, int maxX, int maxZ) {
        World world = zone.world;
        for (int[] corner : new int[][] {{minX - 3, minZ - 3}, {maxX + 3, maxZ + 3}, {minX - 3, maxZ + 3}, {maxX + 3, minZ - 3}}) {
            if (!world.getWorldBorder().isInside(new Location(world, corner[0], 64, corner[1]))) {
                return null;
            }
        }
        if (crowded(world, (minX + maxX) / 2, (minZ + maxZ) / 2, plan.extent())) {
            return null;
        }
        int[] heights = new int[plan.width * plan.length];
        int count = 0;
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                Integer top = surface(world, x, z, zone.centre.getBlockY());
                if (top == null) {
                    return null;
                }
                heights[count++] = top;
            }
        }
        Arrays.sort(heights);
        if (heights[heights.length - 1] - heights[0] > 3 + Math.max(plan.width, plan.length) / 6) {
            return null;
        }
        int base = heights[heights.length / 2];
        if (base - plan.ground - 4 <= world.getMinHeight() || base + (plan.height - plan.ground) + 6 >= world.getMaxHeight()) {
            return null;
        }
        return base;
    }

    /** Of these spots in a build, the one nearest its middle; null when there is none. */
    private static int[] nearest(List<int[]> spots, SiteSchematics.Plan plan, java.util.function.Predicate<int[]> wanted) {
        int[] best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int[] spot : spots) {
            double distance = Math.hypot(spot[0] - (plan.width - 1) / 2.0, spot[2] - (plan.length - 1) / 2.0);
            if (wanted.test(spot) && distance < bestDistance) {
                best = spot;
                bestDistance = distance;
            }
        }
        return best;
    }

    /**
     * Puts an owner's build up with its ground layer at this height, and makes it a site: what
     * players click is found in it, what it is made of cannot be broken, and in a world that is
     * kept everything it took the place of comes back after the match. False when it failed.
     */
    private boolean paste(Zone zone, Kind kind, SiteSchematics.Plan plan, int minX, int base, int minZ) {
        World world = zone.world;
        int minY = base - plan.ground;
        int maxX = minX + plan.width - 1;
        int maxY = minY + plan.height - 1;
        int maxZ = minZ + plan.length - 1;
        boolean keep = !plugin.worlds().hasWorlds();
        Map<Pos, BlockData> before = new LinkedHashMap<>();
        Palette palette = switch (world.getEnvironment()) {
            case NETHER -> NETHER;
            case THE_END -> END;
            default -> OVERWORLD;
        };
        BlockData air = Material.AIR.createBlockData();
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                // Built out from a slope: what is under the build is filled in.
                for (int down = 1; down <= 12; down++) {
                    Block under = world.getBlockAt(x, minY - down, z);
                    if (under.isSolid()) {
                        break;
                    }
                    if (keep) {
                        before.putIfAbsent(Pos.of(under), under.getBlockData());
                    }
                    under.setType(palette.foundation(), false);
                }
                int top = Math.min(world.getMaxHeight() - 1, Math.max(maxY, world.getHighestBlockYAt(x, z, HeightMap.WORLD_SURFACE)));
                if (world.getEnvironment() == World.Environment.NETHER) {
                    top = Math.min(top, maxY + 3);
                }
                for (int y = minY; y <= top; y++) {
                    Block block = world.getBlockAt(x, y, z);
                    if (keep) {
                        before.putIfAbsent(Pos.of(block), block.getBlockData());
                    }
                    // Cut into a slope: what stands over the build goes too.
                    if (y > maxY && !block.getType().isAir()) {
                        block.setBlockData(air, false);
                    }
                }
            }
        }
        try {
            plan.paster.paste(world, minX, minY, minZ);
        } catch (Throwable problem) {
            plugin.getLogger().log(java.util.logging.Level.WARNING, "Sites: " + kind.configKey() + "/" + plan.name + " could not be put up", problem);
            if (keep) {
                before.forEach((pos, data) -> world.getBlockAt(pos.x(), pos.y(), pos.z()).setBlockData(data, false));
            }
            return false;
        }
        // The block that does the work, and the spot that stands for the site.
        int[] feature = switch (kind) {
            case DEPOT -> nearest(plan.barrels, plan, at -> at[1] >= plan.ground);
            case FIRE -> nearest(plan.fires, plan, at -> at[1] >= plan.ground);
            case DIG -> nearest(plan.barrels, plan, at -> at[1] < plan.ground);
            default -> null;
        };
        int spotX;
        int spotZ;
        int spotY = base;
        if (feature != null) {
            spotX = minX + feature[0];
            spotZ = minZ + feature[2];
        } else {
            // The den: the floor nearest the middle that a mob can stand on.
            int[] floor = denFloor(world, minX, minY, minZ, maxX, maxY, maxZ, base);
            spotX = floor[0];
            spotY = floor[1];
            spotZ = floor[2];
        }
        Site site = new Site(kind, zone.number, world.getBlockAt(spotX, spotY, spotZ));
        site.box = new int[] {minX, minY, minZ, maxX, maxY, maxZ};
        site.extent = plan.extent();
        site.top = maxY;
        site.from = plan.name;
        site.before.putAll(before);
        Block cache = feature == null ? null : world.getBlockAt(minX + feature[0], minY + feature[1], minZ + feature[2]);
        if (cache != null) {
            site.feature = Pos.of(cache);
        }
        if (kind == Kind.DIG && cache != null) {
            site.depth = base - cache.getY();
        }
        if (kind == Kind.FIRE && cache != null && cache.getBlockData() instanceof Campfire fire) {
            // It is there to be lit, and its smoke to be seen from far off.
            fire.setLit(false);
            fire.setSignalFire(true);
            cache.setBlockData(fire, false);
        }
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    Block block = world.getBlockAt(x, y, z);
                    if (block.getType().isAir()) {
                        continue;
                    }
                    Pos pos = Pos.of(block);
                    site.built.put(pos, block.getBlockData());
                    owned.put(pos, site);
                    // DIG: what lies over the cache, three across, is there to be dug through.
                    if (kind == Kind.DIG && cache != null && y > cache.getY() && Math.abs(x - cache.getX()) <= 1 && Math.abs(z - cache.getZ()) <= 1) {
                        site.fill.add(pos);
                    }
                }
            }
        }
        label(site, new Location(world, (minX + maxX + 1) / 2.0, maxY + 1.8, (minZ + maxZ + 1) / 2.0));
        if (locator) {
            mark(site);
        }
        zone.sites.add(site);
        return true;
    }

    /**
     * The floor nearest the middle of a build that a mob can stand on: {x, y, z} of the block under
     * its feet. The ground layer first, so that it is not the top of a statue; any height after that.
     */
    private static int[] denFloor(World world, int minX, int minY, int minZ, int maxX, int maxY, int maxZ, int base) {
        double midX = (minX + maxX) / 2.0;
        double midZ = (minZ + maxZ) / 2.0;
        for (int high : new int[] {base, maxY}) {
            int[] best = null;
            double bestDistance = Double.MAX_VALUE;
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    double distance = Math.hypot(x - midX, z - midZ);
                    if (distance >= bestDistance) {
                        continue;
                    }
                    for (int y = base; y <= high; y++) {
                        Block floor = world.getBlockAt(x, y, z);
                        if (floor.isSolid() && floor.getRelative(0, 1, 0).isPassable() && floor.getRelative(0, 2, 0).isPassable()
                                && !floor.getRelative(0, 1, 0).isLiquid()) {
                            best = new int[] {x, y, z};
                            bestDistance = distance;
                            break;
                        }
                    }
                }
            }
            if (best != null) {
                return best;
            }
        }
        return new int[] {(int) Math.floor(midX), maxY, (int) Math.floor(midZ)};
    }

    /** The ground block a site of this kind can stand on in this column, or null when it is no place for one. */
    private Block ground(Zone zone, Kind kind, int x, int z) {
        World world = zone.world;
        for (int[] corner : new int[][] {{-6, -6}, {6, 6}, {-6, 6}, {6, -6}}) {
            if (!world.getWorldBorder().isInside(new Location(world, x + corner[0], 64, z + corner[1]))) {
                return null;
            }
        }
        if (crowded(world, x, z, 0) || tooNear(kind, world, x, z, 0)) {
            return null;
        }
        Block ground;
        if (world.getEnvironment() == World.Environment.NETHER) {
            ground = netherFloor(world, x, z, zone.centre.getBlockY());
        } else {
            ground = world.getBlockAt(x, world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES), z);
            if (Tag.LOGS.isTagged(ground.getType())) {
                return null;
            }
        }
        if (ground == null || !ground.isSolid() || ground.getY() - digDepth - 3 <= world.getMinHeight()
                || ground.getY() + 8 >= world.getMaxHeight()) {
            return null;
        }
        // A site is cut into a slope or built out from it, up to three blocks either way. It is
        // not put in water or lava, into a cliff or over a drop.
        for (int dx = -kind.radius; dx <= kind.radius; dx++) {
            for (int dz = -kind.radius; dz <= kind.radius; dz++) {
                Block top = ground.getRelative(dx, 0, dz);
                boolean footing = false;
                for (int down = 0; down <= 3; down++) {
                    Block under = top.getRelative(0, -down, 0);
                    if (under.isLiquid()) {
                        return null;
                    }
                    if (under.isSolid()) {
                        footing = true;
                        break;
                    }
                }
                if (!footing) {
                    return null;
                }
                for (int up = 1; up <= 4; up++) {
                    Block space = top.getRelative(0, up, 0);
                    if (space.isLiquid() || (up == 4 && hard(space))) {
                        return null;
                    }
                }
            }
        }
        return ground;
    }

    /** True for a block that is ground or rock, and not a tree, which may be cut into. */
    private static boolean hard(Block block) {
        return !block.isPassable() && !Tag.LEAVES.isTagged(block.getType()) && !Tag.LOGS.isTagged(block.getType());
    }

    /** The Nether has a roof, so the ground is looked for from the height of the set's middle, up and down. */
    private static Block netherFloor(World world, int x, int z, int near) {
        int from = Math.max(34, Math.min(110, near));
        for (int step = 0; step <= 48; step++) {
            for (int sign = 1; sign >= -1; sign -= 2) {
                int y = from + step * sign;
                if (y < 32 || y > 112) {
                    continue;
                }
                Block floor = world.getBlockAt(x, y, z);
                if (floor.isSolid() && floor.getType() != Material.BEDROCK && open(floor)) {
                    return floor;
                }
                if (step == 0) {
                    break;
                }
            }
        }
        return null;
    }

    private static boolean open(Block floor) {
        for (int up = 1; up <= 4; up++) {
            Block space = floor.getRelative(0, up, 0);
            if (!space.isPassable() || space.isLiquid()) {
                return false;
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ building

    private void set(Site site, Block block, BlockData data) {
        Pos pos = Pos.of(block);
        site.before.putIfAbsent(pos, block.getBlockData());
        block.setBlockData(data, false);
        if (data.getMaterial().isAir()) {
            site.built.remove(pos);
            owned.remove(pos);
        } else {
            site.built.put(pos, data);
            owned.put(pos, site);
        }
    }

    private void set(Site site, Block block, Material material) {
        set(site, block, material.createBlockData());
    }

    private void build(Zone zone, Kind kind, Block ground) {
        Site site = new Site(kind, zone.number, ground);
        site.depth = digDepth;
        Palette palette = switch (ground.getWorld().getEnvironment()) {
            case NETHER -> NETHER;
            case THE_END -> END;
            default -> OVERWORLD;
        };
        ThreadLocalRandom random = ThreadLocalRandom.current();
        for (int dx = -kind.radius; dx <= kind.radius; dx++) {
            for (int dz = -kind.radius; dz <= kind.radius; dz++) {
                Block top = ground.getRelative(dx, 0, dz);
                for (int down = 1; down <= 3; down++) {
                    Block under = top.getRelative(0, -down, 0);
                    if (under.isSolid()) {
                        break;
                    }
                    set(site, under, palette.foundation());
                }
                set(site, top, switch (kind) {
                    case DEPOT -> palette.depotFloor();
                    case FIRE -> palette.fireFloor();
                    case DIG -> palette.digTop();
                    default -> palette.denFloor()[random.nextInt(palette.denFloor().length)];
                });
                for (int up = 1; up <= 4; up++) {
                    Block space = top.getRelative(0, up, 0);
                    if (!space.getType().isAir()) {
                        set(site, space, Material.AIR);
                    }
                }
            }
        }
        BlockData barrel = Material.BARREL.createBlockData(data -> ((Directional) data).setFacing(BlockFace.UP));
        switch (kind) {
            case DEPOT -> {
                set(site, ground.getRelative(0, 1, 0), barrel);
                set(site, ground.getRelative(0, 2, 0), Material.LANTERN);
                site.feature = Pos.of(ground.getRelative(0, 1, 0));
            }
            case FIRE -> {
                // A campfire on a hay bale is a signal fire: its smoke rises far higher.
                set(site, ground.getRelative(0, 1, 0), Material.HAY_BLOCK);
                set(site, ground.getRelative(0, 2, 0), Material.CAMPFIRE.createBlockData(data -> {
                    ((Campfire) data).setLit(false);
                    ((Campfire) data).setSignalFire(true);
                }));
                site.feature = Pos.of(ground.getRelative(0, 2, 0));
            }
            case DIG -> {
                for (int down = 0; down < digDepth; down++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            Block block = ground.getRelative(dx, -down, dz);
                            set(site, block, down < 2 ? palette.digTop() : palette.digDeep());
                            site.fill.add(Pos.of(block));
                        }
                    }
                }
                set(site, ground.getRelative(0, -digDepth, 0), barrel);
                site.feature = Pos.of(ground.getRelative(0, -digDepth, 0));
            }
            case DEN -> {
                for (int[] corner : new int[][] {{-2, -2}, {2, 2}, {-2, 2}, {2, -2}}) {
                    Block foot = ground.getRelative(corner[0], 1, corner[1]);
                    set(site, foot, palette.post());
                    set(site, foot.getRelative(BlockFace.UP), palette.post());
                    set(site, foot.getRelative(0, 2, 0), palette.light());
                }
            }
            default -> {
            }
        }
        label(site, site.location().add(0, kind.labelHeight - 1, 0));
        if (locator) {
            mark(site);
        }
        zone.sites.add(site);
    }

    /** The name of a site, floating where it can be read from the ground. */
    private void label(Site site, Location at) {
        Kind kind = site.kind;
        site.label = site.world.spawn(at, TextDisplay.class, entity -> {
            entity.text(Text.mm(kind.color + "<bold>" + kind.title));
            entity.setBillboard(Display.Billboard.CENTER);
            entity.setSeeThrough(true);
            entity.setShadowed(true);
            entity.setBrightness(new Display.Brightness(15, 15));
            entity.setViewRange(4f);
            entity.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(2.2f, 2.2f, 2.2f), new AxisAngle4f()));
            entity.setPersistent(true);
            plugin.tag(entity);
        }).getUniqueId();
    }

    /**
     * Puts the site on the locator bar. The bar shows living things, so what stands for a site is an
     * armour stand nobody can see or touch; and it only shows what is in a chunk the server has
     * loaded, so the site's chunk is kept loaded for as long as the site is there.
     */
    private void mark(Site site) {
        site.world.addPluginChunkTicket(site.x >> 4, site.z >> 4, plugin);
        ArmorStand stand = site.world.spawn(site.location(), ArmorStand.class, entity -> {
            entity.setMarker(true);
            entity.setInvisible(true);
            entity.setGravity(false);
            entity.setInvulnerable(true);
            entity.setSilent(true);
            entity.setCollidable(false);
            entity.setPersistent(true);
            plugin.tag(entity);
        });
        site.mark = stand.getUniqueId();
        // As far as a task for the site is kept: the sites of a set left behind are off the bar.
        plugin.faces().site(stand, site.kind.configKey(), site.kind.beam.asRGB(), leaveRange());
    }

    private void light(Site site, boolean lit) {
        if (site.feature == null) {
            return;
        }
        Block block = site.world.getBlockAt(site.feature.x(), site.feature.y(), site.feature.z());
        if (block.getBlockData() instanceof Campfire fire && fire.isLit() != lit) {
            fire.setLit(lit);
            block.setBlockData(fire, false);
        }
    }

    /**
     * Puts the ground of a dig site back. After a cache was taken that happens whoever is in the
     * hole: they are set on top of it. A hole that was only started is left alone while someone
     * is near.
     */
    private void rebury(Site site, int now) {
        Location middle = site.location();
        List<Player> inside = new ArrayList<>();
        boolean near = false;
        for (Player player : site.world.getPlayers()) {
            Location at = player.getLocation();
            double side = Math.max(Math.abs(at.getX() - middle.getX()), Math.abs(at.getZ() - middle.getZ()));
            near |= side <= 6 + site.extent && Math.abs(at.getY() - middle.getY()) <= site.depth + 6;
            if (side <= 1.8 && at.getY() < middle.getY() - 0.1 && at.getY() >= middle.getY() - site.depth - 2) {
                inside.add(player);
            }
        }
        if (!site.emptied && near) {
            site.refillAt = now + 10;
            return;
        }
        for (Pos pos : site.fill) {
            Block block = site.world.getBlockAt(pos.x(), pos.y(), pos.z());
            BlockData data = site.built.get(pos);
            if (data != null && !block.getBlockData().matches(data)) {
                block.setBlockData(data, false);
            }
        }
        for (Player player : inside) {
            Location up = middle.clone();
            up.setYaw(player.getLocation().getYaw());
            up.setPitch(player.getLocation().getPitch());
            player.teleport(up);
        }
        site.refillAt = -1;
        site.emptied = false;
    }

    private void beam(Site site) {
        List<Player> near = new ArrayList<>();
        for (Player player : site.world.getPlayers()) {
            Location at = player.getLocation();
            if (Math.hypot(at.getX() - site.x, at.getZ() - site.z) <= BEAM_RANGE) {
                near.add(player);
            }
        }
        if (near.isEmpty()) {
            return;
        }
        Location middle = new Location(site.world, site.x + 0.5, site.top + 17, site.z + 0.5);
        new ParticleBuilder(Particle.DUST).location(middle).offset(0.15, 7, 0.15).count(36).extra(0)
                .color(site.kind.beam, 2.6f).force(true).receivers(near).spawn();
        new ParticleBuilder(Particle.END_ROD).location(middle).offset(0.1, 7, 0.1).count(8).extra(0)
                .force(true).receivers(near).spawn();
    }

    // ------------------------------------------------------------------ questions

    /** The nearest finished site of this kind that is close enough to send this player to, or null. */
    public Site nearest(Location from, Kind kind) {
        Site best = null;
        // A player is taken to the house and back, so it is never too far while it is in their world.
        double bestDistance = kind == Kind.PARKOUR ? Double.MAX_VALUE : leaveRange();
        for (Zone zone : zones) {
            if (!zone.ready || zone.world != from.getWorld()) {
                continue;
            }
            for (Site site : zone.sites) {
                double distance = flat(site.location(), from);
                if (site.kind == kind && distance < bestDistance) {
                    best = site;
                    bestDistance = distance;
                }
            }
        }
        return best;
    }

    /** True when the site is too far from the player for a task there to be kept: another world, or left behind. */
    public boolean leftBehind(Player player, Site site) {
        if (site.kind == Kind.PARKOUR) {
            return player.getWorld() != site.world;
        }
        return player.getWorld() != site.world || flat(player.getLocation(), site.location()) > leaveRange() + 60;
    }

    /** Every finished site in this world, nearest first. */
    public List<Site> sitesIn(Location from) {
        List<Site> found = new ArrayList<>();
        for (Zone zone : zones) {
            if (zone.ready && zone.world == from.getWorld()) {
                found.addAll(zone.sites);
            }
        }
        found.sort((a, b) -> Double.compare(flat(a.location(), from), flat(b.location(), from)));
        return found;
    }

    /**
     * The sites of these kinds, in this order, from the set with the most living players around
     * it that has all of them; null when no set has.
     */
    public List<Site> busiestSet(Kind... kinds) {
        List<Site> best = null;
        int most = 0;
        for (Zone zone : zones) {
            if (!zone.ready) {
                continue;
            }
            List<Site> found = new ArrayList<>();
            for (Kind kind : kinds) {
                zone.sites.stream().filter(site -> site.kind == kind).findFirst().ifPresent(found::add);
            }
            if (found.size() < kinds.length) {
                continue;
            }
            int count = 0;
            for (PlayerData pd : plugin.game().living()) {
                Player player = pd.player();
                if (player != null && player.getWorld() == zone.world && flat(player.getLocation(), zone.centre) <= reach) {
                    count++;
                }
            }
            if (count > most) {
                most = count;
                best = found;
            }
        }
        return best;
    }

    /** The site of this kind in the same set as this one, or null. */
    public Site sibling(Site site, Kind kind) {
        for (Zone zone : zones) {
            if (zone.sites.contains(site)) {
                return zone.sites.stream().filter(other -> other.kind == kind).findFirst().orElse(null);
            }
        }
        return null;
    }

    /** True when this block is one of a site's own, which cannot be broken. */
    public boolean owns(Block block) {
        return owned.containsKey(Pos.of(block));
    }

    /** The den of the set that has the most living players around it, or null. */
    Site busiestDen() {
        Site best = null;
        int most = 0;
        for (Zone zone : zones) {
            Site den = zone.ready ? zone.sites.stream().filter(site -> site.kind == Kind.DEN).findFirst().orElse(null) : null;
            if (den == null) {
                continue;
            }
            int count = 0;
            for (PlayerData pd : plugin.game().living()) {
                Player player = pd.player();
                if (player != null && player.getWorld() == zone.world && flat(player.getLocation(), zone.centre) <= reach) {
                    count++;
                }
            }
            if (count > most) {
                most = count;
                best = den;
            }
        }
        return best;
    }

    /** "84 blocks north-east" */
    public static String away(Location from, Site site) {
        if (from.getWorld() != site.world) {
            return "in another dimension";
        }
        Location to = site.location();
        int distance = (int) Math.round(flat(from, to));
        if (distance < 4) {
            return "right here";
        }
        double bearing = Math.atan2(to.getX() - from.getX(), -(to.getZ() - from.getZ()));
        return distance + " blocks " + COMPASS[Math.floorMod((int) Math.round(bearing / (Math.PI / 4)), 8)];
    }

    /** "84m" and an arrow that points to the site from where the player is looking. */
    public static String pointer(Location from, Site site) {
        if (from.getWorld() != site.world) {
            return "";
        }
        Location to = site.location();
        int distance = (int) Math.round(flat(from, to));
        if (distance < 4) {
            return "here";
        }
        // Yaw 0 looks south (+z) and grows turning right.
        double bearing = Math.toDegrees(Math.atan2(-(to.getX() - from.getX()), to.getZ() - from.getZ()));
        int turn = Math.floorMod((int) Math.round((bearing - from.getYaw()) / 45.0), 8);
        return distance + "m " + ARROWS[turn];
    }

    /** /impostor sites: where everything is, for whoever runs the match. */
    public void report(CommandSender sender) {
        if (!plugin.game().isActive()) {
            sender.sendMessage(Text.prefixed("<gray>There is no match in progress."));
            return;
        }
        if (zones.isEmpty()) {
            sender.sendMessage(Text.prefixed(enabled() ? "<gray>No sites have been placed yet." : "<gray>Sites are switched off (tasks.yml, sites.enabled)."));
            return;
        }
        for (Zone zone : zones) {
            sender.sendMessage(Text.prefixed("<yellow>Set <n></yellow> <gray>in <world> around <x>, <z><state>", "n", String.valueOf(zone.number),
                    "world", zone.world.getName(), "x", String.valueOf(zone.centre.getBlockX()), "z", String.valueOf(zone.centre.getBlockZ()),
                    "state", zone.ready ? "" : " (being placed)"));
            for (Site site : zone.sites) {
                sender.sendMessage(Text.mm("<gray>  " + site.kind.color + "<title> <white><coords> <dark_gray><id><state><from>",
                        "title", site.kind.title, "coords", site.coords(), "id", site.id,
                        "state", site.burning() ? " burning" : site.emptied ? " emptied" : "",
                        "from", site.from == null ? "" : " (" + site.from + ")"));
            }
        }
    }

    // ------------------------------------------------------------------ what players do there

    private boolean playing(Player player) {
        PlayerData pd = plugin.game().get(player);
        return pd != null && pd.alive && plugin.game().isRunning();
    }

    private void hint(Player player, String message, String... placeholders) {
        long now = System.currentTimeMillis();
        Long last = told.get(player.getUniqueId());
        if (last != null && now - last < 1500) {
            return;
        }
        told.put(player.getUniqueId(), now);
        player.sendMessage(Text.prefixed(message, placeholders));
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getClickedBlock() == null) {
            return;
        }
        Pos pos = Pos.of(event.getClickedBlock());
        Site site = owned.get(pos);
        if (site == null || !pos.equals(site.feature)) {
            return;
        }
        if (event.getHand() != EquipmentSlot.HAND) {
            // The click of the other hand: it does nothing more, and it does not open the barrel either.
            if (site.kind != Kind.FIRE) {
                event.setCancelled(true);
            }
            return;
        }
        Player player = event.getPlayer();
        boolean playing = playing(player);
        switch (site.kind) {
            case DEPOT -> {
                // Nobody opens it: it takes what is brought, and that is all it does.
                event.setCancelled(true);
                if (playing) {
                    tasks.deliver(player, site);
                }
            }
            case DIG -> {
                event.setCancelled(true);
                if (!playing) {
                    return;
                }
                if (site.emptied) {
                    hint(player, "<gray>This cache was emptied a moment ago. It is buried again shortly.");
                } else if (tasks.dug(player, site)) {
                    site.emptied = true;
                    site.refillAt = plugin.game().elapsed() + REBURY;
                } else {
                    hint(player, "<gray>There is nothing in here for you: none of your tasks is a dig at this site.");
                }
            }
            case FIRE -> {
                if (!playing || !(event.getClickedBlock().getBlockData() instanceof Campfire fire)) {
                    return;
                }
                ItemStack held = event.getItem();
                boolean lighter = held != null && (held.getType() == Material.FLINT_AND_STEEL || held.getType() == Material.FIRE_CHARGE);
                if (!lighter) {
                    if (!fire.isLit() && tasks.holds(player, site)) {
                        hint(player, "<gray>Light it with <white>flint and steel</white> or a fire charge.");
                    }
                    return;
                }
                if (fire.isLit()) {
                    // Burning already: keeping it going counts as lighting it, so nobody has to wait for it to go out.
                    event.setCancelled(true);
                    site.burnUntil = plugin.game().elapsed() + fireSeconds;
                    tasks.lit(player, site);
                    return;
                }
                Block block = event.getClickedBlock();
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (block.getBlockData() instanceof Campfire now && now.isLit() && plugin.game().isRunning()) {
                        site.burnUntil = plugin.game().elapsed() + fireSeconds;
                        tasks.lit(player, site);
                    }
                });
            }
            default -> {
            }
        }
    }

    // ------------------------------------------------------------------ protection

    private Site covering(Block block) {
        for (Zone zone : zones) {
            if (zone.world != block.getWorld()) {
                continue;
            }
            for (Site site : zone.sites) {
                if (site.covers(block)) {
                    return site;
                }
            }
        }
        return null;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Pos pos = Pos.of(event.getBlock());
        Site site = owned.get(pos);
        if (site == null) {
            return;
        }
        if (site.fill.contains(pos)) {
            // The ground over a cache is there to be dug out. It gives nothing, and it comes back.
            event.setDropItems(false);
            event.setExpToDrop(0);
            if (!site.emptied) {
                site.refillAt = plugin.game().elapsed() + ABANDONED;
            }
            return;
        }
        event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        Site site = covering(event.getBlock());
        // In the hole of a dig site blocks are how a player gets out again.
        if (site == null || site.kind == Kind.DIG) {
            return;
        }
        // To the server, lighting a campfire with flint and steel is placing the lit one.
        if (site.kind == Kind.FIRE && Pos.of(event.getBlock()).equals(site.feature) && event.getBlockPlaced().getBlockData() instanceof Campfire) {
            return;
        }
        event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBucket(PlayerBucketEmptyEvent event) {
        Site site = covering(event.getBlock());
        if (site != null && site.kind != Kind.DIG) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        event.blockList().removeIf(block -> owned.containsKey(Pos.of(block)));
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        event.blockList().removeIf(block -> owned.containsKey(Pos.of(block)));
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent event) {
        if (owned.containsKey(Pos.of(event.getBlock()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onEntityChange(EntityChangeBlockEvent event) {
        // An enderman that fancies a block of the depot. A fire may still be lit by a burning arrow.
        if (owned.containsKey(Pos.of(event.getBlock())) && !(event.getBlock().getBlockData() instanceof Campfire)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        if (event.getBlocks().stream().anyMatch(block -> owned.containsKey(Pos.of(block)))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        if (event.getBlocks().stream().anyMatch(block -> owned.containsKey(Pos.of(block)))) {
            event.setCancelled(true);
        }
    }
}
