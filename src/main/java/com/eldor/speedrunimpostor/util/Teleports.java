package com.eldor.speedrunimpostor.util;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/** Moving a player, whatever they are doing at that moment. */
public final class Teleports {
    private Teleports() {
    }

    /**
     * Teleports the player. Someone asleep in a bed is only woken by the server's teleport, not
     * moved, so they are woken first. Should the server still refuse, it is tried once more on
     * the next tick, and the console is told if that fails too.
     */
    public static void go(Plugin plugin, Player player, Location to) {
        if (player.isSleeping()) {
            player.wakeup(false);
        }
        if (player.teleport(to)) {
            return;
        }
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline() && !player.teleport(to)) {
                plugin.getLogger().warning("Could not move " + player.getName() + " to "
                        + (to.getWorld() == null ? "?" : to.getWorld().getName()) + " " + to.getBlockX() + " " + to.getBlockY() + " "
                        + to.getBlockZ() + ": the server refused the teleport" + (player.isDead() ? " (the player is dead)." : "."));
            }
        });
    }
}
