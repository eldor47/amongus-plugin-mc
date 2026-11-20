package com.eldor.speedrunimpostor.gui;

import org.bukkit.inventory.InventoryHolder;

/** A menu whose slots run an action when clicked. Nothing can be taken out of it. */
public interface ClickMenu extends InventoryHolder {

    /** What clicking this slot does, or null. */
    Runnable actionAt(int slot);
}
