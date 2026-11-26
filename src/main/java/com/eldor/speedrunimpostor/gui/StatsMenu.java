package com.eldor.speedrunimpostor.gui;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.game.MatchStats;
import com.eldor.speedrunimpostor.game.MatchStats.Entry;
import com.eldor.speedrunimpostor.game.MatchStats.Stat;
import com.eldor.speedrunimpostor.game.PlayerData;
import com.eldor.speedrunimpostor.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Everyone's numbers for the match, for anyone to look at: one item for each stat, listing
 * every player's number, and one head for each player, listing all of theirs. The clues the
 * crew earns are about these numbers.
 */
public final class StatsMenu implements ClickMenu {

    /** Three rows of stats on top, two rows of players at the bottom. */
    private static final int STAT_SLOTS = 27;
    private static final int PLAYER_FIRST = 36;
    private static final int BACK_SLOT = 31;

    private Inventory inventory;
    private final Map<Integer, Runnable> actions = new HashMap<>();

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    @Override
    public Runnable actionAt(int slot) {
        return actions.get(slot);
    }

    public static void open(SpeedrunImpostorPlugin plugin, Player player) {
        MatchStats stats = plugin.tasks().stats();
        if (!plugin.game().isActive()) {
            player.sendMessage(Text.prefixed("<gray>There is no match in progress."));
            return;
        }
        if (!stats.enabled()) {
            player.sendMessage(Text.prefixed("<gray>Player stats are switched off on this server."));
            return;
        }
        StatsMenu menu = new StatsMenu();
        menu.inventory = Bukkit.createInventory(menu, 54, Text.mm("<dark_aqua>Player stats"));

        List<Stat> columns = stats.stats();
        for (int i = 0; i < columns.size() && i < STAT_SLOTS; i++) {
            Stat stat = columns.get(i);
            List<Component> lore = new ArrayList<>();
            for (Entry entry : stats.column(stat)) {
                lore.add(playerLine(entry.player(), entry.value(), entry.player().id.equals(player.getUniqueId())));
            }
            menu.inventory.setItem(i, Icons.item(stat.icon(), Icons.line("<aqua><name>", "name", stat.name), lore));
        }

        List<PlayerData> players = new ArrayList<>(plugin.game().participants());
        players.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
        for (int i = 0; i < players.size() && PLAYER_FIRST + i < 54; i++) {
            PlayerData pd = players.get(i);
            boolean gone = !pd.alive && pd.deathPublic;
            List<Component> lore = new ArrayList<>();
            if (gone) {
                lore.add(Icons.line("<dark_gray>Eliminated. These are the numbers they left with."));
            }
            for (Stat stat : columns) {
                int value = stats.value(pd.id, stat);
                lore.add(Icons.line("<gray><name>: " + (value > 0 ? "<white>" : "<dark_gray>") + value, "name", stat.name));
            }
            ItemStack head = Icons.item(Material.PLAYER_HEAD, Icons.line((gone ? "<gray>" : "<yellow>") + "<name>", "name", pd.name), lore);
            Player online = pd.player();
            if (online != null && head.getItemMeta() instanceof SkullMeta skull) {
                // Their own face, whatever they are disguised as right now.
                skull.setPlayerProfile(plugin.disguises().realProfile(online));
                head.setItemMeta(skull);
            }
            menu.inventory.setItem(PLAYER_FIRST + i, head);
        }

        if (plugin.game().get(player) != null) {
            menu.inventory.setItem(BACK_SLOT, Icons.item(Material.ARROW, Icons.line("<white>Back to the tasks"),
                    Icons.lines("<gray>Hover over a stat for everyone's number,", "<gray>or over a player for all of theirs.")));
            menu.actions.put(BACK_SLOT, () -> TaskMenu.open(plugin, player));
        }
        player.openInventory(menu.inventory);
    }

    private static Component playerLine(PlayerData pd, int value, boolean self) {
        boolean gone = !pd.alive && pd.deathPublic;
        String name = gone ? "<dark_gray><st><name></st>" : self ? "<aqua><name>" : "<gray><name>";
        return Icons.line(name + " " + (value > 0 ? "<white>" : "<dark_gray>") + value, "name", pd.name);
    }
}
