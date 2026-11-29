package com.eldor.speedrunimpostor.game;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.hud.Sfx;
import com.eldor.speedrunimpostor.game.GameManager.Cause;
import com.eldor.speedrunimpostor.util.Text;
import com.eldor.speedrunimpostor.util.Teleports;
import net.kyori.adventure.title.Title;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;

import java.time.Duration;

/**
 * Handles eliminated players. Ghosts are put in spectator mode and flagged in their persistent
 * data, so they can be restored to survival even after a restart or crash.
 */
public final class GhostManager {

    private final SpeedrunImpostorPlugin plugin;
    private final NamespacedKey ghostKey;

    public GhostManager(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
        this.ghostKey = new NamespacedKey(plugin, "ghost");
    }

    public boolean isFlagged(Player player) {
        return player.getPersistentDataContainer().has(ghostKey, PersistentDataType.BYTE);
    }

    public void clearFlag(Player player) {
        player.getPersistentDataContainer().remove(ghostKey);
    }

    private void flag(Player player) {
        player.getPersistentDataContainer().set(ghostKey, PersistentDataType.BYTE, (byte) 1);
    }

    /** Turns an eliminated participant into a ghost, dropping their items so progression is not lost. */
    public void makeGhost(Player player, Location dropAt, Cause cause) {
        flag(player);
        player.closeInventory();
        player.leaveVehicle();
        if (plugin.settings().dropInventory && dropAt != null && dropAt.getWorld() != null) {
            ItemStack cursor = player.getItemOnCursor();
            if (!cursor.isEmpty() && !plugin.tablet().isTablet(cursor) && !plugin.compass().isCompass(cursor) && !plugin.roles().isRoleItem(cursor)) {
                plugin.tasks().stats().markHanded(dropAt.getWorld().dropItemNaturally(dropAt, cursor));
                player.setItemOnCursor(null);
            }
            for (ItemStack item : player.getInventory().getContents()) {
                if (item != null && !item.isEmpty() && !plugin.tablet().isTablet(item) && !plugin.compass().isCompass(item) && !plugin.roles().isRoleItem(item)) {
                    plugin.tasks().stats().markHanded(dropAt.getWorld().dropItemNaturally(dropAt, item));
                }
            }
            player.getInventory().clear();
        }
        for (PotionEffect effect : player.getActivePotionEffects()) {
            player.removePotionEffect(effect.getType());
        }
        player.setFireTicks(0);
        player.setGameMode(GameMode.SPECTATOR);

        String headline = switch (cause) {
            case KILLED -> "<red><bold>YOU HAVE BEEN ELIMINATED";
            case EJECTED -> "<red><bold>YOU WERE VOTED OUT";
            case DISCONNECTED -> "<red><bold>YOU WERE REMOVED";
            case SABOTAGED -> "<red><bold>THE SABOTAGE GOT YOU";
        };
        player.showTitle(Title.title(Text.mm(headline), Text.mm("<gray>You are now a ghost."),
                Title.Times.times(Duration.ofMillis(200), Duration.ofSeconds(4), Duration.ofMillis(800))));
        player.sendMessage(Text.mm(headline));
        player.sendMessage(Text.mm("<gray>You are now a ghost. You cannot communicate with living players, vote, or interact with the game. You may watch the rest of the match."));
        player.sendMessage(Text.mm("<gray>To jump to a player, type <white>/spectate</white> and click a name, or press a number key and pick a head."));
        if (cause == Cause.KILLED) {
            Sfx.KILLED.play(plugin, player);
        }
        // A ghost is not on anybody's locator bar.
        plugin.faces().refresh(player);
    }

    /** Someone who joined mid-match and is not part of it: they may only watch. */
    public void makeObserver(Player player) {
        flag(player);
        player.setGameMode(GameMode.SPECTATOR);
        plugin.faces().refresh(player);
        player.sendMessage(Text.prefixed("<gray>A match is in progress. You are spectating until it ends. <white>/spectate</white> jumps to a player."));
    }

    /** Puts a ghost back into survival at world spawn. */
    public void restore(Player player) {
        clearFlag(player);
        plugin.faces().refresh(player);
        if (player.getGameMode() == GameMode.SPECTATOR) {
            player.setSpectatorTarget(null);
            Teleports.go(plugin, player, plugin.worlds().spawnPoint(plugin.worlds().lobby()));
            player.setGameMode(GameMode.SURVIVAL);
            player.setFallDistance(0f);
            player.sendMessage(Text.prefixed("<green>You are back in survival mode."));
        }
    }
}
