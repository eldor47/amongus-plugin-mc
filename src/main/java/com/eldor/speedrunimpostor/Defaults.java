package com.eldor.speedrunimpostor;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * /impostor defaults: puts config.yml or tasks.yml back to the file this version ships, after
 * copying the old one to the backups folder.
 *
 * <p>For config.yml that is the rules of the game, not the server it runs on. What an owner set
 * up once and would have to set up again is carried into the new file: the meeting room, the
 * button and the fallback spot, the list of seeds, and the whole of the lobby, hats and
 * resource-pack sections. Courses, sounds, sites, parkour houses and the worlds are files of
 * their own and are not touched by any of this.
 */
public final class Defaults {

    /** Sections that describe the server and not the game: kept, unless they are asked for by name. */
    private static final Set<String> SETUP = Set.of("lobby", "hats", "resource-pack");
    /** Kept whatever is reset, their section named or not: made with commands, in the world. */
    private static final List<String> ALWAYS = List.of("world.seeds", "meeting.room-location", "meeting.button-location",
            "meeting.fallback-location");

    /** What a reset did: where the old file went, and how many of its values the new one took over. */
    public record Result(File backup, int kept, boolean unreadable) {
    }

    private final SpeedrunImpostorPlugin plugin;

    Defaults(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
    }

    /** The sections of config.yml, as this version ships it. */
    public List<String> sections() {
        try {
            return new ArrayList<>(shipped("config.yml").getKeys(false));
        } catch (IOException e) {
            return List.of();
        }
    }

    public boolean keptByDefault(String section) {
        return SETUP.contains(section);
    }

    private YamlConfiguration shipped(String name) throws IOException {
        try (InputStream in = plugin.getResource(name)) {
            if (in == null) {
                throw new IOException("the plugin's jar has no " + name);
            }
            return YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
    }

    private File backup(File file, String name) throws IOException {
        File folder = new File(plugin.getDataFolder(), "backups");
        Files.createDirectories(folder.toPath());
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss"));
        File copy = new File(folder, name.replace(".yml", "") + "-" + stamp + ".yml");
        Files.copy(file.toPath(), copy.toPath());
        return copy;
    }

    private static boolean keeps(String path, Set<String> only) {
        for (String always : ALWAYS) {
            if (path.equals(always) || path.startsWith(always + ".")) {
                return true;
            }
        }
        int dot = path.indexOf('.');
        String section = dot < 0 ? path : path.substring(0, dot);
        return only.isEmpty() ? SETUP.contains(section) : !only.contains(section);
    }

    /**
     * Resets config.yml. With no sections named, everything but the server's own setup; with
     * sections named, only those. The caller reloads afterwards.
     */
    public Result config(Set<String> only) throws IOException {
        File file = new File(plugin.getDataFolder(), "config.yml");
        if (!file.exists()) {
            plugin.saveDefaultConfig();
            return new Result(null, 0, false);
        }
        YamlConfiguration old = new YamlConfiguration();
        boolean unreadable = false;
        try {
            old.load(file);
        } catch (InvalidConfigurationException e) {
            // A file the server cannot read keeps nothing; the copy in backups has it all.
            unreadable = true;
        }
        YamlConfiguration fresh = shipped("config.yml");
        File copy = backup(file, "config.yml");
        Files.delete(file.toPath());
        plugin.saveDefaultConfig();
        plugin.reloadConfig();
        FileConfiguration now = plugin.getConfig();
        int kept = 0;
        for (String path : old.getKeys(true)) {
            if (old.isConfigurationSection(path) || !keeps(path, only)) {
                continue;
            }
            Object value = old.get(path);
            if (!Objects.equals(value, fresh.get(path))) {
                now.set(path, value);
                kept++;
            }
        }
        if (kept > 0) {
            plugin.saveConfig();
        }
        return new Result(copy, kept, unreadable);
    }

    /**
     * Resets tasks.yml: the task list, the crew meter, the rewards. The file is written again
     * from the jar when the tasks are next loaded, and is from then on one that a new version of
     * the plugin may replace, like a file nobody has edited.
     */
    public Result tasks() throws IOException {
        File file = new File(plugin.getDataFolder(), "tasks.yml");
        File copy = null;
        if (file.exists()) {
            copy = backup(file, "tasks.yml");
            Files.delete(file.toPath());
        }
        File marks = new File(plugin.getDataFolder(), "shipped-files.yml");
        if (marks.exists()) {
            YamlConfiguration known = YamlConfiguration.loadConfiguration(marks);
            // Changes made in the settings menu were noted to be made again in a newer file: not any more.
            known.set("tasks_yml", null);
            known.set("tasks_yml-menu", null);
            known.set("tasks_yml-edits", null);
            known.save(marks);
        }
        return new Result(copy, 0, false);
    }
}
