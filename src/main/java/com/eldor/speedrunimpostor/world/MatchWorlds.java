package com.eldor.speedrunimpostor.world;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.util.SafeLocations;
import com.eldor.speedrunimpostor.util.Text;
import com.eldor.speedrunimpostor.util.Teleports;
import io.papermc.paper.event.entity.EntityPortalReadyEvent;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.block.CreatureSpawner;
import org.bukkit.block.spawner.SpawnRule;
import org.bukkit.block.spawner.SpawnerEntry;
import org.bukkit.entity.EntityType;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.PortalType;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.boss.DragonBattle;
import org.bukkit.entity.Player;
import org.bukkit.entity.EnderSignal;
import org.bukkit.event.entity.EntitySpawnEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.block.Action;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPortalEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Gives every match its own freshly generated overworld, Nether and End, made from the next seed
 * in the configured list and deleted once it is no longer needed. The server's normal world is
 * left alone and serves as the lobby. With world.fresh-each-match off, matches are played in the
 * server's own world and this class only looks after respawn points.
 */
public final class MatchWorlds implements Listener {

    /** Every folder this class creates, and so every folder it is willing to delete, starts with this. */
    public static final String PREFIX = "sri_match_";
    /** Chunks around spawn generated before players are sent in (radius, so 7 x 7). */
    private static final int PRELOAD_RADIUS = 3;

    private final SpeedrunImpostorPlugin plugin;
    private final File stateFile;
    private final NamespacedKey blazeLightKey;

    private World overworld;
    private World nether;
    private World end;
    private List<InvertedWorlds.StructureFootprint> invertedBastions = List.of();
    private List<InvertedWorlds.StructureFootprint> invertedFortresses = List.of();
    private String seedText = "";
    private boolean preparing;
    private final InvertedFauna fauna;
    private InvertedWorlds.StartSearch activeSearch;
    private InvertedWorlds.FortressBorder preparedBorder;
    private static final int INVERTED_ATTEMPTS = 3;

    /** Position in the seed list for the next match. */
    private int nextIndex;
    /** A seed an admin picked for the next match only. */
    private String forcedSeed;
    /** World folders that still have to be deleted (kept across restarts). */
    private final List<String> pendingDelete = new ArrayList<>();
    private static final int MIN_BORDER_CHUNKS = 8;
    /** The match worlds have the plugin's border around their spawn right now. */
    private boolean borderOn;

    public MatchWorlds(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
        this.fauna = new InvertedFauna(plugin);
        this.blazeLightKey = new NamespacedKey(plugin, "inverted_blaze_light");
        this.stateFile = new File(plugin.getDataFolder(), "worlds.yml");
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(stateFile);
        nextIndex = Math.max(0, yaml.getInt("next-index", 0));
        forcedSeed = yaml.getString("forced-seed");
        pendingDelete.addAll(yaml.getStringList("delete"));
    }

    private void saveState() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("next-index", nextIndex);
        yaml.set("forced-seed", forcedSeed);
        yaml.set("delete", new ArrayList<>(pendingDelete));
        try {
            yaml.save(stateFile);
        } catch (IOException e) {
            plugin.getLogger().warning("Could not write " + stateFile.getName() + ": " + e.getMessage());
        }
    }

    public void startFauna() {
        if (InvertedWorlds.isInverted(overworld)) fauna.start();
    }

    public void stopFauna() { fauna.stop(); }

    // ------------------------------------------------------------------ queries

    /** True while the worlds for a match are being generated. */
    public boolean preparing() {
        return preparing;
    }

    public boolean hasWorlds() {
        return overworld != null;
    }

    /** The server's own world: the lobby when matches get their own worlds. */
    public World lobby() {
        return Bukkit.getWorlds().get(0);
    }

    /** Where the match is played. */
    public World overworld() {
        return overworld != null ? overworld : lobby();
    }

    public boolean isMatchWorld(World world) {
        return world != null && (world == overworld || world == nether || world == end);
    }

    /** The seed of the current match world, or "" when the match uses the server's own world. */
    public String currentSeed() {
        return overworld != null ? seedText : "";
    }

    /** A safe place on the ground at the match's world spawn, never on the meeting platform. */
    public Location spawnPoint() {
        return spawnPoint(overworld());
    }

    public Location spawnPoint(World world) {
        Location spawn = world.getSpawnLocation();
        int ceiling = plugin.meetings().roomFloor(world);
        // The lobby's spawn is where the owner set it, which may well be indoors: the spot
        // itself, or the nearest place to stand around it, and not the roof over it.
        // An inverted starter spawn has also been checked for structure clearance
        // and a walkable route to wood; prefer that exact verified ground.
        if ((world == lobby() || (InvertedWorlds.isInverted(world)
                && world.getEnvironment() == World.Environment.NORMAL))
                && spawn.getBlockY() < ceiling - 2) {
            Location near = SafeLocations.canStand(spawn.getBlock())
                    ? spawn.getBlock().getLocation().add(0.5, 0, 0.5)
                    : SafeLocations.findNear(spawn, 3, 3);
            if (near != null) {
                near.setYaw(spawn.getYaw());
                near.setPitch(spawn.getPitch());
                return near;
            }
        }
        // Nearest column first, always in the same order, so the start point, the emergency
        // button and respawns all agree on one spot.
        for (int ring = 0; ring <= 8; ring++) {
            for (int dx = -ring; dx <= ring; dx++) {
                for (int dz = -ring; dz <= ring; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != ring) {
                        continue;
                    }
                    Location ground = SafeLocations.surface(world, spawn.getBlockX() + dx, spawn.getBlockZ() + dz, ceiling - 2);
                    if (ground != null) {
                        ground.setYaw(spawn.getYaw());
                        return ground;
                    }
                }
            }
        }
        return spawn.add(0.5, 0, 0.5);
    }

    // ------------------------------------------------------------------ seeds

    /** Vanilla's rule: a number is used as it is, any other text is hashed. */
    public static long parseSeed(String text) {
        String trimmed = text.trim();
        try {
            return Long.parseLong(trimmed);
        } catch (NumberFormatException e) {
            return trimmed.hashCode();
        }
    }

    /** What the next match will use: a forced seed, the next one in the list, or "random". */
    public String upcomingSeed() {
        if (forcedSeed != null && !forcedSeed.isBlank()) {
            return forcedSeed;
        }
        List<String> seeds = plugin.settings().seeds;
        if (seeds.isEmpty() || plugin.settings().seedsRandomOrder) {
            return "random";
        }
        return seeds.get(nextIndex % seeds.size());
    }

    public void forceNext(String seed) {
        forcedSeed = seed;
        saveState();
    }

    /** Position (1-based) of the seed the next match takes from the list. */
    public int nextPosition() {
        List<String> seeds = plugin.settings().seeds;
        return seeds.isEmpty() ? 0 : nextIndex % seeds.size() + 1;
    }

    private String takeSeed() {
        List<String> seeds = plugin.settings().seeds;
        String chosen;
        if (forcedSeed != null && !forcedSeed.isBlank()) {
            chosen = forcedSeed;
            forcedSeed = null;
        } else if (seeds.isEmpty()) {
            chosen = String.valueOf(ThreadLocalRandom.current().nextLong());
        } else if (plugin.settings().seedsRandomOrder) {
            chosen = seeds.get(ThreadLocalRandom.current().nextInt(seeds.size()));
        } else {
            chosen = seeds.get(nextIndex % seeds.size());
            nextIndex = (nextIndex + 1) % seeds.size();
        }
        saveState();
        return chosen;
    }

    // ------------------------------------------------------------------ world border

    /**
     * Puts the configured border around the match spawn, in the Overworld and the Nether.
     * Returns its width in blocks, or 0 when there is none.
     */
    public int applyBorder() {
        borderOn = false;
        int chunks = plugin.settings().borderChunks;
        if (chunks <= 0 || overworld == null) {
            return 0;
        }
        // Smaller than this and the border would cut through the meeting platform above spawn.
        int size = Math.max(MIN_BORDER_CHUNKS, chunks) * 16;
        Location spawn = spawnPoint(overworld);
        double x = spawn.getX();
        double z = spawn.getZ();
        // A match that starts near a stronghold has its border round both: halfway between
        // them, and wide enough for the two with room to spare, whatever the setting says.
        if (InvertedWorlds.isInverted(overworld)) {
            return applyInvertedBorder(spawn, size);
        }
        Location hold = plugin.customGen().stronghold(overworld);
        strongholdInside = hold != null;
        if (hold != null) {
            x = (spawn.getX() + hold.getX()) / 2;
            z = (spawn.getZ() + hold.getZ()) / 2;
            int needed = (int) Math.ceil(Math.max(Math.abs(spawn.getX() - hold.getX()), Math.abs(spawn.getZ() - hold.getZ()))) + 2 * BORDER_ROOM;
            if (needed > size) {
                plugin.getLogger().info("World border: " + size + " blocks across does not hold the start and the stronghold with " + BORDER_ROOM
                        + " blocks to spare, so it is " + needed + " across for this match.");
                size = needed;
            }
            plugin.getLogger().info("World border: " + size + " blocks across around " + Math.round(x) + ", " + Math.round(z)
                    + ", with the start and the stronghold inside.");
        }
        overworld.getWorldBorder().setCenter(x, z);
        overworld.getWorldBorder().setSize(size);
        if (nether != null) {
            // The Nether's border sits over the same place, and is as wide in Nether blocks.
            nether.getWorldBorder().setCenter(x / 8.0, z / 8.0);
            nether.getWorldBorder().setSize(size);
        }
        borderOn = true;
        return size;
    }

    /** The expensive verification is done during preparation, before players or
     * match state are changed. The verified square is only applied at launch. */
    private int applyInvertedBorder(Location spawn, int requested) {
        if (preparedBorder == null || preparedBorder.size() < requested) {
            // Settings normally cannot change while generating. Retain a verified
            // border if an administrator changes the requested size unexpectedly.
            try {
                preparedBorder = calculateInvertedBorder(overworld, nether, spawn, requested,
                        invertedBastions, invertedFortresses);
            } catch (RuntimeException e) {
                plugin.getLogger().log(java.util.logging.Level.WARNING,
                        "Inverted Realms: could not recompute the initial border; retaining its verified bounds.", e);
                if (preparedBorder == null) return 0;
            }
        }
        double scale = overworld.getCoordinateScale() / nether.getCoordinateScale();
        setInvertedBorder(preparedBorder, scale);
        strongholdInside = true;
        borderOn = true;
        double size = preparedBorder.size();
        plugin.getLogger().info("Inverted Realms: adaptive borders " + (int) size
                + " / " + (int) (size * scale) + " blocks across include the complete verified bastions and fortresses, nearest ruined portal and stronghold; no fortress is cut by the border.");
        return (int) Math.ceil(size);
    }

    private InvertedWorlds.FortressBorder calculateInvertedBorder(World first, World secondWorld,
            Location spawn, int requested, List<InvertedWorlds.StructureFootprint> bastions,
            List<InvertedWorlds.StructureFootprint> fortresses) {
        // Bound the initial scan too. Native locate calls cannot be interrupted,
        // so check the deadline immediately after each returns.
        long deadline = System.nanoTime() + 3_000_000_000L;
        double scale = first.getCoordinateScale() / secondWorld.getCoordinateScale();
        double size = requested;
        Location second = new Location(secondWorld, spawn.getX() * scale, 64, spawn.getZ() * scale);
        for (List<InvertedWorlds.StructureFootprint> footprints : List.of(bastions, fortresses)) {
            for (InvertedWorlds.StructureFootprint footprint : footprints) {
                Location at = footprint.center();
                double centerRadius = Math.max(Math.abs(at.getX() - spawn.getX()), Math.abs(at.getZ() - spawn.getZ()));
                size = Math.max(size, 2 * Math.max(centerRadius + BORDER_ROOM, footprint.radiusFrom(spawn) + STRUCTURE_BORDER_ROOM));
            }
        }
        InvertedWorlds.allowNaturalEyeTargets(secondWorld);
        var target = InvertedWorlds.naturalEyeTarget(second);
        checkInitialBorderDeadline(deadline);
        var portal = InvertedWorlds.structure("ruined_portal_nether");
        var result = portal == null ? null : first.locateNearestStructure(spawn, portal, 24, false);
        checkInitialBorderDeadline(deadline);
        if (target == null || result == null) {
            throw new InvertedWorlds.SeedRejected("No nearby ruined portal or natural stronghold found; try another seed.");
        }
        var hold = InvertedWorlds.strongholdFootprint(target);
        checkInitialBorderDeadline(deadline);
        Location at = result.getLocation();
        size = Math.max(size, 2 * (Math.max(Math.abs(at.getX() - spawn.getX()),
                Math.abs(at.getZ() - spawn.getZ())) + BORDER_ROOM));
        size = Math.max(size, 2 * (hold.radiusFrom(second) + BORDER_ROOM) / scale);
        var complete = InvertedWorlds.completeFortressBorder(spawn, size, deadline);
        if (complete == null) throw new InvertedWorlds.SeedRejected(
                "Initial fortress-safe border search exhausted its time or candidate limit; try another seed.");
        return complete;
    }

    private static void checkInitialBorderDeadline(long deadline) {
        if (System.nanoTime() >= deadline) throw new InvertedWorlds.SeedRejected(
                "Initial inverted border reached its time limit; try another seed.");
    }

    private void setInvertedBorder(InvertedWorlds.FortressBorder complete, double scale) {
        var first = overworld.getWorldBorder();
        var second = nether.getWorldBorder();
        Location oldFirst = first.getCenter(), oldSecond = second.getCenter();
        double oldFirstSize = first.getSize(), oldSecondSize = second.getSize();
        try {
            first.setCenter(complete.centerX(), complete.centerZ());
            second.setCenter(complete.centerX() * scale, complete.centerZ() * scale);
            // Use the exact checked square; rounding outward could cut another fortress.
            first.setSize(complete.size());
            second.setSize(complete.size() * scale);
        } catch (RuntimeException e) {
            first.setCenter(oldFirst);
            first.setSize(oldFirstSize);
            second.setCenter(oldSecond);
            second.setSize(oldSecondSize);
            throw e;
        }
    }

    private void keepInvertedBorder(String reason) {
        plugin.getLogger().warning("Inverted Realms: " + reason + " Keeping both existing borders; a later eye throw can retry.");
    }

    /** Paper config reloads must not reintroduce border-filtered eyes. Run before
     * item use, including air interactions which Bukkit may initially mark cancelled. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void beforeInvertedEyeThrow(PlayerInteractEvent event) {
        if (event.getPlayer().getWorld() != nether || !InvertedWorlds.isInverted(overworld)
                || event.getItem() == null || event.getItem().getType() != Material.ENDER_EYE
                || (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK)) return;
        try {
            InvertedWorlds.allowNaturalEyeTargets(nether);
        } catch (RuntimeException e) {
            plugin.getLogger().log(java.util.logging.Level.WARNING, "Could not restore natural eye targeting.", e);
            if (borderOn) keepInvertedBorder("natural eye lookup could not be enabled.");
        }
    }

    /**
     * EnderEyeItem has already chosen its target before this spawn event.
     * EnderSignal#getTargetLocation is only its short flight endpoint, so
     * repeat the same vanilla tag lookup at the throw origin. The ring
     * comparison has a common Y for every candidate; eye/player Y is immaterial.
     * Never retarget the entity or disclose the stronghold location to players.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInvertedEyeSpawn(EntitySpawnEvent event) {
        if (!borderOn || event.getEntity().getWorld() != nether || !InvertedWorlds.isInverted(overworld)
                || !(event.getEntity() instanceof EnderSignal eye) || eye.getTargetLocation() == null) return;
        try {
            Location target = InvertedWorlds.naturalEyeTarget(eye.getLocation());
            if (target == null) {
                keepInvertedBorder("could not verify the eye's natural target.");
                return;
            }
            expandForStronghold(InvertedWorlds.strongholdFootprint(target));
        } catch (RuntimeException e) {
            plugin.getLogger().log(java.util.logging.Level.WARNING, "Could not expand to the natural eye target.", e);
            keepInvertedBorder("could not verify the eye's full stronghold footprint.");
        }
    }

    /** Keep all previously playable land plus the target footprint and 160
     * stronghold-realm blocks of approach room. Search a fortress-safe square
     * in compressed coordinates so a double travel through either realm works. */
    private void expandForStronghold(InvertedWorlds.StructureFootprint hold) {
        double scale = overworld.getCoordinateScale() / nether.getCoordinateScale();
        var firstBorder = overworld.getWorldBorder();
        var secondBorder = nether.getWorldBorder();
        Location center = firstBorder.getCenter();
        Location secondCenter = secondBorder.getCenter();
        double half = firstBorder.getSize() / 2, secondHalf = secondBorder.getSize() / 2;
        double left = center.getX() - half, top = center.getZ() - half;
        double right = center.getX() + half, bottom = center.getZ() + half;
        // Retain both current borders, even if they were externally enlarged.
        double minX = Math.min((hold.minX() - BORDER_ROOM) / scale, (secondCenter.getX() - secondHalf) / scale);
        double minZ = Math.min((hold.minZ() - BORDER_ROOM) / scale, (secondCenter.getZ() - secondHalf) / scale);
        double maxX = Math.max((hold.maxX() + BORDER_ROOM) / scale, (secondCenter.getX() + secondHalf) / scale);
        double maxZ = Math.max((hold.maxZ() + BORDER_ROOM) / scale, (secondCenter.getZ() + secondHalf) / scale);
        if (minX >= left && minZ >= top && maxX <= right && maxZ <= bottom
                && hold.minX() - BORDER_ROOM >= secondCenter.getX() - secondHalf
                && hold.minZ() - BORDER_ROOM >= secondCenter.getZ() - secondHalf
                && hold.maxX() + BORDER_ROOM <= secondCenter.getX() + secondHalf
                && hold.maxZ() + BORDER_ROOM <= secondCenter.getZ() + secondHalf) return;

        var required = new InvertedWorlds.FortressBorder(Math.min(left, minX), Math.min(top, minZ),
                Math.max(right, maxX), Math.max(bottom, maxZ));
        var complete = InvertedWorlds.completeFortressBorder(center, required);
        if (complete == null) {
            keepInvertedBorder("no finite fortress-safe border could include the eye target.");
            return;
        }
        setInvertedBorder(complete, scale);
        plugin.getLogger().info("Inverted Realms: expanded both borders from " + (int) (half * 2)
                + " to " + (int) complete.size() + " first-realm blocks to include a natural eye target; old land retained.");
    }

    /** What the announcement of the border ends with: what it holds, or when it goes. */
    public String borderNote() {
        if (InvertedWorlds.isInverted(overworld) && strongholdInside) {
            return " The borders include the verified structures and expand automatically if an eye points to another stronghold.";
        }
        return strongholdInside ? " The start and the stronghold are inside it."
                : " It is centred on spawn." + (plugin.settings().borderOpens ? " It goes away when the first eye of ender is crafted." : "");
    }

    public boolean borderOn() {
        return borderOn;
    }

    /** True when the border was drawn round the start and a stronghold, and so has no need to go. */
    private boolean strongholdInside;
    /** How much room the start and the stronghold each have to the border at the least, in blocks. */
    private static final int BORDER_ROOM = 160;
    private static final int STRUCTURE_BORDER_ROOM = 32;

    /** Takes the border away in both dimensions. */
    public void openBorder() {
        if (!borderOn) {
            return;
        }
        borderOn = false;
        for (World world : new World[] {overworld, nether}) {
            if (world != null) {
                world.getWorldBorder().reset();
            }
        }
    }

    /**
     * Every stronghold is far outside a small border, so the border goes when the run reaches
     * that stage: the moment the first eye of ender is crafted.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCraft(CraftItemEvent event) {
        // A border that has the stronghold inside it stays.
        if (!borderOn || strongholdInside || !plugin.settings().borderOpens || !plugin.game().isActive()
                || event.getRecipe().getResult().getType() != Material.ENDER_EYE) {
            return;
        }
        openBorder();
        plugin.game().broadcast(Text.prefixed("<yellow>An eye of ender has been made. <white>The world border is gone</white>, "
                + "so the stronghold can be reached."));
        for (Player online : plugin.game().audience()) {
            online.playSound(online.getLocation(), Sound.BLOCK_END_PORTAL_FRAME_FILL, 0.9f, 0.8f);
        }
    }

    // ------------------------------------------------------------------ creating and deleting

    /**
     * Generates the worlds for a new match, a step at a time so the server keeps answering players,
     * then runs whenReady. The worlds of the previous match are deleted afterwards.
     */
    public void prepare(CommandSender sender, Runnable whenReady) {
        if (preparing) return;
        if (plugin.getConfig().getBoolean(InvertedWorlds.OPTION, false) && !InvertedWorlds.supportedVersion()) {
            sender.sendMessage(Text.prefixed("<red>Inverted World Mode requires Minecraft 26.3. Turn it off to start a normal match."));
            return;
        }
        boolean inverted = InvertedWorlds.enabled(plugin);
        if (inverted && !InvertedWorlds.available()) {
            sender.sendMessage(Text.prefixed("<red>Inverted datapack is not loaded. Restart the server once before starting."));
            return;
        }
        preparing = true;
        plugin.game().broadcast(Text.prefixed("<yellow>Generating a new world for this match. This may take a moment..."));
        prepareAttempt(sender, whenReady, current(), inverted, takeSeed(), 1, new HashSet<>());
    }

    private void prepareAttempt(CommandSender sender, Runnable whenReady, List<World> old,
                                boolean inverted, String seed, int attempt, Set<Long> tried) {
        long numeric = parseSeed(seed);
        tried.add(numeric);
        String base = PREFIX + (inverted ? "inv_" : "") + Long.toString(System.currentTimeMillis(), 36);
        // The suffixes communicate the speedrunning role to Ninjabrain Bot.
        List<String> names = List.of(base + (inverted ? "_the_nether" : "_overworld"),
                base + (inverted ? "_overworld" : "_the_nether"), base + "_the_end");
        World[] made = new World[3];
        List<InvertedWorlds.StructureFootprint> bastions = new ArrayList<>();
        List<InvertedWorlds.StructureFootprint> fortresses = new ArrayList<>();
        InvertedWorlds.FortressBorder[] verified = new InvertedWorlds.FortressBorder[1];
        Consumer<RuntimeException> fail = error -> {
            if (activeSearch != null) {
                activeSearch.close();
                activeSearch = null;
            }
            plugin.getLogger().log(java.util.logging.Level.WARNING, "Could not create match world for seed " + seed, error);
            List<World> failed = new ArrayList<>();
            for (String name : names) {
                plugin.customGen().forget(name);
                World loaded = Bukkit.getWorld(name);
                if (loaded != null) failed.add(loaded);
            }
            // Paths were registered before prepare() could write world settings.
            // Handle both loaded worlds and folders from a failed createWorld().
            if (!failed.isEmpty()) discard(failed);
            else deletePending();
            if (inverted && error instanceof InvertedWorlds.SeedRejected && attempt < INVERTED_ATTEMPTS) {
                String next = takeSeed();
                long number = parseSeed(next);
                // Cycle/random seed lists may contain just one seed. Avoid retrying it.
                while (tried.contains(number)) {
                    number++;
                    next = Long.toString(number);
                }
                String retrySeed = next;
                sender.sendMessage(Text.prefixed("<yellow>Inverted seed " + seed + " was unsuitable. Trying "
                        + retrySeed + " (attempt " + (attempt + 1) + "/" + INVERTED_ATTEMPTS + ")."));
                Bukkit.getScheduler().runTaskLater(plugin,
                        () -> prepareAttempt(sender, whenReady, old, true, retrySeed, attempt + 1, tried), 4L);
                return;
            }
            preparing = false;
            sender.sendMessage(Text.prefixed(inverted
                    ? "<red>Inverted match could not be prepared. " + (error instanceof InvertedWorlds.SeedRejected
                        ? "Try another seed; the bounded searches were exhausted." : "See the console for the server error.")
                    : "<red>The match world could not be created; see the console. Set <white>world.fresh-each-match: false</white> to play in the server's own world."));
        };

        step(fail, () -> {
            // Register the exact server dimension folders early: even a partial
            // write or a crash during preparation will be cleaned up later.
            if (inverted) {
                for (String name : names) {
                    String path = InvertedWorlds.worldFolder(name).toString();
                    if (!pendingDelete.contains(path)) pendingDelete.add(path);
                }
                saveState();
            }
            boolean custom = plugin.customGen().begin(names);
            String notice = plugin.customGen().notice();
            if (notice != null) sender.sendMessage(Text.prefixed(notice));
            plugin.getLogger().info("Match world seed: " + seed + (seed.equals(String.valueOf(numeric)) ? "" : " (" + numeric + ")")
                    + (custom ? ", with custom generation" : ""));
            made[0] = create(names.get(0), World.Environment.NORMAL, numeric);
            Runnable remaining = () -> step(fail, () -> {
                plugin.customGen().settle(made[0]);
                made[1] = create(names.get(1), World.Environment.NETHER, numeric);
                if (inverted) InvertedWorlds.allowNaturalEyeTargets(made[1]);
                step(fail, () -> {
                    if (inverted && plugin.settings().borderChunks > 0) {
                        int size = Math.max(MIN_BORDER_CHUNKS, plugin.settings().borderChunks) * 16;
                        verified[0] = calculateInvertedBorder(made[0], made[1], spawnPoint(made[0]), size, bastions, fortresses);
                    }
                    step(fail, () -> {
                        made[2] = create(names.get(2), World.Environment.THE_END, numeric);
                        step(fail, () -> {
                            plugin.customGen().settleNether(made[0], made[1]);
                            preload(made[0]).whenComplete((ignored, error) -> Bukkit.getScheduler().runTask(plugin, () -> {
                                if (error != null) {
                                    fail.accept(new IllegalStateException("Match chunk preload failed", error));
                                    return;
                                }
                                try {
                                    plugin.customGen().finish(made[0]);
                                } catch (RuntimeException e) {
                                    if (inverted) { fail.accept(e); return; }
                                    plugin.getLogger().log(java.util.logging.Level.WARNING, "Custom world generation could not finish.", e);
                                }
                                try {
                                    plugin.customGen().openNether(made[1]);
                                } catch (RuntimeException e) {
                                    fail.accept(e);
                                    return;
                                }
                                overworld = made[0];
                                invertedBastions = List.copyOf(bastions);
                                invertedFortresses = List.copyOf(fortresses);
                                preparedBorder = verified[0];
                                nether = made[1];
                                end = made[2];
                                seedText = seed;
                                preparing = false;
                                try {
                                    whenReady.run();
                                } finally {
                                    discard(old);
                                }
                            }));
                        });
                    });
                });
            });
            if (inverted) {
                activeSearch = new InvertedWorlds.StartSearch(plugin, made[0]);
                pollStart(fail, objectives -> {
                    bastions.addAll(objectives.bastions());
                    fortresses.addAll(objectives.fortresses());
                    remaining.run();
                });
            } else remaining.run();
        });
    }

    private void pollStart(Consumer<RuntimeException> fail, Consumer<InvertedWorlds.Objectives> ready) {
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            try {
                var result = activeSearch.poll();
                if (result == null) {
                    pollStart(fail, ready);
                } else {
                    activeSearch.close();
                    activeSearch = null;
                    ready.accept(result);
                }
            } catch (RuntimeException e) {
                fail.accept(e);
            }
        }, 1L);
    }

    /** Each world creation and the initial border check get their own tick. */
    private void step(Consumer<RuntimeException> onFailure, Runnable action) {
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            try {
                action.run();
            } catch (RuntimeException e) {
                onFailure.accept(e);
            }
        }, 4L);
    }

    private World create(String name, World.Environment environment, long seed) {
        if (InvertedWorlds.isInvertedName(name)) InvertedWorlds.prepare(name, seed);
        World world = new WorldCreator(name).environment(environment).seed(seed).createWorld();
        if (world == null) {
            throw new IllegalStateException("the server refused to create world " + name);
        }
        // Not the lobby's as it is now: the lobby may be kept on peaceful.
        world.setDifficulty(plugin.lobbyRules().matchDifficulty());
        return world;
    }

    private CompletableFuture<Void> preload(World world) {
        Location spawn = world.getSpawnLocation();
        int cx = spawn.getBlockX() >> 4;
        int cz = spawn.getBlockZ() >> 4;
        List<CompletableFuture<?>> loading = new ArrayList<>();
        for (int dx = -PRELOAD_RADIUS; dx <= PRELOAD_RADIUS; dx++) {
            for (int dz = -PRELOAD_RADIUS; dz <= PRELOAD_RADIUS; dz++) {
                loading.add(world.getChunkAtAsync(cx + dx, cz + dz));
            }
        }
        // The structure the match starts next to, so that it stands complete when the players arrive.
        for (int[] at : plugin.customGen().chunksToLoad(world)) {
            loading.add(world.getChunkAtAsync(at[0], at[1]));
        }
        return CompletableFuture.allOf(loading.toArray(new CompletableFuture[0]));
    }

    private List<World> current() {
        List<World> worlds = new ArrayList<>();
        for (World world : new World[] {overworld, nether, end}) {
            if (world != null) {
                worlds.add(world);
            }
        }
        return worlds;
    }

    /** Sends everyone in the match worlds to the lobby and deletes the worlds. */
    public void discardCurrent() {
        List<World> worlds = current();
        overworld = null;
        invertedBastions = List.of();
        invertedFortresses = List.of();
        preparedBorder = null;
        stopFauna();
        nether = null;
        end = null;
        borderOn = false;
        discard(worlds);
    }

    private void discard(List<World> worlds) {
        for (World world : worlds) {
            // Spectators left in an old match world follow the match into the new one.
            World target = overworld != null && !worlds.contains(overworld) ? overworld : lobby();
            // The dragon's boss bar is what makes a client draw the End's fog. The End takes it
            // off a player who has left, a moment later: but this End is unloaded before it
            // gets to, and the players would keep the bar and the fog until they log in again.
            DragonBattle battle = world.getEnvironment() == World.Environment.THE_END ? world.getEnderDragonBattle() : null;
            for (Player player : new ArrayList<>(world.getPlayers())) {
                if (battle != null) {
                    battle.getBossBar().removePlayer(player);
                }
                if (player.isDead()) {
                    player.spigot().respawn();
                }
                player.setFallDistance(0f);
                Teleports.go(plugin, player, spawnPoint(target));
                player.setFallDistance(0f);
            }
            Path folder = world.getWorldPath().toAbsolutePath();
            if (!pendingDelete.contains(folder.toString())) pendingDelete.add(folder.toString());
            if (!Bukkit.unloadWorld(world, false)) {
                plugin.getLogger().warning("Could not unload " + world.getName() + "; its folder is removed at the next restart.");
            }
            plugin.customGen().forget(world.getName());
        }
        saveState();
        deletePending();
    }

    /** Called on startup: removes match worlds left behind by a restart or crash. */
    public void cleanup() {
        deletePending();
    }

    /** Called on shutdown: the worlds are still loaded, so their folders go at the next start. */
    public void markForDeletion() {
        stopFauna();
        if (activeSearch != null) {
            activeSearch.close();
            activeSearch = null;
        }
        for (World world : current()) {
            String path = world.getWorldPath().toAbsolutePath().toString();
            if (!pendingDelete.contains(path)) pendingDelete.add(path);
        }
        saveState();
    }

    private void deletePending() {
        List<String> folders = new ArrayList<>(pendingDelete);
        if (folders.isEmpty()) {
            return;
        }
        List<String> loaded = new ArrayList<>();
        for (World world : Bukkit.getWorlds()) {
            loaded.add(world.getWorldPath().toAbsolutePath().toString());
        }
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            List<String> done = new ArrayList<>();
            for (String folder : folders) {
                if (loaded.contains(folder)) {
                    continue;
                }
                Path path = Path.of(folder);
                // Never delete anything this plugin did not create.
                if (!path.getFileName().toString().toLowerCase(Locale.ROOT).startsWith(PREFIX)) {
                    done.add(folder);
                    continue;
                }
                try {
                    deleteTree(path);
                    done.add(folder);
                } catch (IOException e) {
                    plugin.getLogger().warning("Could not delete old match world " + path.getFileName() + " yet: " + e.getMessage());
                }
            }
            Bukkit.getScheduler().runTask(plugin, () -> {
                pendingDelete.removeAll(done);
                saveState();
            });
        });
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

    /**
     * Expose the Nether-themed realm to full daylight without disabling blaze
     * spawners. Vanilla's spawner-specific custom rules are checked before
     * SpawnerSpawnEvent, unlike trying to uncancel an event which never fires
     * in a bright spot. Preserve the native spawner delay, capacity, activation,
     * collision, difficulty and sabotage handling. Other mobs/worlds unchanged.
     */
    @EventHandler
    public void onInvertedChunkLoad(ChunkLoadEvent event) {
        World world = event.getWorld();
        if (!InvertedWorlds.isInverted(world) || world.getEnvironment() != World.Environment.NORMAL) return;
        for (var state : event.getChunk().getTileEntities(block -> block.getType() == Material.SPAWNER, true)) {
            if (!(state instanceof CreatureSpawner spawner)
                    || spawner.getSpawnedType() != EntityType.BLAZE
                    || spawner.getPersistentDataContainer().has(blazeLightKey, PersistentDataType.BYTE)) continue;
            var snapshot = spawner.getSpawnedEntity();
            if (snapshot == null) continue;
            SpawnRule daylight = new SpawnRule(0, 15, 0, 15);
            List<SpawnerEntry> potentials = new ArrayList<>(spawner.getPotentialSpawns());
            SpawnerEntry current = new SpawnerEntry(snapshot, 1, daylight);
            boolean blazePotential = false;
            for (SpawnerEntry entry : potentials) {
                if (entry.getSnapshot().getEntityType() != EntityType.BLAZE) continue;
                blazePotential = true;
                entry.setSpawnRule(daylight);
                if (entry.getSnapshot().getAsString().equals(snapshot.getAsString())) {
                    current.setEquipment(entry.getEquipment());
                }
            }
            // The default vanilla spawner may have no explicit weighted list.
            // Keep the light override when its internal delay chooses again.
            if (!blazePotential && potentials.isEmpty()) potentials.add(current);
            spawner.setPotentialSpawns(potentials);
            spawner.setSpawnedEntity(current);
            spawner.getPersistentDataContainer().set(blazeLightKey, PersistentDataType.BYTE, (byte) 1);
            spawner.update(false, false);
        }
    }

    // ------------------------------------------------------------------ portals

    /**
     * A Nether portal in a match world would lead to the server's own Nether or overworld. This
     * names the match's dimension as the target before the game works out where to come out, so
     * the usual 8:1 coordinates and portal search apply.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPortalReady(EntityPortalReadyEvent event) {
        World from = event.getEntity().getWorld();
        if (overworld == null || event.getPortalType() != PortalType.NETHER) {
            return;
        }
        if (from == overworld) {
            event.setTargetWorld(nether);
        } else if (from == nether) {
            event.setTargetWorld(overworld);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerPortal(PlayerPortalEvent event) {
        Location to = redirect(event.getFrom(), event.getTo());
        if (to != null) {
            event.setTo(to);
        }
        if (event.getCause() == PlayerTeleportEvent.TeleportCause.NETHER_PORTAL) {
            event.setSearchRadius(invertedPortalSearch(event.getFrom(), event.getTo(), event.getSearchRadius()));
            // In inverted mode NORMAL is the Nether-themed realm. The old surface
            // and den relocation rules could move a return portal away from its
            // original frame, or move a deliberate blind off its scaled target.
            // Let vanilla find/create the portal using the true 8:1 coordinates.
            if (InvertedWorlds.isInverted(overworld) && isMatchWorld(event.getFrom().getWorld())
                    && event.getTo() != null && isMatchWorld(event.getTo().getWorld())) {
                return;
            }
        }
        awayFromDens(event);
        aimAtSurface(event);
    }

    /**
     * A portal the game would build on or next to a bounty den would put everyone coming through,
     * and everyone respawning at a checkpoint there, in the way of its mob. Unless a portal of the
     * match already stands where the game will look (then that one is used, as always), it is
     * aimed away from the den.
     */
    private void awayFromDens(PlayerPortalEvent event) {
        Location to = event.getTo();
        if (!plugin.game().isActive() || event.getCause() != PlayerTeleportEvent.TeleportCause.NETHER_PORTAL
                || to == null || to.getWorld() == null || (hasWorlds() && !isMatchWorld(to.getWorld()))) {
            return;
        }
        com.eldor.speedrunimpostor.game.Sites sites = plugin.tasks().sites();
        if (sites.portalNear(to, event.getSearchRadius())) {
            return;
        }
        Location away = sites.awayFromDens(to);
        if (away.getX() != to.getX() || away.getZ() != to.getZ()) {
            plugin.getLogger().info("A portal into " + to.getWorld().getName() + " would have come out near a bounty den at "
                    + to.getBlockX() + ", " + to.getBlockZ() + "; it is aimed at " + away.getBlockX() + ", " + away.getBlockZ() + " instead.");
            event.setTo(away);
        }
    }

    /**
     * Leaving the Nether where no portal stands yet, the game builds one at the free spot nearest
     * to the height the player left at, and that is usually a cave. Here the spot is chosen for
     * it: in the stronghold when that is within reach, otherwise on the surface. A portal already
     * within reach is still the one they come out of, whatever its height.
     */
    private void aimAtSurface(PlayerPortalEvent event) {
        Location to = event.getTo();
        if (!plugin.settings().surfacePortals || !plugin.game().isActive()
                || event.getCause() != PlayerTeleportEvent.TeleportCause.NETHER_PORTAL
                || to == null || to.getWorld() == null || event.getFrom().getWorld() == null
                || event.getFrom().getWorld().getEnvironment() != World.Environment.NETHER
                || to.getWorld().getEnvironment() != World.Environment.NORMAL) {
            return;
        }
        com.eldor.speedrunimpostor.game.Sites sites = plugin.tasks().sites();
        event.setTo(PortalSites.choose(to.getWorld(), to, PortalSites.axisOf(event.getFrom()), event.getCreationRadius(),
                (x, z) -> sites.keepsClear(to.getWorld(), x, z)));
        // Only in that column: with a radius, the game would take a nearer cave again.
        event.setCreationRadius(0);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityPortal(EntityPortalEvent event) {
        Location to = redirect(event.getFrom(), event.getTo());
        if (to != null) {
            event.setTo(to);
        }
        if (event.getPortalType() == PortalType.NETHER) {
            event.setSearchRadius(invertedPortalSearch(event.getFrom(), event.getTo(), event.getSearchRadius()));
        }
    }

    /**
     * Both worlds keep their original Bukkit environments, but Paper only divides its
     * configured portal search radius for a target with the NETHER environment.
     * The inverted Nether-themed first realm is NORMAL with scale 8, so reproduce
     * the Nether-sized search on the way back, honoring Paper's scaling setting.
     */
    private int invertedPortalSearch(Location from, Location to, int radius) {
        if (to == null || from.getWorld() != nether || to.getWorld() != overworld
                || !InvertedWorlds.isInverted(overworld)) {
            return radius;
        }
        return InvertedWorlds.portalSearchRadius(from.getWorld(), to.getWorld(), radius);
    }

    /** End portals, and anything else still aimed at the server's own worlds, go to the match's. */
    private Location redirect(Location from, Location to) {
        if (overworld == null || to == null || to.getWorld() == null
                || !isMatchWorld(from.getWorld()) || isMatchWorld(to.getWorld())) {
            return null;
        }
        switch (to.getWorld().getEnvironment()) {
            case NETHER -> {
                Location out = to.clone();
                out.setWorld(nether);
                return out;
            }
            case THE_END -> {
                buildEndPlatform();
                Location out = to.clone();
                out.setWorld(end);
                return out;
            }
            default -> {
                if (from.getWorld() == end) {
                    return spawnPoint(overworld);
                }
                Location out = to.clone();
                out.setWorld(overworld);
                return out;
            }
        }
    }

    /** The obsidian platform players arrive on, as the game builds it in its own End. */
    private void buildEndPlatform() {
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                end.getBlockAt(100 + dx, 48, dz).setType(Material.OBSIDIAN, false);
                for (int y = 49; y <= 51; y++) {
                    end.getBlockAt(100 + dx, y, dz).setType(Material.AIR, false);
                }
            }
        }
    }

    // ------------------------------------------------------------------ respawning

    @EventHandler(priority = EventPriority.HIGH)
    public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        Location chosen = event.getRespawnLocation();
        if (overworld != null) {
            boolean inMatch = isMatchWorld(player.getWorld())
                    || (plugin.game().isActive() && plugin.game().get(player) != null);
            // No bed in this match's world: the game would send them to the lobby world's spawn.
            if (inMatch && !isMatchWorld(chosen.getWorld())) {
                event.setRespawnLocation(spawnPoint(overworld));
                return;
            }
        }
        // The meeting platform floats above world spawn and counts as the highest block there.
        if (plugin.meetings().onRoom(chosen) && !plugin.meetings().active()) {
            event.setRespawnLocation(spawnPoint(chosen.getWorld()));
        }
    }
}
