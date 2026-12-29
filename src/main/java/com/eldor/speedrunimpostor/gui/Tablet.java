package com.eldor.speedrunimpostor.gui;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.game.GameManager;
import com.eldor.speedrunimpostor.game.MeetingManager;
import com.eldor.speedrunimpostor.game.PlayerData;
import com.eldor.speedrunimpostor.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.components.CustomModelDataComponent;
import org.bukkit.persistence.PersistentDataType;

import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The tablet: an item every living player carries during a match. Right-clicking it opens
 * the tasks menu, or the ballot while voting is open. Sneaking while right-clicking presses
 * the button of the player's role instead, for a role that has one. It cannot be dropped,
 * stored, crafted with or lost on death, and it is taken away when the match ends.
 */
public final class Tablet implements Listener {

    /**
     * The item underneath. A knowledge book has no crafting use and no right-click action
     * once its use is cancelled, and players without the resource pack still see a book.
     */
    public static final Material BASE = Material.KNOWLEDGE_BOOK;
    /** Tells the resource pack to draw the tablet instead of the book. */
    public static final String MODEL_FLAG = "speedrunimpostor:tablet";

    private final SpeedrunImpostorPlugin plugin;
    private final NamespacedKey key;
    /** Right-click fires once per hand; this keeps one click from opening the menu twice. */
    private final Map<UUID, Integer> lastOpened = new HashMap<>();

    public Tablet(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "tablet");
    }

    public ItemStack create() {
        ItemStack item = new ItemStack(BASE);
        ItemMeta meta = item.getItemMeta();
        meta.customName(Icons.line("<aqua>" + plugin.settings().tabletName));
        meta.lore(Icons.lines("<gray>Right-click to see your tasks.", "<gray>While voting is open it brings up the ballot."));
        meta.setMaxStackSize(1);
        CustomModelDataComponent model = meta.getCustomModelDataComponent();
        model.setStrings(List.of(MODEL_FLAG));
        meta.setCustomModelDataComponent(model);
        meta.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }

    public boolean isTablet(ItemStack item) {
        return item != null && item.getType() == BASE && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(key, PersistentDataType.BYTE);
    }

    /** The tablet, the structure compass, a role's own item or a lobby runner's way back: things a player is not to lose or put away. */
    public boolean locked(ItemStack item) {
        return isTablet(item) || plugin.compass().isCompass(item) || plugin.roles().isRoleItem(item)
                || (plugin.courses() != null && plugin.courses().isBackItem(item))
                || (plugin.tasks() != null && plugin.tasks().errands().isDisk(item));
    }

    /** True when this player should be carrying a tablet right now. */
    private boolean entitled(Player player) {
        GameManager game = plugin.game();
        return plugin.settings().tabletEnabled && (game.isRunning() || game.inMeeting())
                && game.isLiving(player.getUniqueId())
                // Someone waiting to respawn is a spectator for a few seconds and keeps theirs.
                && (player.getGameMode() != GameMode.SPECTATOR || plugin.checkpoints().isWaiting(player));
    }

    /** Gives, keeps or removes the tablet so the player has exactly what they should have. */
    public void sync(Player player) {
        PlayerInventory inventory = player.getInventory();
        boolean keep = entitled(player);
        boolean found = false;
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            if (isTablet(inventory.getItem(slot))) {
                if (keep && !found) {
                    found = true;
                } else {
                    inventory.setItem(slot, null);
                }
            }
        }
        if (isTablet(player.getItemOnCursor())) {
            if (keep && !found) {
                found = true;
            } else {
                player.setItemOnCursor(null);
            }
        }
        if (keep && !found) {
            int preferred = plugin.settings().tabletSlot;
            ItemStack there = inventory.getItem(preferred);
            if (there == null || there.isEmpty()) {
                inventory.setItem(preferred, create());
            } else {
                // No room right now: the next sync tries again.
                inventory.addItem(create());
            }
        }
    }

    public void syncAll() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            sync(player);
        }
    }

    /** Opens whichever menu fits the moment. */
    public void open(Player player) {
        GameManager game = plugin.game();
        PlayerData pd = game.get(player);
        if (pd == null || !(game.isRunning() || game.inMeeting())) {
            player.sendMessage(Text.prefixed("<gray>There is no match in progress."));
            return;
        }
        MeetingManager meetings = plugin.meetings();
        if (pd.alive && meetings.votingOpen() && !meetings.hasVoted(player.getUniqueId())) {
            meetings.openVoteMenu(player);
        } else {
            TaskMenu.open(plugin, player);
        }
    }

    private void use(Player player) {
        int now = Bukkit.getCurrentTick();
        Integer last = lastOpened.put(player.getUniqueId(), now);
        if (last == null || now - last > 3) {
            // Sneaking, a player whose role has a button presses it without the tablet opening.
            if (player.isSneaking() && plugin.roles().quickUse(player)) {
                return;
            }
            open(player);
        }
    }

    // ------------------------------------------------------------------ using it

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        Player player = event.getPlayer();
        if (event.getHand() == EquipmentSlot.OFF_HAND && plugin.compass().mainHandClaimsClick(event)) return;
        // Like the compass, the tablet has no vanilla air-use action. A client
        // can send a second packet for offhand food after the main-hand click.
        boolean offhandFallback = event.getHand() == EquipmentSlot.OFF_HAND
                && isTablet(player.getInventory().getItemInMainHand());
        if (!isTablet(event.getItem()) && !offhandFallback) return;
        // Cancelling also stops the block behind the click (a chest, a door).
        event.setCancelled(true);
        if ((offhandFallback || event.getHand() == EquipmentSlot.HAND)
                && player.hasActiveItem() && player.getActiveItemHand() == EquipmentSlot.OFF_HAND) {
            player.clearActiveItem();
        }
        if (!offhandFallback) use(player);
    }

    /** Stops the tablet going into item frames, allays and the like; the click opens the menu instead. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        Player player = event.getPlayer();
        ItemStack held = event.getHand() == EquipmentSlot.OFF_HAND
                ? player.getInventory().getItemInOffHand() : player.getInventory().getItemInMainHand();
        boolean offhandFallback = event.getHand() == EquipmentSlot.OFF_HAND
                && isTablet(player.getInventory().getItemInMainHand());
        if ((!isTablet(held) && !offhandFallback) || plugin.isOurs(event.getRightClicked())) {
            return;
        }
        event.setCancelled(true);
        if (!offhandFallback) use(player);
    }

    @EventHandler(ignoreCancelled = true)
    public void onArmorStand(PlayerArmorStandManipulateEvent event) {
        if (locked(event.getPlayerItem())) {
            event.setCancelled(true);
        }
    }

    // ------------------------------------------------------------------ keeping it

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (locked(event.getItemDrop().getItemStack())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        PlayerInventory inventory = player.getInventory();
        boolean involved = locked(event.getCurrentItem()) || locked(event.getCursor())
                || (event.getClick() == ClickType.NUMBER_KEY && locked(inventory.getItem(event.getHotbarButton())))
                || (event.getClick() == ClickType.SWAP_OFFHAND && locked(inventory.getItemInOffHand()));
        if (!involved) {
            return;
        }
        // It may be moved between the player's own slots, whatever screen is open (their inventory,
        // a crafting table, a chest), and nothing else: not into the other half of the screen, not
        // out of the window.
        boolean ownScreen = event.getView().getTopInventory().getType() == InventoryType.CRAFTING;
        boolean ownSlot = event.getClickedInventory() == inventory
                && (event.getSlotType() == InventoryType.SlotType.CONTAINER || event.getSlotType() == InventoryType.SlotType.QUICKBAR);
        boolean dropping = event.getClick() == ClickType.DROP || event.getClick() == ClickType.CONTROL_DROP;
        // A shift-click sends the item to the other half of the screen. With the player's own
        // inventory open that is still one of their slots; with a chest or a table open it is not.
        boolean leaving = !ownScreen && event.getClick().isShiftClick();
        if (!ownSlot || dropping || leaving) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrag(InventoryDragEvent event) {
        if (!locked(event.getOldCursor())) {
            return;
        }
        int topSize = event.getView().getTopInventory().getSize();
        if (event.getRawSlots().stream().anyMatch(slot -> slot < topSize)) {
            event.setCancelled(true);
        }
    }

    /**
     * The recipe book fills a crafting grid without a click, and a compass is an ingredient (of a
     * map). Nothing can be made out of one of these: the grid hands it back when the screen closes.
     */
    @EventHandler
    public void onPrepareCraft(PrepareItemCraftEvent event) {
        for (ItemStack item : event.getInventory().getMatrix()) {
            if (locked(item)) {
                event.getInventory().setResult(null);
                return;
            }
        }
    }

    /** An ordinary death (lava, mobs, a fall) respawns the player; the tablet comes back with them. */
    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        boolean dropped = false;
        for (Iterator<ItemStack> drops = event.getDrops().iterator(); drops.hasNext(); ) {
            if (isTablet(drops.next())) {
                drops.remove();
                dropped = true;
            }
        }
        if (dropped && entitled(event.getPlayer())) {
            event.getItemsToKeep().add(create());
        }
    }
}
