package com.eldor.speedrunimpostor.world;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.util.SafeLocations;
import com.eldor.speedrunimpostor.util.Text;
import com.eldor.speedrunimpostor.util.Teleports;
import io.papermc.paper.event.entity.EntityPortalReadyEvent;
import org.bukkit.Bukkit;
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

    private World overworld;
    private World nether;
    private World end;
    private String seedText = "";
    private boolean preparing;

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
        if (world == lobby() && spawn.getBlockY() < ceiling - 2) {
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

    /** What the announcement of the border ends with: what it holds, or when it goes. */
    public String borderNote() {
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
        for (Player online : Bukkit.getOnlinePlayers()) {
            online.playSound(online.getLocation(), Sound.BLOCK_END_PORTAL_FRAME_FILL, 0.9f, 0.8f);
        }
    }

    // ------------------------------------------------------------------ creating and deleting

    /**
     * Generates the worlds for a new match, a step at a time so the server keeps answering players,
     * then runs whenReady. The worlds of the previous match are deleted afterwards.
     */
    public void prepare(CommandSender sender, Runnable whenReady) {
        if (preparing) {
            return;
        }
        preparing = true;
        List<World> old = current();
        String seed = takeSeed();
        long numeric = parseSeed(seed);
        String base = PREFIX + Long.toString(System.currentTimeMillis(), 36);
        plugin.game().broadcast(Text.prefixed("<yellow>Generating a new world for this match. This takes a few seconds..."));
        // Before the worlds exist: the chunks around their spawn are generated while they are made.
        List<String> names = List.of(base + "_overworld", base + "_the_nether", base + "_the_end");
        boolean custom = plugin.customGen().begin(names);
        String notice = plugin.customGen().notice();
        if (notice != null) {
            sender.sendMessage(Text.prefixed(notice));
        }
        plugin.getLogger().info("Match world seed: " + seed + (seed.equals(String.valueOf(numeric)) ? "" : " (" + numeric + ")")
                + (custom ? ", with custom generation" : ""));

        World[] made = new World[3];
        Runnable fail = () -> {
            preparing = false;
            names.forEach(plugin.customGen()::forget);
            for (World world : made) {
                if (world != null) {
                    discard(List.of(world));
                }
            }
            sender.sendMessage(Text.prefixed("<red>The match world could not be created; see the console. "
                    + "Set <white>world.fresh-each-match: false</white> to play in the server's own world."));
        };
        // The endings matter. F3+C copies "/execute in minecraft:<world name> run tp ...", and
        // Ninjabrain Bot tells the dimension from how that name ends: "overworld", "the_nether"
        // or "the_end". With any other ending it ignores the throw.
        step(fail, () -> {
            made[0] = create(base + "_overworld", World.Environment.NORMAL, numeric);
            step(fail, () -> {
                // The start first: where the players come out in the Nether follows from it,
                // and the Nether is made knowing that. It moves the spawn too.
                plugin.customGen().settle(made[0]);
                made[1] = create(base + "_the_nether", World.Environment.NETHER, numeric);
                step(fail, () -> {
                    made[2] = create(base + "_the_end", World.Environment.THE_END, numeric);
                    step(fail, () -> {
                        plugin.customGen().settleNether(made[0], made[1]);
                        preload(made[0]).whenComplete((ignored, error) -> Bukkit.getScheduler().runTask(plugin, () -> {
                            try {
                                plugin.customGen().finish(made[0]);
                            } catch (RuntimeException e) {
                                plugin.getLogger().log(java.util.logging.Level.WARNING, "Custom world generation: the lava pool or the trees could not be made.", e);
                            }
                            plugin.customGen().openNether(made[1]);
                            overworld = made[0];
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
    }

    /** Runs the next step a few ticks later, so keep-alives and chat get through in between. */
    private void step(Runnable onFailure, Runnable action) {
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            try {
                action.run();
            } catch (RuntimeException e) {
                plugin.getLogger().severe("Could not create the match world: " + e);
                onFailure.run();
            }
        }, 4L);
    }

    private World create(String name, World.Environment environment, long seed) {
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
            pendingDelete.add(folder.toString());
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
        for (World world : current()) {
            pendingDelete.add(world.getWorldPath().toAbsolutePath().toString());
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
