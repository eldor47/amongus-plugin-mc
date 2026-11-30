package com.eldor.speedrunimpostor.world;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import com.eldor.speedrunimpostor.util.SafeLocations;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.StringJoiner;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Parkour courses in the lobby, timed. A course is a name, the pressure plates that start its
 * clock, the ones that stop it, and optionally a board in the air that shows its three best
 * times. An admin makes one in the game, standing on each plate in turn
 * ({@code /impostor course <name> start|end|board}); nothing is written in the config.
 *
 * <p>A course can have checkpoints: spots, not plates, that a runner has to reach, every one of
 * them and in any order, for the time at the end plate to count. A runner carries an item while
 * the clock runs that takes them back to the last checkpoint they reached (or to the start
 * plate), and {@code /checkpoint} does the same; the clock keeps running.
 *
 * <p>A player keeps the course whose start plate they last stepped on, and its starting point
 * (two blocks behind that plate, or the spot an admin set), until they step on another course's
 * start plate: sneaking with the item, or using it after the run, starts them over from there. A
 * runner who falls off the course and is teleported up by the lobby's datapack, a command block
 * or the plugin's void rescue lands on their last checkpoint instead.
 *
 * <p>The courses and every player's best time on each are kept in
 * {@code plugins/SpeedrunImpostor/courses.yml}. Only players who are in the lobby and not in a
 * match can run one.
 */
public final class LobbyCourses implements Listener {

    /** How many times a board shows. */
    private static final int ON_BOARD = 3;
    /** A run that takes longer than this is forgotten. */
    private static final long LONGEST_MS = 30 * 60 * 1000L;
    /** How close to a checkpoint a runner has to come, sideways, in blocks. */
    private static final double REACH = 1.0;
    /** The longest name a course can be given to show. */
    private static final int LONGEST_TITLE = 32;
    /** The hotbar slot the item that takes a runner back goes in, when it is free. */
    private static final int BACK_SLOT = 8;

    private record Best(String name, long ms) {
    }

    private static final class Course {
        String name;
        /** The name it shows, when it was given one that is more than its id with spaces. */
        String title;
        final Set<String> starts = new LinkedHashSet<>();
        final Set<String> ends = new LinkedHashSet<>();
        /** Where a runner has to come by, in the order they were set; the number of one is its place here plus one. */
        final List<Location> checkpoints = new ArrayList<>();
        /** Where starting over puts a player, when an admin set it; otherwise two blocks behind the start plate. */
        Location spawn;
        final Map<UUID, Best> times = new HashMap<>();
        Location board;
        TextDisplay shown;

        Course(String name) {
            this.name = name;
        }

        String title() {
            return title != null ? title : titleOf(name);
        }

        /** Best first. */
        List<Best> ranked() {
            List<Best> all = new ArrayList<>(times.values());
            all.sort(Comparator.comparingLong(Best::ms).thenComparing(Best::name));
            return all;
        }
    }

    /** The course a player last stepped on a start plate of, and where starting over puts them. */
    private record Home(Course course, Location start) {
    }

    private static String titleOf(String name) {
        String text = name.replace('_', ' ').replace('-', ' ');
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    private static final class Run {
        final Course course;
        final long startedAt;
        /** The checkpoints reached so far. */
        final Set<Location> reached = new HashSet<>();
        /** Where going back takes them: the last checkpoint reached, or the start plate. */
        Location back;

        Run(Course course, long startedAt, Location back) {
            this.course = course;
            this.startedAt = startedAt;
            this.back = back;
        }

        List<Integer> missing() {
            List<Integer> out = new ArrayList<>();
            for (int i = 0; i < course.checkpoints.size(); i++) {
                if (!reached.contains(course.checkpoints.get(i))) {
                    out.add(i + 1);
                }
            }
            return out;
        }
    }

    private final SpeedrunImpostorPlugin plugin;
    private final File file;
    private final Map<String, Course> courses = new TreeMap<>();
    private final Map<UUID, Run> runs = new HashMap<>();
    private final Map<UUID, Home> homes = new HashMap<>();
    private final Map<String, Course> startAt = new HashMap<>();
    private final Map<String, Course> endAt = new HashMap<>();
    /** Players standing on a start plate, so that the sound of it is played once. */
    private final Set<UUID> onStart = new HashSet<>();
    /** Players on an end plate who were told what they missed, so that it is said once. */
    private final Set<UUID> toldMissing = new HashSet<>();
    /** Right-click fires once per hand: the tick of each player's last use of the item. */
    private final Map<UUID, Integer> lastBack = new HashMap<>();
    private final NamespacedKey backKey;

    public LobbyCourses(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "courses.yml");
        this.backKey = new NamespacedKey(plugin, "course-back");
        read();
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 1L);
        Bukkit.getScheduler().runTask(plugin, () -> courses.values().forEach(this::show));
    }

    private World lobby() {
        return plugin.worlds().lobby();
    }

    // ------------------------------------------------------------------ the file

    private void read() {
        courses.clear();
        if (!file.isFile()) {
            return;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection all = yaml.getConfigurationSection("courses");
        if (all == null) {
            return;
        }
        for (String name : all.getKeys(false)) {
            ConfigurationSection c = all.getConfigurationSection(name);
            if (c == null) {
                continue;
            }
            Course course = new Course(name);
            String title = c.getString("title");
            course.title = title == null || title.isBlank() ? null : title.replaceAll("[<>]", "");
            course.starts.addAll(c.getStringList("start"));
            course.ends.addAll(c.getStringList("end"));
            for (Object spot : c.getList("checkpoints", List.of())) {
                Location at = spot instanceof List<?> xyz ? spot(xyz) : null;
                if (at != null) {
                    course.checkpoints.add(at);
                }
            }
            course.spawn = spot(c.getList("spawn", List.of()));
            List<Double> at = c.getDoubleList("board");
            if (at.size() == 3) {
                course.board = new Location(lobby(), at.get(0), at.get(1), at.get(2));
            }
            ConfigurationSection times = c.getConfigurationSection("times");
            if (times != null) {
                for (String id : times.getKeys(false)) {
                    try {
                        course.times.put(UUID.fromString(id), new Best(times.getString(id + ".name", "?"), times.getLong(id + ".ms")));
                    } catch (IllegalArgumentException e) {
                        // Not a player's id: somebody edited the file by hand.
                    }
                }
            }
            courses.put(name, course);
        }
        index();
    }

    /** A spot from the file: x, y, z and the way to face. */
    private Location spot(List<?> xyz) {
        if (xyz.size() < 3 || !xyz.stream().allMatch(n -> n instanceof Number)) {
            return null;
        }
        Location at = new Location(lobby(), ((Number) xyz.get(0)).doubleValue(), ((Number) xyz.get(1)).doubleValue(), ((Number) xyz.get(2)).doubleValue());
        at.setYaw(xyz.size() > 3 ? ((Number) xyz.get(3)).floatValue() : 0f);
        return at;
    }

    private static List<Double> spot(Location at) {
        return List.of(round(at.getX()), round(at.getY()), round(at.getZ()), round(at.getYaw()));
    }

    private void write() {
        index();
        YamlConfiguration yaml = new YamlConfiguration();
        for (Course course : courses.values()) {
            String at = "courses." + course.name;
            if (course.title != null) {
                yaml.set(at + ".title", course.title);
            }
            yaml.set(at + ".start", new ArrayList<>(course.starts));
            yaml.set(at + ".end", new ArrayList<>(course.ends));
            if (!course.checkpoints.isEmpty()) {
                List<List<Double>> spots = new ArrayList<>();
                for (Location spot : course.checkpoints) {
                    spots.add(spot(spot));
                }
                yaml.set(at + ".checkpoints", spots);
            }
            if (course.spawn != null) {
                yaml.set(at + ".spawn", spot(course.spawn));
            }
            if (course.board != null) {
                yaml.set(at + ".board", List.of(course.board.getX(), course.board.getY(), course.board.getZ()));
            }
            for (Map.Entry<UUID, Best> time : course.times.entrySet()) {
                yaml.set(at + ".times." + time.getKey() + ".name", time.getValue().name());
                yaml.set(at + ".times." + time.getKey() + ".ms", time.getValue().ms());
            }
        }
        try {
            yaml.save(file);
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "Could not write courses.yml: the courses and their times are not saved.", e);
        }
    }

    private static double round(double value) {
        return Math.round(value * 100) / 100.0;
    }

    // ------------------------------------------------------------------ running one

    private static String key(Block block) {
        return block.getX() + "," + block.getY() + "," + block.getZ();
    }

    /** Minutes, seconds and hundredths: 1:07.42. */
    private static String clock(long ms) {
        long hundredths = ms / 10;
        return hundredths / 6000 + ":" + String.format(Locale.ROOT, "%02d.%02d", hundredths / 100 % 60, hundredths % 100);
    }

    /**
     * Where each player in the lobby stands, every tick. Not the game's own "a plate was stepped
     * on": that is only said when a plate goes down, so a second player on a plate somebody is
     * already standing on would never be seen, and somebody resting on the end plate would
     * stop everyone else's run from ending.
     */
    private void watch() {
        World lobby = lobby();
        for (Player player : lobby.getPlayers()) {
            if (!plugin.lobbyRules().inLobby(player) || player.isDead()) {
                continue;
            }
            Location feet = player.getLocation();
            // On the plate, not in a jump over it.
            String at = feet.getY() - feet.getBlockY() > 0.3 ? null : feet.getBlockX() + "," + feet.getBlockY() + "," + feet.getBlockZ();
            Course start = at == null ? null : startAt.get(at);
            Course end = at == null ? null : endAt.get(at);
            UUID id = player.getUniqueId();
            if (start != null) {
                Home home = homes.get(id);
                if (onStart.add(id) || home == null || home.course() != start) {
                    // A new starting point: this plate's, until they step on another course's.
                    home = new Home(start, startPoint(start, feet.getBlock(), feet.getYaw()));
                    homes.put(id, home);
                    player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.6f, 1.6f);
                    giveBack(player);
                }
                // The clock is set again for as long as they stand there: it runs from the step off the plate.
                runs.put(id, new Run(start, System.nanoTime(), home.start()));
                toldMissing.remove(id);
                continue;
            }
            onStart.remove(id);
            Run run = runs.get(id);
            if (run == null) {
                continue;
            }
            if (feet.getY() < lobby.getMinHeight()) {
                // Into the void, with nothing on the map to catch them.
                back(player, false);
                continue;
            }
            for (Location spot : run.course.checkpoints) {
                if (!run.reached.contains(spot) && near(feet, spot)) {
                    run.reached.add(spot);
                    run.back = spot;
                    player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.4f);
                }
            }
            if (end == null || run.course != end) {
                toldMissing.remove(id);
                continue;
            }
            List<Integer> missing = run.missing();
            if (missing.isEmpty()) {
                stop(id);
                finished(player, end, (System.nanoTime() - run.startedAt) / 1_000_000L);
            } else if (toldMissing.add(id)) {
                // The run goes on: they can still fetch what they missed and come back.
                StringJoiner which = new StringJoiner(", ");
                missing.forEach(n -> which.add(String.valueOf(n)));
                player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.8f, 0.8f);
                player.sendMessage(Text.prefixed("<red>No time yet: you missed checkpoint" + (missing.size() > 1 ? "s" : "") + " <which> of <course>.</red>"
                        + " <gray>Reach " + (missing.size() > 1 ? "them" : "it") + " and come back to the end; the clock is still running.",
                        "which", which.toString(), "course", end.title()));
            }
        }
    }

    /** True when feet are at the checkpoint: within a block of it sideways, and about level with it. */
    private static boolean near(Location feet, Location spot) {
        double dx = feet.getX() - spot.getX();
        double dz = feet.getZ() - spot.getZ();
        double dy = feet.getY() - spot.getY();
        return dx * dx + dz * dz <= REACH * REACH && dy > -1.0 && dy < 1.6;
    }

    /** Ends a run, finished or not. The item stays: it starts them over. */
    private void stop(UUID id) {
        runs.remove(id);
        toldMissing.remove(id);
    }

    /** Ends the run and forgets the starting point: the item goes. */
    private void forget(Player player, UUID id) {
        stop(id);
        homes.remove(id);
        if (player != null) {
            takeBack(player);
        }
    }

    /**
     * Where starting over puts a player: the spot an admin set, or two blocks behind the start
     * plate, away from the first checkpoint (or the end when there is none), facing the course.
     */
    private Location startPoint(Course course, Block plate, float yaw) {
        if (course.spawn != null) {
            Location at = course.spawn.clone();
            at.setWorld(lobby());
            return at;
        }
        Location center = plate.getLocation().add(0.5, 0, 0.5);
        Location toward = course.checkpoints.isEmpty() ? null : course.checkpoints.get(0);
        if (toward == null) {
            for (String end : course.ends) {
                Location at = plateAt(end);
                if (at != null && (toward == null || at.distanceSquared(center) < toward.distanceSquared(center))) {
                    toward = at;
                }
            }
        }
        Vector ahead = toward == null ? null : toward.toVector().subtract(center.toVector()).setY(0);
        if (ahead == null || ahead.lengthSquared() < 0.25) {
            Location facing = center.clone();
            facing.setYaw(yaw);
            facing.setPitch(0);
            ahead = facing.getDirection().setY(0);
        }
        ahead.normalize();
        Location looking = center.clone().setDirection(ahead);
        for (double behind : new double[] {2, 1.5, 1}) {
            Block feet = center.clone().subtract(ahead.clone().multiply(behind)).getBlock();
            for (Block at : new Block[] {feet, feet.getRelative(0, 1, 0), feet.getRelative(0, -1, 0)}) {
                if (SafeLocations.canStand(at) && !startAt.containsKey(key(at)) && !endAt.containsKey(key(at))) {
                    Location out = at.getLocation().add(0.5, 0, 0.5);
                    out.setYaw(looking.getYaw());
                    return out;
                }
            }
        }
        // Nowhere to stand behind it: the plate itself.
        center.setYaw(looking.getYaw());
        return center;
    }

    private Location plateAt(String key) {
        String[] xyz = key.split(",");
        try {
            return new Location(lobby(), Integer.parseInt(xyz[0]) + 0.5, Integer.parseInt(xyz[1]), Integer.parseInt(xyz[2]) + 0.5);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The lowest of a course's plates, checkpoints and starting point: below it, a runner has fallen off. */
    private double lowest(Course course) {
        double low = Double.MAX_VALUE;
        for (Set<String> plates : List.of(course.starts, course.ends)) {
            for (String plate : plates) {
                Location at = plateAt(plate);
                if (at != null) {
                    low = Math.min(low, at.getY());
                }
            }
        }
        for (Location spot : course.checkpoints) {
            low = Math.min(low, spot.getY());
        }
        if (course.spawn != null) {
            low = Math.min(low, course.spawn.getY());
        }
        return low;
    }

    /** True when this runner has fallen off their course, and the place they fell from is below all of it. */
    private boolean fellOff(Player player, Location from) {
        Run run = runs.get(player.getUniqueId());
        return run != null && from.getWorld() == lobby() && player.getFallDistance() >= 3 && from.getY() < lowest(run.course) - 1;
    }

    /**
     * A runner who fell off is taken to their last checkpoint by the plugin's void rescue instead
     * of to the lobby's spawn. True when that was done.
     */
    public boolean caught(Player player) {
        if (!fellOff(player, player.getLocation())) {
            return false;
        }
        back(player, false);
        return true;
    }

    /**
     * The lobby's datapack (or a command block) teleports whoever falls below some height back
     * into the lobby room. A runner who fell off their course goes to their last checkpoint instead.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        if (event.getCause() != PlayerTeleportEvent.TeleportCause.COMMAND || !fellOff(event.getPlayer(), event.getFrom())) {
            return;
        }
        Run run = runs.get(event.getPlayer().getUniqueId());
        Location to = run.back.clone();
        to.setWorld(lobby());
        to.setPitch(0f);
        event.setTo(to);
        Player player = event.getPlayer();
        player.setFallDistance(0f);
        Bukkit.getScheduler().runTask(plugin, () -> {
            player.setFallDistance(0f);
            player.setVelocity(new Vector());
        });
        player.playSound(to, Sound.ENTITY_ENDERMAN_TELEPORT, 0.5f, 1.4f);
    }

    /**
     * The line over the hotbar. In the game room that line is the room's (how many are in it,
     * the countdown), and two writers on one line flicker: there the course says nothing, and
     * the clock runs on unseen.
     */
    private void bar(Player player, net.kyori.adventure.text.Component line) {
        if (!plugin.room().contains(player)) {
            player.sendActionBar(line);
        }
    }

    /** Which course each plate belongs to. */
    private void index() {
        startAt.clear();
        endAt.clear();
        for (Course course : courses.values()) {
            course.starts.forEach(at -> startAt.put(at, course));
            course.ends.forEach(at -> endAt.put(at, course));
        }
    }

    private void finished(Player player, Course course, long ms) {
        List<Best> before = course.ranked();
        Best old = course.times.get(player.getUniqueId());
        boolean better = old == null || ms < old.ms();
        if (better) {
            course.times.put(player.getUniqueId(), new Best(player.getName(), ms));
            write();
            show(course);
        }
        List<Best> now = course.ranked();
        int place = now.indexOf(course.times.get(player.getUniqueId())) + 1;
        player.playSound(player.getLocation(), better ? Sound.ENTITY_PLAYER_LEVELUP : Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.2f);
        bar(player, Text.mm("<green><course>: <white><time>", "course", course.title(), "time", clock(ms)));
        player.sendMessage(Text.prefixed("<gray><course>: <white><time></white>. " + (old == null ? "<green>Your first time on it."
                        : better ? "<green>Your best yet</green>, " + clock(old.ms() - ms) + " faster." : "Your best is <white>" + clock(old.ms()) + "</white>.")
                        + " <gray>You are <white>#" + place + "</white> of " + now.size() + ".",
                "course", course.title(), "time", clock(ms)));
        // A new time among the best three is news for the lobby; anything else is the runner's own.
        boolean wasOnBoard = old != null && before.indexOf(old) >= 0 && before.indexOf(old) < ON_BOARD;
        if (better && place <= ON_BOARD && (now.size() > 1 || wasOnBoard)) {
            Component news = Text.prefixed("<gold><name></gold> <gray>ran <course> in <white><time></white>: <gold>#<place></gold> on the board.",
                    "name", player.getName(), "course", course.title(), "time", clock(ms), "place", String.valueOf(place));
            for (Player other : lobby().getPlayers()) {
                if (other != player && plugin.lobbyRules().inLobby(other)) {
                    other.sendMessage(news);
                }
            }
        }
    }

    /** The clock above the hotbar of everyone who is running, and the end of runs that left the lobby. */
    private void tick() {
        int tick = Bukkit.getCurrentTick();
        if (tick % 20 == 0) {
            for (UUID id : new ArrayList<>(homes.keySet())) {
                Player player = Bukkit.getPlayer(id);
                if (player == null || !plugin.lobbyRules().inLobby(player) || !courses.containsValue(homes.get(id).course())) {
                    forget(player, id);
                }
            }
            // The item of somebody the plugin no longer counts as on a course (a match took them, a restart).
            for (Player player : Bukkit.getOnlinePlayers()) {
                if (!homes.containsKey(player.getUniqueId())) {
                    takeBack(player);
                }
            }
        }
        if (courses.isEmpty()) {
            return;
        }
        watch();
        if (runs.isEmpty() || tick % 2 != 0) {
            return;
        }
        long now = System.nanoTime();
        List<UUID> over = new ArrayList<>();
        for (Map.Entry<UUID, Run> entry : runs.entrySet()) {
            Player player = Bukkit.getPlayer(entry.getKey());
            Run run = entry.getValue();
            long ms = (now - run.startedAt) / 1_000_000L;
            if (player == null || !plugin.lobbyRules().inLobby(player) || ms > LONGEST_MS || !courses.containsValue(run.course)) {
                over.add(entry.getKey());
                continue;
            }
            int spots = run.course.checkpoints.size();
            String count = spots == 0 ? "" : " <dark_gray>| <green>" + (spots - run.missing().size()) + "/" + spots;
            bar(player, Text.mm("<aqua><course> <dark_gray>| <white><time>" + count, "course", run.course.title(), "time", clock(ms)));
            if (spots > 0 && tick % 10 == 0) {
                // The checkpoints still to reach, seen by the runner alone.
                for (Location spot : run.course.checkpoints) {
                    if (!run.reached.contains(spot) && spot.getWorld() == player.getWorld() && spot.distanceSquared(player.getLocation()) < 48 * 48) {
                        player.spawnParticle(Particle.HAPPY_VILLAGER, spot.clone().add(0, 0.6, 0), 6, 0.3, 0.4, 0.3, 0);
                    }
                }
            }
        }
        over.forEach(this::stop);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        forget(event.getPlayer(), id);
        onStart.remove(id);
        lastBack.remove(id);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        takeBack(event.getPlayer());
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        event.getDrops().removeIf(this::isBackItem);
        forget(event.getPlayer(), event.getPlayer().getUniqueId());
    }

    // ------------------------------------------------------------------ going back

    /** The item a runner carries: a right-click takes them back to their last checkpoint. */
    public boolean isBackItem(ItemStack item) {
        return item != null && item.getType() == Material.RECOVERY_COMPASS && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(backKey, PersistentDataType.BYTE);
    }

    private void giveBack(Player player) {
        PlayerInventory inventory = player.getInventory();
        for (ItemStack item : inventory.getContents()) {
            if (isBackItem(item)) {
                return;
            }
        }
        int slot = -1;
        if (inventory.getItem(BACK_SLOT) == null) {
            slot = BACK_SLOT;
        } else {
            for (int i = 0; i < 9 && slot < 0; i++) {
                if (inventory.getItem(i) == null) {
                    slot = i;
                }
            }
        }
        if (slot < 0) {
            // A full hotbar: /checkpoint still works.
            return;
        }
        ItemStack item = com.eldor.speedrunimpostor.gui.Icons.item(Material.RECOVERY_COMPASS,
                Text.mm("<!italic><aqua>Back to the checkpoint"),
                List.of(Text.mm("<!italic><gray>Right-click: back to the last checkpoint"), Text.mm("<!italic><gray>you reached. The clock keeps running."),
                        Text.mm("<!italic><gray>Sneak + right-click: start over."), Text.mm("<!italic><dark_gray>After the run, right-click starts over."),
                        Text.mm("<!italic><dark_gray>Also /checkpoint and /checkpoint start.")));
        ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(backKey, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        inventory.setItem(slot, item);
    }

    private void takeBack(Player player) {
        PlayerInventory inventory = player.getInventory();
        ItemStack[] contents = inventory.getContents();
        for (int i = 0; i < contents.length; i++) {
            if (isBackItem(contents[i])) {
                inventory.setItem(i, null);
            }
        }
        if (isBackItem(player.getItemOnCursor())) {
            player.setItemOnCursor(null);
        }
    }

    /**
     * /checkpoint, and the item: back to the last checkpoint reached, or, starting over (or with no
     * run going), to the starting point of the course they last began.
     */
    public void back(Player player, boolean over) {
        UUID id = player.getUniqueId();
        Home home = homes.get(id);
        Run run = runs.get(id);
        if (home == null || !plugin.lobbyRules().inLobby(player)) {
            forget(player, id);
            player.sendMessage(Text.prefixed("<gray>You are not on a lobby course. Step on a start plate to begin one."));
            return;
        }
        Location to;
        if (run != null && !over) {
            to = run.back.clone();
        } else {
            // The clock starts again from the plate.
            stop(id);
            to = home.start().clone();
            bar(player, Text.mm("<aqua><course> <dark_gray>| <gray>from the start", "course", home.course().title()));
        }
        to.setWorld(lobby());
        to.setPitch(0f);
        player.setFallDistance(0f);
        player.setVelocity(new Vector());
        player.teleport(to);
        player.setFallDistance(0f);
        player.playSound(to, Sound.ENTITY_ENDERMAN_TELEPORT, 0.5f, 1.4f);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onUse(PlayerInteractEvent event) {
        if (!isBackItem(event.getItem()) || (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK)) {
            return;
        }
        event.setCancelled(true);
        int now = Bukkit.getCurrentTick();
        Integer last = lastBack.put(event.getPlayer().getUniqueId(), now);
        if (last == null || now - last > 3) {
            back(event.getPlayer(), event.getPlayer().isSneaking());
        }
    }

    // ------------------------------------------------------------------ the board

    private Component boardText(Course course) {
        StringBuilder text = new StringBuilder("<aqua><bold>" + course.title() + "</bold></aqua>");
        List<Best> ranked = course.ranked();
        String[] colors = {"<gold>", "<white>", "<#cd7f32>"};
        for (int i = 0; i < ON_BOARD; i++) {
            text.append("<newline>").append(colors[Math.min(i, colors.length - 1)]).append(i + 1).append(". ");
            text.append(i < ranked.size() ? "<white>" + ranked.get(i).name().replace("<", "") + " <gray>" + clock(ranked.get(i).ms()) : "<dark_gray>---");
        }
        return Text.mm(text.toString());
    }

    /** Puts the course's board in the air, or rewrites it. It is not saved with the world: it is put up again whenever its chunk loads. */
    private void show(Course course) {
        if (course.shown != null && course.shown.isValid()) {
            if (course.board != null) {
                course.shown.text(boardText(course));
                return;
            }
            course.shown.remove();
        }
        course.shown = null;
        Location at = course.board;
        if (at == null || at.getWorld() == null || !at.getWorld().isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) {
            return;
        }
        course.shown = at.getWorld().spawn(at, TextDisplay.class, display -> {
            display.setPersistent(false);
            display.setBillboard(Display.Billboard.CENTER);
            display.setAlignment(TextDisplay.TextAlignment.LEFT);
            display.text(boardText(course));
        });
    }

    @EventHandler
    public void onChunk(ChunkLoadEvent event) {
        if (courses.isEmpty() || event.getWorld() != lobby()) {
            return;
        }
        for (Course course : courses.values()) {
            if (course.board != null && course.board.getBlockX() >> 4 == event.getChunk().getX() && course.board.getBlockZ() >> 4 == event.getChunk().getZ()) {
                Bukkit.getScheduler().runTask(plugin, () -> show(course));
            }
        }
    }

    /** Takes the boards down. Called when the plugin stops. */
    public void disable() {
        for (UUID id : new ArrayList<>(homes.keySet())) {
            forget(Bukkit.getPlayer(id), id);
        }
        for (Course course : courses.values()) {
            if (course.shown != null && course.shown.isValid()) {
                course.shown.remove();
            }
            course.shown = null;
        }
    }

    // ------------------------------------------------------------------ the command

    public List<String> names() {
        return new ArrayList<>(courses.keySet());
    }

    /** /impostor course ... */
    public void command(CommandSender sender, String[] args, String label) {
        if (args.length < 2 || args[1].equalsIgnoreCase("list")) {
            if (courses.isEmpty()) {
                sender.sendMessage(Text.prefixed("<gray>No course yet. Stand on a pressure plate in the lobby and use <white>/<label> course <name> start</white>,"
                        + " then on the last plate <white>/<label> course <name> end</white>.", "label", label));
                return;
            }
            for (Course course : courses.values()) {
                sender.sendMessage(Text.prefixed("<aqua><name></aqua><gray><title>: <start> start plate(s), <end> end plate(s), <spots> checkpoint(s), <board>, <times> time(s)<spawn>.",
                        "name", course.name, "title", course.title == null ? "" : " (" + course.title + ")",
                        "start", String.valueOf(course.starts.size()), "end", String.valueOf(course.ends.size()), "spots", String.valueOf(course.checkpoints.size()),
                        "board", course.board == null ? "no board" : "a board", "times", String.valueOf(course.times.size()),
                        "spawn", course.spawn == null ? "" : ", a starting point set"));
            }
            sender.sendMessage(Text.mm("<gray>/" + label + " course <name> <start|end|checkpoint|spawn|board|rename|top|reset|remove>"));
            return;
        }
        String name = args[1].toLowerCase(Locale.ROOT);
        String what = args.length < 3 ? "top" : args[2].toLowerCase(Locale.ROOT);
        if (!name.matches("[a-z0-9_-]{1,24}")) {
            sender.sendMessage(Text.prefixed("<red>A course name is up to 24 letters, digits, dashes and underscores."));
            return;
        }
        Course course = courses.get(name);
        switch (what) {
            case "start", "end" -> {
                if (!(sender instanceof Player player) || player.getWorld() != lobby()) {
                    sender.sendMessage(Text.prefixed("<red>Stand on the pressure plate, in the lobby world, and use the command there."));
                    return;
                }
                Block plate = player.getLocation().getBlock();
                if (!Tag.PRESSURE_PLATES.isTagged(plate.getType())) {
                    sender.sendMessage(Text.prefixed("<red>You are not standing on a pressure plate. <gray>The block at your feet is <block>.",
                            "block", plate.getType().getKey().getKey().replace('_', ' ')));
                    return;
                }
                String at = key(plate);
                // Whoever lays a course out walks from plate to plate: that is not a run.
                forget(player, player.getUniqueId());
                for (Course other : courses.values()) {
                    boolean same = other == course;
                    Set<String> mine = what.equals("start") ? other.starts : other.ends;
                    if (same && mine.remove(at)) {
                        write();
                        sender.sendMessage(Text.prefixed("<gray>This plate is no longer " + (what.equals("start") ? "a start" : "an end") + " of <aqua><name></aqua>.", "name", name));
                        return;
                    }
                    if (other.starts.contains(at) || other.ends.contains(at)) {
                        sender.sendMessage(Text.prefixed("<red>This plate is already " + (other.starts.contains(at) ? "a start" : "an end") + " of <name>."
                                + " <gray>Use the same command there again to take it off.", "name", other.name));
                        return;
                    }
                }
                if (course == null) {
                    course = new Course(name);
                    courses.put(name, course);
                }
                (what.equals("start") ? course.starts : course.ends).add(at);
                write();
                sender.sendMessage(Text.prefixed("<green>This plate " + (what.equals("start") ? "starts the clock" : "stops the clock") + " of <aqua><name></aqua>. <gray>"
                        + (course.starts.isEmpty() ? "It still needs a start plate." : course.ends.isEmpty() ? "It still needs an end plate."
                        : "It has " + course.starts.size() + " start and " + course.ends.size() + " end plate(s): ready to run."), "name", name));
            }
            case "board" -> {
                if (course == null) {
                    sender.sendMessage(Text.prefixed("<red>There is no course named <name>.", "name", name));
                    return;
                }
                if (!(sender instanceof Player player) || player.getWorld() != lobby()) {
                    sender.sendMessage(Text.prefixed("<red>Stand where the board should hang, in the lobby world."));
                    return;
                }
                // At the height of the eyes, where the admin stands: it turns to face whoever looks at it.
                course.board = player.getLocation().add(0, 1.6, 0);
                course.board.setYaw(0);
                course.board.setPitch(0);
                if (course.shown != null && course.shown.isValid()) {
                    course.shown.remove();
                }
                course.shown = null;
                write();
                show(course);
                sender.sendMessage(Text.prefixed("<green>The board of <aqua><name></aqua> hangs here now, with its three best times.", "name", name));
            }
            case "top" -> {
                if (course == null) {
                    sender.sendMessage(Text.prefixed("<red>There is no course named <name>.", "name", name));
                    return;
                }
                List<Best> ranked = course.ranked();
                sender.sendMessage(Text.prefixed("<aqua><title></aqua><gray>: " + (ranked.isEmpty() ? "no times yet." : ranked.size() + " time(s)."), "title", course.title()));
                for (int i = 0; i < ranked.size() && i < 10; i++) {
                    sender.sendMessage(Text.mm("<gray> <n>. <white><name> <gray><time>", "n", String.valueOf(i + 1), "name", ranked.get(i).name(), "time", clock(ranked.get(i).ms())));
                }
            }
            case "reset" -> {
                if (course == null) {
                    sender.sendMessage(Text.prefixed("<red>There is no course named <name>.", "name", name));
                    return;
                }
                course.times.clear();
                write();
                show(course);
                sender.sendMessage(Text.prefixed("<green>The times of <aqua><name></aqua> are wiped.", "name", name));
            }
            case "remove" -> {
                if (course == null) {
                    sender.sendMessage(Text.prefixed("<red>There is no course named <name>.", "name", name));
                    return;
                }
                if (course.shown != null && course.shown.isValid()) {
                    course.shown.remove();
                }
                courses.remove(name);
                write();
                sender.sendMessage(Text.prefixed("<green>The course <aqua><name></aqua> is gone, with its plates, its board and its times.", "name", name));
            }
            case "checkpoint", "checkpoints" -> checkpoint(sender, course, name, args, label);
            case "rename" -> rename(sender, course, name, args, label);
            case "spawn" -> spawn(sender, course, name, args);
            default -> sender.sendMessage(Text.mm("<gray>/" + label + " course <name> <start|end|checkpoint|spawn|board|rename|top|reset|remove>"));
        }
    }

    /** /impostor course <name> checkpoint [list|clear] */
    private void checkpoint(CommandSender sender, Course course, String name, String[] args, String label) {
        if (course == null) {
            sender.sendMessage(Text.prefixed("<red>There is no course named <name>. <gray>Give it a start plate first.", "name", name));
            return;
        }
        String what = args.length < 4 ? "" : args[3].toLowerCase(Locale.ROOT);
        if (what.equals("list")) {
            if (course.checkpoints.isEmpty()) {
                sender.sendMessage(Text.prefixed("<aqua><title></aqua><gray> has no checkpoints.", "title", course.title()));
                return;
            }
            sender.sendMessage(Text.prefixed("<aqua><title></aqua><gray>: <n> checkpoint(s), every one to be reached.", "title", course.title(), "n", String.valueOf(course.checkpoints.size())));
            for (int i = 0; i < course.checkpoints.size(); i++) {
                Location spot = course.checkpoints.get(i);
                sender.sendMessage(Text.mm("<gray> <n>. <white><x> <y> <z>", "n", String.valueOf(i + 1),
                        "x", String.valueOf(round(spot.getX())), "y", String.valueOf(round(spot.getY())), "z", String.valueOf(round(spot.getZ()))));
            }
            return;
        }
        if (what.equals("clear")) {
            int had = course.checkpoints.size();
            course.checkpoints.clear();
            write();
            sender.sendMessage(Text.prefixed("<green><title> has no checkpoints now.</green> <gray>(<n> taken off.)", "title", course.title(), "n", String.valueOf(had)));
            return;
        }
        if (!what.isEmpty()) {
            sender.sendMessage(Text.mm("<gray>/" + label + " course <name> checkpoint [list|clear]"));
            return;
        }
        if (!(sender instanceof Player player) || player.getWorld() != lobby()) {
            sender.sendMessage(Text.prefixed("<red>Stand on the spot of the checkpoint, in the lobby world, and use the command there."));
            return;
        }
        // Whoever lays checkpoints out is not running the course.
        forget(player, player.getUniqueId());
        Location feet = player.getLocation();
        for (int i = 0; i < course.checkpoints.size(); i++) {
            if (near(feet, course.checkpoints.get(i))) {
                course.checkpoints.remove(i);
                write();
                sender.sendMessage(Text.prefixed("<gray>Checkpoint <n> of <aqua><title></aqua> is taken off." + (i < course.checkpoints.size() ? " The ones after it count one down." : ""),
                        "n", String.valueOf(i + 1), "title", course.title()));
                return;
            }
        }
        Location spot = new Location(lobby(), round(feet.getX()), round(feet.getY()), round(feet.getZ()), (float) round(feet.getYaw()), 0f);
        course.checkpoints.add(spot);
        write();
        sender.sendMessage(Text.prefixed("<green>Checkpoint <n> of <aqua><title></aqua> is here.</green> <gray>A run counts only once every checkpoint is reached;"
                        + " going back puts runners here, facing the way you face now. The same command here again takes it off.",
                "n", String.valueOf(course.checkpoints.size()), "title", course.title()));
    }

    /** /impostor course <name> rename <new name> */
    private void rename(CommandSender sender, Course course, String name, String[] args, String label) {
        if (course == null) {
            sender.sendMessage(Text.prefixed("<red>There is no course named <name>.", "name", name));
            return;
        }
        if (args.length < 4) {
            sender.sendMessage(Text.mm("<gray>/" + label + " course <name> rename <new name, spaces allowed>"));
            return;
        }
        String title = String.join(" ", Arrays.copyOfRange(args, 3, args.length)).replaceAll("[<>]", "").replaceAll("\\s+", " ").trim();
        String id = title.toLowerCase(Locale.ROOT).replace(' ', '_').replaceAll("[^a-z0-9_-]", "");
        if (title.isEmpty() || title.length() > LONGEST_TITLE || !id.matches("[a-z0-9_-]{1,24}")) {
            sender.sendMessage(Text.prefixed("<red>A course name is up to " + LONGEST_TITLE + " characters, with some letters or digits in it."));
            return;
        }
        Course taken = courses.get(id);
        if (taken != null && taken != course) {
            sender.sendMessage(Text.prefixed("<red>There already is a course named <name>.", "name", id));
            return;
        }
        String old = course.title();
        courses.remove(course.name);
        course.name = id;
        course.title = title.equals(titleOf(id)) ? null : title;
        courses.put(id, course);
        write();
        show(course);
        sender.sendMessage(Text.prefixed("<green><old> is now <aqua><title></aqua>.</green> <gray>Its plates, checkpoints, board and times stay;"
                        + " in commands it is <white>/<label> course <id></white>.",
                "old", old, "title", course.title(), "label", label, "id", id));
    }

    /** /impostor course <name> spawn [clear]: where starting over puts players, instead of two blocks behind the start plate. */
    private void spawn(CommandSender sender, Course course, String name, String[] args) {
        if (course == null) {
            sender.sendMessage(Text.prefixed("<red>There is no course named <name>.", "name", name));
            return;
        }
        if (args.length > 3 && args[3].equalsIgnoreCase("clear")) {
            course.spawn = null;
            write();
            sender.sendMessage(Text.prefixed("<green>Starting <aqua><title></aqua> over puts players two blocks behind the start plate they used again.", "title", course.title()));
            return;
        }
        if (!(sender instanceof Player player) || player.getWorld() != lobby()) {
            sender.sendMessage(Text.prefixed("<red>Stand where starting over should put players, in the lobby world, facing the course."));
            return;
        }
        Location feet = player.getLocation();
        course.spawn = new Location(lobby(), round(feet.getX()), round(feet.getY()), round(feet.getZ()), (float) round(feet.getYaw()), 0f);
        write();
        sender.sendMessage(Text.prefixed("<green>Starting <aqua><title></aqua> over puts players here, facing the way you face.</green>"
                + " <gray>Players who start it after this get it; <white>spawn clear</white> goes back to two blocks behind the plate.", "title", course.title()));
    }
}
