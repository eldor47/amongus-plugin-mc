package com.eldor.speedrunimpostor.world;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.ChunkLoadEvent;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
 * <p>The courses and every player's best time on each are kept in
 * {@code plugins/SpeedrunImpostor/courses.yml}. Only players who are in the lobby and not in a
 * match can run one.
 */
public final class LobbyCourses implements Listener {

    /** How many times a board shows. */
    private static final int ON_BOARD = 3;
    /** A run that takes longer than this is forgotten. */
    private static final long LONGEST_MS = 30 * 60 * 1000L;

    private record Best(String name, long ms) {
    }

    private static final class Course {
        final String name;
        final Set<String> starts = new LinkedHashSet<>();
        final Set<String> ends = new LinkedHashSet<>();
        final Map<UUID, Best> times = new HashMap<>();
        Location board;
        TextDisplay shown;

        Course(String name) {
            this.name = name;
        }

        String title() {
            String text = name.replace('_', ' ').replace('-', ' ');
            return Character.toUpperCase(text.charAt(0)) + text.substring(1);
        }

        /** Best first. */
        List<Best> ranked() {
            List<Best> all = new ArrayList<>(times.values());
            all.sort(Comparator.comparingLong(Best::ms).thenComparing(Best::name));
            return all;
        }
    }

    private record Run(Course course, long startedAt) {
    }

    private final SpeedrunImpostorPlugin plugin;
    private final File file;
    private final Map<String, Course> courses = new TreeMap<>();
    private final Map<UUID, Run> runs = new HashMap<>();
    private final Map<String, Course> startAt = new HashMap<>();
    private final Map<String, Course> endAt = new HashMap<>();
    /** Players standing on a start plate, so that the sound of it is played once. */
    private final Set<UUID> onStart = new java.util.HashSet<>();

    public LobbyCourses(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "courses.yml");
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
            course.starts.addAll(c.getStringList("start"));
            course.ends.addAll(c.getStringList("end"));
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

    private void write() {
        index();
        YamlConfiguration yaml = new YamlConfiguration();
        for (Course course : courses.values()) {
            String at = "courses." + course.name;
            yaml.set(at + ".start", new ArrayList<>(course.starts));
            yaml.set(at + ".end", new ArrayList<>(course.ends));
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
                // The clock is set again for as long as they stand there: it runs from the step off the plate.
                runs.put(id, new Run(start, System.nanoTime()));
                if (onStart.add(id)) {
                    player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.6f, 1.6f);
                }
                continue;
            }
            onStart.remove(id);
            Run run = runs.get(id);
            if (end != null && run != null && run.course() == end) {
                runs.remove(id);
                finished(player, end, (System.nanoTime() - run.startedAt()) / 1_000_000L);
            }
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
        player.sendActionBar(Text.mm("<green><course>: <white><time>", "course", course.title(), "time", clock(ms)));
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
        if (courses.isEmpty()) {
            return;
        }
        watch();
        if (runs.isEmpty() || Bukkit.getCurrentTick() % 2 != 0) {
            return;
        }
        long now = System.nanoTime();
        runs.entrySet().removeIf(entry -> {
            Player player = Bukkit.getPlayer(entry.getKey());
            long ms = (now - entry.getValue().startedAt()) / 1_000_000L;
            if (player == null || !plugin.lobbyRules().inLobby(player) || ms > LONGEST_MS || !courses.containsValue(entry.getValue().course())) {
                return true;
            }
            player.sendActionBar(Text.mm("<aqua><course> <dark_gray>| <white><time>", "course", entry.getValue().course().title(), "time", clock(ms)));
            return false;
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        runs.remove(event.getPlayer().getUniqueId());
        onStart.remove(event.getPlayer().getUniqueId());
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
                sender.sendMessage(Text.prefixed("<aqua><name></aqua><gray>: <start> start plate(s), <end> end plate(s), <board>, <times> time(s).",
                        "name", course.name, "start", String.valueOf(course.starts.size()), "end", String.valueOf(course.ends.size()),
                        "board", course.board == null ? "no board" : "a board", "times", String.valueOf(course.times.size())));
            }
            sender.sendMessage(Text.mm("<gray>/" + label + " course <name> <start|end|board|top|reset|remove>"));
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
                runs.remove(player.getUniqueId());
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
            default -> sender.sendMessage(Text.mm("<gray>/" + label + " course <name> <start|end|board|top|reset|remove>"));
        }
    }
}
