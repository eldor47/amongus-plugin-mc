package com.eldor.speedrunimpostor.gui;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.components.EquippableComponent;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Hats for the lobby (hats.enabled): everyone standing in the lobby world outside a match wears
 * one, and a right-click on the hat station, a few blocks of the lobby build, opens a screen to
 * pick another. A hat is an ordinary item with a model from a resource pack, worn on the head
 * and bound there, so it cannot be taken off or dropped. In a match nobody wears one: the head
 * is for a helmet there, and a hat would tell a disguised impostor from the player they copy.
 *
 * <p>The hats are a list in the config, so more can be added without touching the plugin.
 */
public final class HatStation implements Listener {

    /** One hat that can be worn. */
    private record Hat(String id, String name, String color, NamespacedKey model, boolean handedOut, ItemStack item) {
    }

    /** The screen of hats. */
    private static final class Menu implements ClickMenu {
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
    }

    private final SpeedrunImpostorPlugin plugin;
    /** On a hat item: which hat it is. On a player: the hat they picked. */
    private final NamespacedKey key;
    private final List<Hat> hats = new ArrayList<>();
    private final Set<NamespacedKey> models = new HashSet<>();
    private boolean enabled;
    private String worldName = "";
    private final int[] from = new int[3];
    private final int[] to = new int[3];
    /** Whose turn the next hat is, for players who have not picked one. */
    private int next;

    public HatStation(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "hat");
        load();
        Bukkit.getScheduler().runTaskTimer(plugin, this::syncAll, 40L, 20L);
    }

    /** Reads the hats section of the config. */
    public void load() {
        hats.clear();
        models.clear();
        ConfigurationSection c = plugin.getConfig();
        enabled = c.getBoolean("hats.enabled", false);
        worldName = c.getString("hats.world", "");
        int[] a = corner(c.get("hats.station.from"), new int[] {-31, 74, -7});
        int[] b = corner(c.get("hats.station.to"), new int[] {-30, 76, -6});
        for (int i = 0; i < 3; i++) {
            from[i] = Math.min(a[i], b[i]);
            to[i] = Math.max(a[i], b[i]);
        }
        Set<String> seen = new HashSet<>();
        for (Map<?, ?> entry : c.getMapList("hats.list")) {
            Object id = entry.get("id");
            Object model = entry.get("model");
            NamespacedKey modelKey = model == null ? null : NamespacedKey.fromString(String.valueOf(model).toLowerCase(Locale.ROOT));
            if (id == null || modelKey == null || !seen.add(String.valueOf(id))) {
                plugin.getLogger().warning("hats.list: an entry needs an id of its own and a model such as space:crewmate_red; left out: " + entry);
                continue;
            }
            String name = entry.get("name") == null ? String.valueOf(id) : String.valueOf(entry.get("name"));
            String color = entry.get("color") instanceof String text && text.matches("#[0-9A-Fa-f]{6}") ? text : "#FFFFFF";
            boolean handedOut = !(entry.get("default") instanceof Boolean flag) || flag;
            Hat hat = new Hat(String.valueOf(id), name, color, modelKey, handedOut, item(String.valueOf(id), name, color, modelKey, entry.get("item")));
            hats.add(hat);
            models.add(modelKey);
        }
        if (enabled && hats.isEmpty()) {
            plugin.getLogger().warning("hats.enabled is on, but hats.list has no hat in it.");
        }
        // Once, whatever the setting: hats that were switched off or taken off the list come off.
        for (Player player : Bukkit.getOnlinePlayers()) {
            sync(player);
        }
    }

    private static int[] corner(Object value, int[] otherwise) {
        if (value instanceof List<?> list && list.size() == 3 && list.stream().allMatch(Number.class::isInstance)) {
            return new int[] {((Number) list.get(0)).intValue(), ((Number) list.get(1)).intValue(), ((Number) list.get(2)).intValue()};
        }
        return otherwise;
    }

    /** The item for one hat: worn on the head, bound there, and marked so that it is known again. */
    private ItemStack item(String id, String name, String color, NamespacedKey model, Object material) {
        Material base = material == null ? null : Material.matchMaterial(String.valueOf(material));
        if (base == null || !base.isItem() || base.isAir()) {
            base = Material.PAPER;
        }
        ItemStack item;
        try {
            // A datapack that hands out hats of its own (the lobby map's) knows a hat by this mark
            // and leaves the head alone when it finds it.
            item = Bukkit.getItemFactory().createItemStack(base.getKey() + "[minecraft:custom_data={space_hat:1b}]");
        } catch (RuntimeException e) {
            item = new ItemStack(base);
        }
        ItemMeta meta = item.getItemMeta();
        meta.setItemModel(model);
        meta.itemName(Text.mm("<color:" + color + "><name>", "name", name));
        meta.setMaxStackSize(1);
        EquippableComponent worn = meta.getEquippable();
        worn.setSlot(EquipmentSlot.HEAD);
        worn.setSwappable(false);
        meta.setEquippable(worn);
        // Curse of binding: it cannot be taken off. Without the shimmer and without the line in the tooltip.
        meta.addEnchant(Enchantment.BINDING_CURSE, 1, true);
        meta.setEnchantmentGlintOverride(false);
        meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
        meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, id);
        item.setItemMeta(meta);
        return item;
    }

    // ------------------------------------------------------------------ who wears what

    /** True for one of the hats: the plugin's own, or one with a hat's model that came from somewhere else. */
    public boolean isHat(ItemStack item) {
        if (item == null || item.isEmpty() || !item.hasItemMeta()) {
            return false;
        }
        ItemMeta meta = item.getItemMeta();
        return meta.getPersistentDataContainer().has(key, PersistentDataType.STRING)
                || (meta.hasItemModel() && models.contains(meta.getItemModel()));
    }

    private World lobby() {
        World named = worldName == null || worldName.isBlank() ? null : Bukkit.getWorld(worldName);
        return named != null ? named : Bukkit.getWorlds().get(0);
    }

    /** Hats are worn in the lobby world, by everyone who is not in a match. */
    private boolean wears(Player player) {
        return enabled && !hats.isEmpty() && player.getWorld() == lobby() && player.getGameMode() != GameMode.SPECTATOR
                && !(plugin.game().isActive() && plugin.game().get(player) != null);
    }

    private Hat hat(String id) {
        for (Hat hat : hats) {
            if (hat.id().equals(id)) {
                return hat;
            }
        }
        return null;
    }

    /** The hat this player has picked. Someone who never picked gets the next one in the list, and keeps it. */
    private Hat chosen(Player player) {
        Hat hat = hat(player.getPersistentDataContainer().get(key, PersistentDataType.STRING));
        if (hat == null) {
            List<Hat> given = hats.stream().filter(Hat::handedOut).toList();
            hat = given.isEmpty() ? hats.get(0) : given.get(Math.floorMod(next++, given.size()));
            player.getPersistentDataContainer().set(key, PersistentDataType.STRING, hat.id());
        }
        return hat;
    }

    private String hatId(ItemStack item) {
        return item == null || item.isEmpty() || !item.hasItemMeta() ? null
                : item.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }

    /** Puts the player's hat on their head where hats are worn, and takes every hat away where they are not. */
    public void sync(Player player) {
        PlayerInventory inventory = player.getInventory();
        boolean wear = wears(player);
        Hat hat = wear ? chosen(player) : null;
        // A hat anywhere but on the head is a stray: one handed out twice, or picked up.
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            ItemStack item = inventory.getItem(slot);
            if (isHat(item) && !(wear && slot == HEAD_SLOT && hat.id().equals(hatId(item)))) {
                inventory.setItem(slot, null);
            }
        }
        if (isHat(player.getItemOnCursor())) {
            player.setItemOnCursor(null);
        }
        if (!wear) {
            return;
        }
        ItemStack head = inventory.getHelmet();
        if (head != null && !head.isEmpty()) {
            if (hat.id().equals(hatId(head))) {
                return;
            }
            // Something else is worn: it goes into the inventory if there is room, and stays where it is if not.
            if (inventory.firstEmpty() < 0) {
                return;
            }
            inventory.setHelmet(null);
            inventory.addItem(head);
        }
        inventory.setHelmet(hat.item().clone());
    }

    /** The head, as PlayerInventory numbers its slots. */
    private static final int HEAD_SLOT = 39;

    /** Every second while hats are on. With them off there is nothing to keep an eye on. */
    public void syncAll() {
        if (!enabled) {
            return;
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            sync(player);
        }
    }

    // ------------------------------------------------------------------ the station and its screen

    private boolean station(Block block) {
        return block.getWorld() == lobby() && block.getX() >= from[0] && block.getX() <= to[0] && block.getY() >= from[1] && block.getY() <= to[1]
                && block.getZ() >= from[2] && block.getZ() <= to[2];
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onUse(PlayerInteractEvent event) {
        if (!enabled || event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND
                || event.getClickedBlock() == null || !station(event.getClickedBlock())) {
            return;
        }
        event.setCancelled(true);
        if (wears(event.getPlayer())) {
            open(event.getPlayer());
        }
    }

    /** Opens the screen of hats: a click on one puts it on. */
    public void open(Player player) {
        Hat mine = chosen(player);
        Menu menu = new Menu();
        int rows = Math.max(1, Math.min(6, (hats.size() + 8) / 9));
        menu.inventory = Bukkit.createInventory(menu, rows * 9, Text.mm("<dark_aqua>Pick a hat"));
        for (int slot = 0; slot < hats.size() && slot < rows * 9; slot++) {
            Hat hat = hats.get(slot);
            ItemStack tile = hat.item().clone();
            ItemMeta meta = tile.getItemMeta();
            boolean worn = hat == mine;
            meta.lore(Icons.lines(worn ? "<green>You are wearing this." : "<yellow>Click <gray>to wear it."));
            meta.setEnchantmentGlintOverride(worn);
            tile.setItemMeta(meta);
            menu.inventory.setItem(slot, tile);
            menu.actions.put(slot, () -> pick(player, hat));
        }
        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.4f);
        player.openInventory(menu.inventory);
    }

    private void pick(Player player, Hat hat) {
        player.closeInventory();
        if (!player.isOnline() || !wears(player) || hat(hat.id()) == null) {
            return;
        }
        player.getPersistentDataContainer().set(key, PersistentDataType.STRING, hat.id());
        sync(player);
        player.playSound(player.getLocation(), Sound.ITEM_ARMOR_EQUIP_LEATHER, 0.8f, 1.2f);
        player.sendActionBar(Text.mm("<gray>You are wearing the <color:" + hat.color() + "><name></color>.", "name", hat.name()));
    }

    // ------------------------------------------------------------------ keeping it on the head

    private void soon(Player player) {
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline()) {
                sync(player);
            }
        }, 5L);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        soon(event.getPlayer());
    }

    @EventHandler
    public void onWorld(PlayerChangedWorldEvent event) {
        soon(event.getPlayer());
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        soon(event.getPlayer());
    }

    /** A bound item falls to the ground like any other when its wearer dies. Not a hat. */
    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        event.getDrops().removeIf(this::isHat);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (isHat(event.getItemDrop().getItemStack())) {
            event.setCancelled(true);
        }
    }
}
