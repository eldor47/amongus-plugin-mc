package com.eldor.speedrunimpostor.gui;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.game.BodyManager;
import com.eldor.speedrunimpostor.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * "Are you sure?" before calling an emergency meeting, so a stray click cannot spend the call,
 * and before an impostor reports a body, so a click through a wall does not start a meeting.
 */
public final class ConfirmMenu implements ClickMenu {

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

    /** Asks the player to confirm an emergency meeting, or tells them why they cannot call one. */
    public static void openMeeting(SpeedrunImpostorPlugin plugin, Player player) {
        String refusal = plugin.meetings().emergencyRefusal(player, true);
        if (refusal != null) {
            player.closeInventory();
            player.sendMessage(Text.prefixed(refusal));
            return;
        }
        int left = plugin.meetings().callsLeft(player);
        boolean personal = plugin.settings().meetingsPerPlayer > 0;
        String note = personal
                ? (left == 1 ? "This is your only call left." : "You have " + left + " calls left.")
                : (left == 1 ? "The crew's last meeting." : "The crew has " + left + " left.");
        Runnable yes = () -> {
            player.closeInventory();
            plugin.meetings().callEmergency(player, true);
        };
        Runnable no = player::closeInventory;

        ConfirmMenu menu = new ConfirmMenu();
        Component yesName = Icons.line("<red>Call the meeting");
        List<Component> yesLore = Icons.lines("<gray>Everyone alive is pulled into a meeting now.", "<gray>" + note);
        Component noName = Icons.line("<white>Cancel");
        List<Component> noLore = Icons.lines("<gray>Go back without calling one.");
        if (plugin.pack().has(player)) {
            menu.inventory = Bukkit.createInventory(menu, 36, Icons.title(MenuLayouts.confirm(plugin.pack().font(),
                    "Emergency meeting", "Stop the run for a meeting?", "Call the meeting", "Cancel", note)));
            menu.row(MenuLayouts.CONFIRM_YES_ROW, Icons.item(Material.BELL, yesName, yesLore), yes);
            menu.row(MenuLayouts.CONFIRM_NO_ROW, Icons.item(Material.BARRIER, noName, noLore), no);
        } else {
            menu.inventory = Bukkit.createInventory(menu, 27, Text.mm("<dark_red>Call an emergency meeting?"));
            menu.inventory.setItem(11, Icons.item(Material.BELL, yesName, yesLore));
            menu.actions.put(11, yes);
            menu.inventory.setItem(15, Icons.item(Material.BARRIER, noName, noLore));
            menu.actions.put(15, no);
        }
        player.openInventory(menu.inventory);
    }

    /** Asks an impostor whether they really mean to report this body. */
    public static void openReport(SpeedrunImpostorPlugin plugin, Player player, BodyManager.Body body) {
        String note = "Everyone alive is pulled into a meeting.";
        Runnable yes = () -> {
            player.closeInventory();
            // Things may have moved on while the question was open.
            if (!plugin.bodies().present(body) || !plugin.game().isRunning() || !plugin.game().isLiving(player.getUniqueId())) {
                player.sendMessage(Text.prefixed("<gray>That body can no longer be reported."));
                return;
            }
            plugin.meetings().report(player, body);
        };
        Runnable no = player::closeInventory;

        ConfirmMenu menu = new ConfirmMenu();
        Component yesName = Icons.line("<red>Report the body");
        List<Component> yesLore = Icons.lines("<gray>" + note);
        Component noName = Icons.line("<white>Cancel");
        List<Component> noLore = Icons.lines("<gray>Leave it where it is.");
        if (plugin.pack().has(player)) {
            menu.inventory = Bukkit.createInventory(menu, 36, Icons.title(MenuLayouts.confirm(plugin.pack().font(),
                    "Report body", "Report " + body.name + "'s body?", "Report the body", "Cancel", note)));
            menu.row(MenuLayouts.CONFIRM_YES_ROW, Icons.item(Material.REDSTONE, yesName, yesLore), yes);
            menu.row(MenuLayouts.CONFIRM_NO_ROW, Icons.item(Material.BARRIER, noName, noLore), no);
        } else {
            menu.inventory = Bukkit.createInventory(menu, 27, Text.mm("<dark_red>Report <name>'s body?", "name", body.name));
            menu.inventory.setItem(11, Icons.item(Material.REDSTONE, yesName, yesLore));
            menu.actions.put(11, yes);
            menu.inventory.setItem(15, Icons.item(Material.BARRIER, noName, noLore));
            menu.actions.put(15, no);
        }
        player.openInventory(menu.inventory);
    }

    /** One answer across a whole row: the icon first, then invisible items carrying the same tooltip. */
    private void row(int row, ItemStack icon, Runnable action) {
        ItemStack filler = Icons.filler(true, icon.getItemMeta().customName(), icon.getItemMeta().lore());
        for (int col = 0; col < 9; col++) {
            int slot = MenuLayouts.slot(row, col);
            inventory.setItem(slot, col == 0 ? icon : filler);
            actions.put(slot, action);
        }
    }
}
