package com.eldor.speedrunimpostor.gui;

import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.InventoryHolder;

/** A menu whose slots run an action when clicked. Nothing can be taken out of it. */
public interface ClickMenu extends InventoryHolder {

    /** What clicking this slot does, or null. */
    Runnable actionAt(int slot);

    /** The same for a menu where a left-click, a right-click and the drop key do different things. */
    default Runnable actionAt(int slot, ClickType click, Player player) {
        return actionAt(slot);
    }
}
