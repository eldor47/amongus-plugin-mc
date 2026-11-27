package com.eldor.speedrunimpostor.gui;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.game.PlayerData;
import com.eldor.speedrunimpostor.game.Sites;
import com.eldor.speedrunimpostor.game.TaskManager.PlayerTask;
import com.eldor.speedrunimpostor.game.TaskManager.TaskDef;
import com.eldor.speedrunimpostor.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The sites in the dimension the player is in, nearest first: what each one is, where it is and
 * which of the player's tasks are done there. Everyone sees the same list, so a player who says
 * where they were can be checked.
 */
public final class SitesMenu implements ClickMenu {

    private static final int SITE_SLOTS = 18;
    private static final int BOUNTY_SLOT = 22;
    private static final int BACK_SLOT = 26;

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
        Sites sites = plugin.tasks().sites();
        if (!plugin.game().isActive()) {
            player.sendMessage(Text.prefixed("<gray>There is no match in progress."));
            return;
        }
        if (!sites.enabled()) {
            player.sendMessage(Text.prefixed("<gray>Sites are switched off on this server."));
            return;
        }
        SitesMenu menu = new SitesMenu();
        menu.inventory = Bukkit.createInventory(menu, 27, Text.mm("<dark_aqua>Sites"));
        PlayerData pd = plugin.game().get(player);

        List<Sites.Site> near = sites.sitesIn(player.getLocation());
        for (int i = 0; i < near.size() && i < SITE_SLOTS; i++) {
            Sites.Site site = near.get(i);
            List<Component> lore = new ArrayList<>();
            lore.add(Icons.line("<gray>At <white><coords>", "coords", site.coords()));
            lore.add(Icons.line("<dark_gray><away>", "away", Sites.away(player.getLocation(), site)));
            lore.add(Icons.line("<gray>" + about(site.kind)));
            if (pd != null && pd.alive) {
                for (PlayerTask task : pd.tasks) {
                    if (task.site == site) {
                        lore.add(Icons.line("<green>Your task here: <white><task>", "task", task.def.name));
                    }
                }
            }
            if (site.kind == Sites.Kind.PARKOUR && pd != null && pd.alive && sites.parkour().teleports()) {
                boolean there = sites.parkour().visiting(player);
                boolean mine = pd.tasks.stream().anyMatch(task -> task.site == site);
                String refusal = there ? null : sites.parkour().refusal(player);
                if (there) {
                    lore.add(Icons.line("<green>Click to be taken back where you came from."));
                } else if (refusal == null) {
                    lore.add(Icons.line("<green>Click to be taken there. <gray>You are taken back afterwards."));
                    lore.add(Icons.line("<dark_gray>Stand still until it happens."));
                } else if (mine) {
                    lore.add(Icons.line(refusal));
                } else {
                    lore.add(Icons.line("<dark_gray>With a task here you can be taken there and back."));
                }
                if (there || refusal == null) {
                    menu.actions.put(i, () -> {
                        player.closeInventory();
                        sites.parkour().command(player, new String[0]);
                    });
                }
            }
            menu.inventory.setItem(i, Icons.item(site.kind.icon, Icons.line(site.kind.color + "<title>", "title", site.kind.title), lore));
        }
        if (near.isEmpty()) {
            menu.inventory.setItem(4, Icons.item(Material.PAPER, Icons.line("<gray>No sites here yet"),
                    Icons.lines("<gray>A set of sites is placed around wherever", "<gray>the run gets to. Look again in a moment.")));
        }

        TaskDef bounty = plugin.tasks().bounties().openBounty();
        Sites.Site den = plugin.tasks().bounties().openDen();
        if (bounty != null && den != null) {
            menu.inventory.setItem(BOUNTY_SLOT, Icons.item(bounty.icon(), Icons.line("<gold>Open bounty: <white><title>", "title", bounty.title),
                    Icons.lines("<gray>At the Bounty Den, <white>" + den.coords(),
                            "<dark_gray>" + Sites.away(player.getLocation(), den),
                            "<gray>The first to kill it takes what it pays.",
                            "<gray>It stands for another <white>" + Text.time(plugin.tasks().bounties().openLeft()) + "<gray>.")));
        }
        if (pd != null) {
            menu.inventory.setItem(BACK_SLOT, Icons.item(Material.ARROW, Icons.line("<white>Back to the tasks"),
                    Icons.lines("<gray>Every site has a name floating over it", "<gray>and a column of light above that.")));
            menu.actions.put(BACK_SLOT, () -> TaskMenu.open(plugin, player));
        }
        player.openInventory(menu.inventory);
    }

    /** One line on what is done at a site of this kind. */
    public static String about(Sites.Kind kind) {
        return switch (kind) {
            case DEPOT -> "Bring what a task asks for and right-click the barrel.";
            case FIRE -> "Light it with flint and steel. Its smoke shows from far off.";
            case DIG -> "Dig down to the buried cache and open it.";
            case DEN -> "A bounty waits here for whoever is sent to kill it.";
            case PARKOUR -> "Step on the start plate, then reach the finish plate.";
        };
    }
}
