package com.eldor.speedrunimpostor.hooks;

import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.extension.platform.Actor;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.bukkit.WorldGuardPlugin;
import com.sk89q.worldguard.protection.flags.Flag;
import com.sk89q.worldguard.protection.flags.FlagContext;
import com.sk89q.worldguard.protection.flags.InvalidFlagFormat;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import org.bukkit.Bukkit;
import org.bukkit.World;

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
import java.util.Map;

/**
 * Everything that touches WorldGuard: a region around a house while it stands. Nothing else in
 * the plugin names a class of WorldGuard, and this class is only touched once the caller has
 * seen that WorldGuard is on the server: loading it without WorldGuard fails.
 */
public final class WorldGuardHook {
    private WorldGuardHook() {
    }

    private static RegionManager regions(World world) {
        return WorldGuard.getInstance().getPlatform().getRegionContainer().get(BukkitAdapter.adapt(world));
    }

    /**
     * Makes a region over this box with these flags; any older region whose name starts the same
     * way goes first. What could not be done is returned as sentences for the console, and an
     * empty list means that all of it was.
     */
    public static List<String> guard(World world, String prefix, String id, int[] min, int[] max, Map<String, String> flags) {
        List<String> problems = new ArrayList<>();
        RegionManager regions = regions(world);
        if (regions == null) {
            problems.add("WorldGuard keeps no regions for " + world.getName() + " (regions are switched off for that world).");
            return problems;
        }
        release(world, prefix);
        ProtectedCuboidRegion region = new ProtectedCuboidRegion(id, BlockVector3.at(min[0], min[1], min[2]), BlockVector3.at(max[0], max[1], max[2]));
        region.setPriority(100);
        Actor console = WorldGuardPlugin.inst().wrapCommandSender(Bukkit.getConsoleSender());
        for (Map.Entry<String, String> entry : flags.entrySet()) {
            Flag<?> flag = WorldGuard.getInstance().getFlagRegistry().get(entry.getKey());
            if (flag == null) {
                problems.add("WorldGuard has no flag called '" + entry.getKey() + "'.");
                continue;
            }
            try {
                set(region, flag, console, entry.getValue());
            } catch (InvalidFlagFormat e) {
                problems.add("WorldGuard does not take '" + entry.getValue() + "' for the flag '" + entry.getKey() + "': " + e.getMessage());
            }
        }
        regions.addRegion(region);
        return problems;
    }

    private static <V> void set(ProtectedRegion region, Flag<V> flag, Actor sender, String input) throws InvalidFlagFormat {
        region.setFlag(flag, flag.parseInput(FlagContext.create().setSender(sender).setInput(input).setObject("region", region).build()));
    }

    /** Whether this block is inside the region of that name: null when the world has no such region. */
    public static Boolean inside(World world, String id, int x, int y, int z) {
        RegionManager regions = regions(world);
        ProtectedRegion region = regions == null ? null : regions.getRegion(id);
        return region == null ? null : region.contains(x, y, z);
    }

    /** The names of the regions of this world, in order. */
    public static List<String> names(World world) {
        RegionManager regions = regions(world);
        List<String> names = new ArrayList<>(regions == null ? List.<String>of() : regions.getRegions().keySet());
        names.remove("__global__");
        java.util.Collections.sort(names);
        return names;
    }

    /** Takes away every region of this world whose name starts this way. */
    public static void release(World world, String prefix) {
        RegionManager regions = regions(world);
        if (regions == null) {
            return;
        }
        for (String id : List.copyOf(regions.getRegions().keySet())) {
            if (id.toLowerCase(Locale.ROOT).startsWith(prefix)) {
                regions.removeRegion(id);
            }
        }
    }

    /**
     * WorldGuard makes a folder of settings for every world it sees, and a match world is a new
     * one each time. The folders of match worlds that are gone are removed here; a folder is
     * only touched when its name starts the way a match world's does and no such world is loaded.
     */
    public static void tidy(String worldPrefix) {
        File worlds = new File(WorldGuardPlugin.inst().getDataFolder(), "worlds");
        File[] folders = worlds.listFiles(File::isDirectory);
        if (folders == null) {
            return;
        }
        for (File folder : folders) {
            String name = folder.getName();
            if (!name.toLowerCase(Locale.ROOT).startsWith(worldPrefix) || Bukkit.getWorld(name) != null) {
                continue;
            }
            try {
                Files.walkFileTree(folder.toPath(), new SimpleFileVisitor<>() {
                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                        Files.delete(file);
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult postVisitDirectory(Path dir, IOException failed) throws IOException {
                        Files.delete(dir);
                        return FileVisitResult.CONTINUE;
                    }
                });
            } catch (IOException ignored) {
                // Left for the next time.
            }
        }
    }
}
