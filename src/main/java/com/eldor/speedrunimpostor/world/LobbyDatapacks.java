package com.eldor.speedrunimpostor.world;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import io.papermc.paper.datapack.Datapack;
import io.papermc.paper.event.server.ServerResourcesReloadedEvent;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * The datapacks that belong to the lobby map, switched off while a match is on
 * (lobby.datapacks-off-in-match).
 *
 * <p>A lobby map's datapack acts on every player in every world, every tick: its gravity and
 * its hats go into the speedrun, and its hat takes the place of a helmet. There is no telling
 * a datapack to leave some players alone, so it is switched off before the match world is
 * made and on again when the players are back in the lobby. Each switch makes the server read
 * its datapacks again, which takes a moment: a match starts once that is done.
 *
 * <p>What was switched off is written on the lobby world, so a server that stops in the middle
 * of a match has its datapacks on again after the next start.
 */
public final class LobbyDatapacks implements Listener {

    /** A command that sets how hard something is pulled down. */
    private static final Pattern SETS_GRAVITY = Pattern.compile("attribute\\s+\\S+\\s+(?:minecraft:)?(?:generic\\.)?gravity\\s+(?:base\\s+set|modifier\\s+add)");
    /** How long a switch may take before the plugin stops waiting for it, in ticks. */
    private static final long PATIENCE = 400L;

    private record Job(boolean on, Runnable then) {
    }

    private final SpeedrunImpostorPlugin plugin;
    /** On the lobby world: the datapacks the plugin has switched off, one to a line. */
    private final NamespacedKey offKey;
    /** The names, as the server knows them ("file/..."), of the datapacks to switch off for a match. */
    private List<String> names = List.of();
    private final ArrayDeque<Job> jobs = new ArrayDeque<>();
    private Job current;
    private final ArrayDeque<String> left = new ArrayDeque<>();
    private boolean waiting;
    private BukkitTask giveUp;

    public LobbyDatapacks(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
        this.offKey = new NamespacedKey(plugin, "datapacks_off");
        load();
        // On again as soon as no match is on and no match world is left: after a reset, and after a
        // start of the server for what a match that never ended left switched off.
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (current == null && jobs.isEmpty() && !plugin.game().isActive() && !plugin.worlds().preparing() && !plugin.worlds().hasWorlds()) {
                on();
            }
        }, 60L, 40L);
    }

    /** Reads lobby.datapacks-off-in-match: auto, a list of names, or nothing. */
    public void load() {
        Object asked = plugin.getConfig().get("lobby.datapacks-off-in-match", "auto");
        Set<String> found = new LinkedHashSet<>();
        boolean auto = false;
        if (asked instanceof List<?> list) {
            for (Object entry : list) {
                String name = String.valueOf(entry).trim();
                if (!name.isEmpty()) {
                    found.add(name.startsWith("file/") ? name : "file/" + name);
                }
            }
        } else if (asked != null && "auto".equalsIgnoreCase(String.valueOf(asked).trim())) {
            auto = true;
            // Those that are off just now because of a match belong to it as well.
            found.addAll(written());
            for (Datapack pack : Bukkit.getDatapackManager().getPacks()) {
                String name = pack.getName();
                if (name.startsWith("file/") && !name.contains("speedrunimpostor") && setsGravity(name.substring(5))) {
                    found.add(name);
                }
            }
        }
        names = List.copyOf(found);
        if (!names.isEmpty()) {
            plugin.getLogger().info("Lobby: " + String.join(", ", names) + (auto ? (names.size() == 1 ? " sets" : " set") + " the players' gravity, and" : "")
                    + (names.size() == 1 ? " is" : " are") + " switched off while a match is on (lobby.datapacks-off-in-match).");
        }
    }

    /** True while the plugin has a datapack of the lobby switched off for a match. */
    public boolean offNow() {
        return !written().isEmpty();
    }

    /** True when there is a datapack that is switched off for matches. */
    public boolean any() {
        return !names.isEmpty();
    }

    /** True for a datapack, a folder or a .zip in the server's datapacks folder, with a function that sets gravity. */
    private boolean setsGravity(String file) {
        Path at = plugin.customGen().datapacks().resolve(file);
        try {
            if (Files.isDirectory(at)) {
                try (Stream<Path> walk = Files.walk(at.resolve("data"), 12)) {
                    for (Path path : (Iterable<Path>) walk.filter(p -> p.getFileName().toString().endsWith(".mcfunction"))::iterator) {
                        if (Files.size(path) < 1_000_000 && SETS_GRAVITY.matcher(Files.readString(path)).find()) {
                            return true;
                        }
                    }
                }
            } else if (Files.isRegularFile(at)) {
                try (ZipFile zip = new ZipFile(at.toFile())) {
                    for (Enumeration<? extends ZipEntry> entries = zip.entries(); entries.hasMoreElements();) {
                        ZipEntry entry = entries.nextElement();
                        if (!entry.isDirectory() && entry.getName().endsWith(".mcfunction") && entry.getSize() < 1_000_000) {
                            try (InputStream in = zip.getInputStream(entry)) {
                                if (SETS_GRAVITY.matcher(new String(in.readNBytes(1_000_000), StandardCharsets.UTF_8)).find()) {
                                    return true;
                                }
                            }
                        }
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            // A datapack that cannot be read is not one the plugin switches off by itself.
        }
        return false;
    }

    // ------------------------------------------------------------------ what is off

    private PersistentDataContainer book() {
        return plugin.worlds().lobby().getPersistentDataContainer();
    }

    private List<String> written() {
        String text = book().get(offKey, PersistentDataType.STRING);
        List<String> out = new ArrayList<>();
        if (text != null) {
            for (String line : text.split("\n")) {
                if (!line.isBlank()) {
                    out.add(line.trim());
                }
            }
        }
        return out;
    }

    private void write(List<String> off) {
        if (off.isEmpty()) {
            book().remove(offKey);
        } else {
            book().set(offKey, PersistentDataType.STRING, String.join("\n", off));
        }
    }

    // ------------------------------------------------------------------ off and on

    /** Switches the lobby's datapacks off, then runs what comes next: at once when there is nothing to switch. */
    public void off(Runnable then) {
        jobs.add(new Job(false, then));
        pump();
    }

    /** Switches on again what the plugin switched off. */
    public void on() {
        if (!plugin.isEnabled() || (written().isEmpty() && current == null)) {
            // Not while the server is stopping: what is off is put right after the next start.
            return;
        }
        jobs.add(new Job(true, null));
        pump();
    }

    private void pump() {
        if (current != null) {
            return;
        }
        current = jobs.poll();
        if (current == null) {
            return;
        }
        left.clear();
        left.addAll(current.on() ? written() : names);
        step();
    }

    /** One datapack at a time: each switch is a reading of all datapacks by the server, which the next one waits for. */
    private void step() {
        while (!left.isEmpty()) {
            String name = left.poll();
            Datapack pack = Bukkit.getDatapackManager().getPack(name);
            if (pack == null || pack.isEnabled() == current.on()) {
                continue;
            }
            if (!current.on()) {
                List<String> off = written();
                if (!off.contains(name)) {
                    off.add(name);
                    write(off);
                }
            }
            waiting = true;
            giveUp = Bukkit.getScheduler().runTaskLater(plugin, () -> {
                plugin.getLogger().warning("Lobby: the server took too long over switching the datapack " + name + (current != null && current.on() ? " on" : " off") + "; going on without waiting.");
                waiting = false;
                giveUp = null;
                step();
            }, PATIENCE);
            try {
                pack.setEnabled(current.on());
                plugin.getLogger().info("Lobby: the datapack " + name + " is switched " + (current.on() ? "on again: the match is over." : "off for the match."));
            } catch (RuntimeException e) {
                plugin.getLogger().warning("Lobby: the datapack " + name + " could not be switched " + (current.on() ? "on" : "off") + ": " + e);
                waiting = false;
                giveUp.cancel();
                giveUp = null;
                continue;
            }
            return;
        }
        Job done = current;
        current = null;
        if (done.on()) {
            write(List.of());
        }
        if (done.then() != null) {
            done.then().run();
        }
        pump();
    }

    @EventHandler
    public void onReloaded(ServerResourcesReloadedEvent event) {
        if (!waiting) {
            return;
        }
        waiting = false;
        if (giveUp != null) {
            giveUp.cancel();
            giveUp = null;
        }
        // Not from inside the server's own reading of its datapacks.
        Bukkit.getScheduler().runTask(plugin, this::step);
    }
}
