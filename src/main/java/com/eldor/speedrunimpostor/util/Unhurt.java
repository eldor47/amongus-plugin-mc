package com.eldor.speedrunimpostor.util;

import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

/**
 * Keeps a player from harm for a moment (an ejection flight, the win scene) in a way that cannot
 * be left behind. The game saves "cannot be hurt" with the player, so a player who leaves or loses
 * the connection while kept from harm would come back unable to take damage for good. A mark saved
 * with them says the plugin did it, and it is undone when they join again.
 */
public final class Unhurt {

    private Unhurt() {
    }

    private static NamespacedKey key(Plugin plugin) {
        return new NamespacedKey(plugin, "kept-from-harm");
    }

    /** Nothing hurts the player until {@link #release}. */
    public static void keep(Plugin plugin, Player player) {
        player.setInvulnerable(true);
        player.getPersistentDataContainer().set(key(plugin), PersistentDataType.BYTE, (byte) 1);
    }

    /** Ends what {@link #keep} began. stillInvulnerable is what the player was before it. */
    public static void release(Plugin plugin, Player player, boolean stillInvulnerable) {
        player.setInvulnerable(stillInvulnerable);
        player.getPersistentDataContainer().remove(key(plugin));
    }

    /** On joining: a player who left while kept from harm can be hurt again. */
    public static void joined(Plugin plugin, Player player) {
        if (player.getPersistentDataContainer().has(key(plugin), PersistentDataType.BYTE)) {
            release(plugin, player, false);
        }
    }
}
