package com.eldor.speedrunimpostor.gui;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.util.Text;
import com.eldor.speedrunimpostor.world.GameRoom;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The screen of the game room's lectern: what kind of match the next one is. A row for each
 * preset (lobby.game-room.presets), the chosen one in green, and a last row that switches the
 * Jester on and off. A click chooses; whoever may not choose still reads what each one is.
 */
public final class PresetMenu implements ClickMenu {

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
        GameRoom room = plugin.room();
        List<GameRoom.Preset> presets = room.presets();
        GameRoom.Preset chosen = room.preset();
        // Why this player cannot change anything right now, or null when they can.
        String lock = room.presetLock(player);
        PresetMenu menu = new PresetMenu();

        List<MenuLayouts.ModeRow> rows = new ArrayList<>();
        List<ItemStack> icons = new ArrayList<>();
        List<Runnable> clicks = new ArrayList<>();
        for (GameRoom.Preset preset : presets) {
            boolean selected = preset == chosen;
            List<String> lore = new ArrayList<>();
            for (String line : wrap(preset.about(), 38)) {
                lore.add("<gray>" + line);
            }
            lore.addAll(preset.changes());
            lore.add(selected ? "<green>This is what the next match is." : lock != null ? "<dark_gray>" + lock : "<yellow>Click to choose it for the next match.");
            icons.add(Icons.item(preset.icon(), Icons.line((selected ? "<green>" : "<white>") + "<name>", "name", preset.name()), Icons.lines(lore.toArray(new String[0]))));
            rows.add(new MenuLayouts.ModeRow(preset.name(), selected ? "next match" : "", MenuLayouts.GREEN, selected));
            clicks.add(selected ? null : () -> {
                room.choose(player, preset.id());
                open(plugin, player);
            });
        }
        // The Jester: on or off for every preset that deals roles at all.
        String fixed = room.jesterFixed();
        boolean jester = room.jesterOn();
        List<String> lore = new ArrayList<>(List.of("<gray>Plays as a crewmate, and wins alone,", "<gray>ending the match, if voted out.",
                "<gray>Only in a match of " + plugin.getConfig().getInt("roles.jester.min-players", 7) + " players or more."));
        lore.add(fixed != null ? "<dark_gray>" + fixed : lock != null ? "<dark_gray>" + lock : jester ? "<yellow>Click to switch the Jester off." : "<yellow>Click to switch the Jester on.");
        icons.add(Icons.item(Material.CARVED_PUMPKIN, Icons.line((jester ? "<light_purple>" : "<gray>") + "Jester: " + (jester ? "on" : "off")), Icons.lines(lore.toArray(new String[0]))));
        rows.add(new MenuLayouts.ModeRow("Jester", fixed != null ? "not in this one" : jester ? "on" : "off",
                fixed != null ? MenuLayouts.FAINT : jester ? MenuLayouts.GREEN : MenuLayouts.RED, false));
        clicks.add(fixed != null ? null : () -> {
            room.toggleJester(player);
            open(plugin, player);
        });

        if (plugin.pack().has(player) && rows.size() <= 6) {
            menu.inventory = Bukkit.createInventory(menu, rows.size() <= 4 ? 36 : 54, Icons.title(MenuLayouts.modes(plugin.pack().font(), rows)));
            for (int row = 0; row < rows.size(); row++) {
                ItemStack icon = icons.get(row);
                ItemStack filler = Icons.filler(true, icon.getItemMeta().customName(), icon.getItemMeta().lore());
                for (int col = 0; col < 9; col++) {
                    menu.put(MenuLayouts.slot(row, col), col == 0 ? icon : filler, clicks.get(row));
                }
            }
        } else {
            // The plain grid: the presets side by side, the Jester under them.
            menu.inventory = Bukkit.createInventory(menu, 27, Text.mm("<dark_aqua>The next match"));
            for (int i = 0; i < rows.size() - 1 && i < 7; i++) {
                menu.put(10 + i, icons.get(i), clicks.get(i));
            }
            menu.put(22, icons.get(icons.size() - 1), clicks.get(clicks.size() - 1));
        }
        player.openInventory(menu.inventory);
    }

    private void put(int slot, ItemStack item, Runnable click) {
        inventory.setItem(slot, item);
        if (click != null) {
            actions.put(slot, click);
        }
    }

    /** A line of text broken into lines of about this many letters, at the spaces. */
    private static List<String> wrap(String text, int width) {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.trim().split("\\s+")) {
            if (line.length() > 0 && line.length() + 1 + word.length() > width) {
                lines.add(line.toString());
                line.setLength(0);
            }
            line.append(line.length() == 0 ? "" : " ").append(word);
        }
        if (line.length() > 0) {
            lines.add(line.toString());
        }
        return lines;
    }
}
