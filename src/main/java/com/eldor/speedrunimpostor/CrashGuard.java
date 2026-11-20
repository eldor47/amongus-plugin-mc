package com.eldor.speedrunimpostor;

import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.List;

/**
 * Remembers that a match is running and which blocks it changed, so that a match cut short by a
 * crash or restart is cleanly aborted on the next startup instead of leaving debris behind.
 */
public final class CrashGuard {

    private final SpeedrunImpostorPlugin plugin;
    private final File file;

    public CrashGuard(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "active-match.yml");
    }

    /** Each entry is "world;x;y;z;original block data". */
    public void write(List<String> changedBlocks) {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("blocks", changedBlocks);
        try {
            yaml.save(file);
        } catch (IOException e) {
            plugin.getLogger().warning("Could not write " + file.getName() + ": " + e.getMessage());
        }
    }

    public void clear() {
        if (file.exists() && !file.delete()) {
            plugin.getLogger().warning("Could not delete " + file.getName());
        }
    }

    /** Called on startup. Undoes whatever an interrupted match left in the world. */
    public void recover() {
        if (!file.exists()) {
            return;
        }
        plugin.getLogger().warning("The previous match did not end cleanly (crash or restart). Aborting it and cleaning up.");
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        int restored = 0;
        for (String entry : yaml.getStringList("blocks")) {
            String[] parts = entry.split(";", 5);
            if (parts.length != 5) {
                continue;
            }
            World world = Bukkit.getWorld(parts[0]);
            if (world == null) {
                continue;
            }
            try {
                world.getBlockAt(Integer.parseInt(parts[1]), Integer.parseInt(parts[2]), Integer.parseInt(parts[3]))
                        .setBlockData(Bukkit.createBlockData(parts[4]), false);
                restored++;
            } catch (IllegalArgumentException e) {
                plugin.getLogger().warning("Could not restore block '" + entry + "': " + e.getMessage());
            }
        }
        if (Bukkit.getServerTickManager().isFrozen()) {
            Bukkit.getServerTickManager().setFrozen(false);
        }
        plugin.getLogger().info("Cleanup done: restored " + restored + " block(s). Eliminated players return to survival when they rejoin.");
        clear();
    }
}
