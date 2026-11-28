package com.eldor.speedrunimpostor.game;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.util.Loot;
import org.bukkit.Material;
import org.bukkit.configuration.Configuration;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PiglinBarterEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Replaces what piglins hand back for a gold ingot with one fixed, configurable table, so every
 * match has the same odds whatever version the server runs. The default table is the one from
 * Java 1.16.1. Optionally guarantees ender pearls after a run of trades without any.
 */
public final class BarterManager implements Listener {

    /** One line of the table as shown by /impostor trades. */
    public record Line(String label, double chance, int hits) {
    }

    private final SpeedrunImpostorPlugin plugin;
    private final List<Loot> table = new ArrayList<>();
    private boolean enabled;
    private boolean matchOnly;
    private int pearlGuarantee;
    /** Trades since the last one that gave ender pearls. */
    private int dry;

    public BarterManager(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
        load();
    }

    public void load() {
        FileConfiguration c = plugin.getConfig();
        enabled = c.getBoolean("piglin-trades.enabled", true);
        matchOnly = c.getBoolean("piglin-trades.only-during-match", true);
        pearlGuarantee = Math.max(0, c.getInt("piglin-trades.pearl-guarantee", 0));
        table.clear();
        for (Map<?, ?> row : c.getMapList("piglin-trades.table")) {
            Loot entry = Loot.parse(row, "piglin-trades", plugin.getLogger());
            if (entry != null) {
                table.add(entry);
            }
        }
        if (enabled && table.isEmpty()) {
            plugin.getLogger().warning("piglin-trades.table has no usable lines; piglins keep their normal trades.");
        }
    }

    /** A new match starts its pearl guarantee from zero. */
    void reset() {
        dry = 0;
    }

    /** False when piglins are left with the game's own trades. */
    public boolean active() {
        return enabled && !table.isEmpty();
    }

    public boolean matchOnly() {
        return matchOnly;
    }

    public int pearlGuarantee() {
        return pearlGuarantee;
    }

    /**
     * The table with each line's chance. With {@code rolls} above zero that many trades are also
     * played out, pearl guarantee included, and each line says how often it came up.
     */
    public List<Line> lines(int rolls) {
        int total = 0;
        for (Loot loot : table) {
            total += loot.weight();
        }
        int[] hits = new int[table.size()];
        int streak = 0;
        for (int i = 0; i < rolls; i++) {
            Loot picked = pick(streak);
            streak = picked.material() == Material.ENDER_PEARL ? 0 : streak + 1;
            hits[table.indexOf(picked)]++;
        }
        List<Line> lines = new ArrayList<>();
        for (int i = 0; i < table.size(); i++) {
            lines.add(new Line(table.get(i).label(), 100.0 * table.get(i).weight() / total, hits[i]));
        }
        return lines;
    }

    /** Writes the table and pearl guarantee that ship with the plugin over the ones in config.yml. */
    public void restoreDefaults() {
        // What is on disk first, so that a change made in the settings menu is not written over.
        plugin.reloadConfig();
        FileConfiguration c = plugin.getConfig();
        Configuration defaults = c.getDefaults();
        if (defaults == null) {
            return;
        }
        c.set("piglin-trades.table", defaults.getMapList("piglin-trades.table"));
        c.set("piglin-trades.pearl-guarantee", defaults.getInt("piglin-trades.pearl-guarantee", 0));
        // The notes in the file describe the old table; bring those up to date as well.
        c.setComments("piglin-trades", defaults.getComments("piglin-trades"));
        c.setInlineComments("piglin-trades.pearl-guarantee", defaults.getInlineComments("piglin-trades.pearl-guarantee"));
        plugin.saveConfig();
        load();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBarter(PiglinBarterEvent event) {
        if (!active() || (matchOnly && !plugin.game().isActive())) {
            return;
        }
        Loot picked = pick(dry);
        if (picked.material() == Material.ENDER_PEARL) {
            dry = 0;
        } else {
            dry++;
        }
        event.getOutcome().clear();
        event.getOutcome().add(picked.roll());
    }

    private Loot pick(int tradesWithoutPearls) {
        if (pearlGuarantee > 0 && tradesWithoutPearls >= pearlGuarantee - 1) {
            for (Loot entry : table) {
                if (entry.material() == Material.ENDER_PEARL) {
                    return entry;
                }
            }
        }
        return Loot.pick(table);
    }
}
