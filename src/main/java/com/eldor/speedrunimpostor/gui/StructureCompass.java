package com.eldor.speedrunimpostor.gui;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.game.GameManager;
import com.eldor.speedrunimpostor.game.TaskManager;
import com.eldor.speedrunimpostor.util.Text;
import com.eldor.speedrunimpostor.world.InvertedWorlds;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Allay;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.generator.structure.Structure;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.CompassMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * An optional compass (structure-compass.enabled) that every living player carries. Its needle
 * points to the nearest structure of one kind, such as a bastion; holding it shows which kind
 * and how far. A right-click opens a screen with the kinds for the dimension the player is in,
 * to pick one from; sneaking with it, or with structure-compass.menu off, a right-click moves on
 * to the next kind.
 *
 * <p>It is an ordinary compass given a lodestone position, which is what makes the needle work in
 * the Nether too, and which also gives it the enchanted look that tells it apart.
 */
public final class StructureCompass implements Listener {

    /** One kind of structure the compass can point to. The icon is what stands for it on the screen. */
    private record Kind(String name, List<Structure> structures, boolean stronghold, Material icon) {
    }

    /** The screen a right-click opens: a tile for each kind of structure in the dimension. */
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

    /** What stands for a kind on the screen when the config names no icon: by the start of the structure id. */
    private static final Map<String, Material> ICONS = new LinkedHashMap<>();

    static {
        ICONS.put("village", Material.BELL);
        ICONS.put("ruined_portal", Material.CRYING_OBSIDIAN);
        ICONS.put("shipwreck", Material.OAK_BOAT);
        ICONS.put("buried_treasure", Material.CHEST);
        ICONS.put("desert_pyramid", Material.CHISELED_SANDSTONE);
        ICONS.put("jungle_pyramid", Material.MOSSY_COBBLESTONE);
        ICONS.put("pillager_outpost", Material.CROSSBOW);
        ICONS.put("stronghold", Material.ENDER_EYE);
        ICONS.put("bastion", Material.GILDED_BLACKSTONE);
        ICONS.put("fortress", Material.NETHER_BRICKS);
        ICONS.put("nether_fossil", Material.BONE_BLOCK);
        ICONS.put("mansion", Material.DARK_OAK_DOOR);
        ICONS.put("monument", Material.PRISMARINE_BRICKS);
        ICONS.put("ocean_ruin", Material.MOSSY_STONE_BRICKS);
        ICONS.put("igloo", Material.SNOW_BLOCK);
        ICONS.put("swamp_hut", Material.CAULDRON);
        ICONS.put("mineshaft", Material.RAIL);
        ICONS.put("ancient_city", Material.SCULK_CATALYST);
        ICONS.put("trail_ruins", Material.BRUSH);
        ICONS.put("trial_chambers", Material.TRIAL_KEY);
        ICONS.put("end_city", Material.PURPUR_BLOCK);
    }

    /** What one player's compass is doing. */
    private static final class Tracking {
        /** Which kind is chosen in each dimension, by World.Environment. */
        final int[] choice = new int[World.Environment.values().length];
        /** Where the needle points; null when nothing was found. */
        Location target;
        /** World and kind of the last search, so a change of either is noticed. */
        String searchedFor;
        Location searchedFrom;
        int searchedAt;
    }

    /** Looking for a structure is not free, so a search is only repeated after this much time and travel. */
    private static final int SEARCH_AGAIN_TICKS = 20 * 20;
    private static final double SEARCH_AGAIN_BLOCKS = 96.0;
    /** Closer than this the structure is "right here": the search only knows roughly where it starts. */
    private static final double NEAR = 32.0;

    private final SpeedrunImpostorPlugin plugin;
    private final NamespacedKey key;
    private final Map<World.Environment, List<Kind>> kinds = new EnumMap<>(World.Environment.class);
    private final Map<World.Environment, List<Kind>> invertedKinds = new EnumMap<>(World.Environment.class);
    private final Map<UUID, Tracking> tracking = new HashMap<>();
    /** Right-click fires once per hand; this keeps one click from counting twice. */
    private final Map<UUID, Integer> lastUsed = new HashMap<>();
    private boolean warned;
    /** The last search made, which players standing together can share. */
    private String sharedFor;
    private Location sharedFrom;
    private Location sharedResult;
    private int sharedAt = -1000;

    public StructureCompass(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "structure_compass");
        load();
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
    }

    /** Reads structure-compass.targets: for each dimension, the kinds the compass can be put on. */
    public void load() {
        kinds.clear();
        read(World.Environment.NORMAL, "overworld");
        read(World.Environment.NETHER, "nether");
        read(World.Environment.THE_END, "end");
        buildInvertedKinds();
    }

    // Each configured kind follows the dimension where its inverted structure actually
    // generates. Unsupported types (e.g. shipwrecks) are not offered in inverted mode.
    private void buildInvertedKinds() {
        invertedKinds.clear();
        List<Kind> first = new ArrayList<>(), second = new ArrayList<>();
        var registry = RegistryAccess.registryAccess().getRegistry(RegistryKey.STRUCTURE);
        for (World.Environment source : List.of(World.Environment.NETHER, World.Environment.NORMAL)) {
            for (Kind kind : kinds.getOrDefault(source, List.of())) {
                List<Structure> a = new ArrayList<>(), b = new ArrayList<>();
                for (Structure structure : kind.structures()) {
                    NamespacedKey id = registry.getKey(structure);
                    if (id == null) continue;
                    if (id.equals(NamespacedKey.minecraft("stronghold"))) { b.add(structure); continue; }
                    if (!id.getNamespace().equals("inverted")) continue;
                    if (List.of("bastion_remnant", "fortress", "nether_fossil", "ruined_portal_nether").contains(id.getKey())) a.add(structure);
                    else b.add(structure);
                }
                if (!a.isEmpty() && first.stream().noneMatch(k -> k.name().equals(kind.name()))) first.add(new Kind(kind.name(), a, kind.stronghold(), kind.icon()));
                if (!b.isEmpty() && second.stream().noneMatch(k -> k.name().equals(kind.name()))) second.add(new Kind(kind.name(), b, kind.stronghold(), kind.icon()));
            }
        }
        invertedKinds.put(World.Environment.NORMAL, first);
        invertedKinds.put(World.Environment.NETHER, second);
        invertedKinds.put(World.Environment.THE_END, kinds.getOrDefault(World.Environment.THE_END, List.of()));
    }

    private List<Kind> kindsFor(World.Environment environment, boolean inverted) {
        return (inverted ? invertedKinds : kinds).getOrDefault(environment, List.of());
    }

    private List<Kind> kindsFor(Player player) {
        return kindsFor(player.getWorld().getEnvironment(), InvertedWorlds.isInverted(player.getWorld()));
    }

    private void read(World.Environment environment, String name) {
        List<Kind> list = new ArrayList<>();
        for (Map<?, ?> entry : plugin.getConfig().getMapList("structure-compass.targets." + name)) {
            Object label = entry.get("name");
            Object prefix = entry.get("structure");
            if (label == null || prefix == null) {
                continue;
            }
            String start = String.valueOf(prefix).toLowerCase(Locale.ROOT);
            List<Structure> found = TaskManager.structuresStartingWith(start);
            if (found.isEmpty()) {
                plugin.getLogger().warning("structure-compass: no structure id starts with '" + prefix + "', so '" + label + "' is left out.");
            } else {
                list.add(new Kind(String.valueOf(label), found, start.startsWith("stronghold"), icon(start, entry.get("icon"), label)));
            }
        }
        kinds.put(environment, list);
    }

    /** The item that stands for a kind on the screen: the one the config names, or one that suits the structure. */
    private Material icon(String start, Object asked, Object label) {
        if (asked != null) {
            Material named = Material.matchMaterial(String.valueOf(asked));
            if (named != null && named.isItem() && !named.isAir()) {
                return named;
            }
            plugin.getLogger().warning("structure-compass: '" + asked + "' is not an item, so '" + label + "' gets the usual icon.");
        }
        for (Map.Entry<String, Material> known : ICONS.entrySet()) {
            if (start.startsWith(known.getKey()) || known.getKey().startsWith(start)) {
                return known.getValue();
            }
        }
        return Material.FILLED_MAP;
    }

    /** Forgets what everyone was tracking. Called when a match starts. */
    public void reset() {
        tracking.clear();
        lastUsed.clear();
        sharedFor = null;
    }

    // ------------------------------------------------------------------ the item

    public boolean isCompass(ItemStack item) {
        return item != null && item.getType() == Material.COMPASS && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(key, PersistentDataType.BYTE);
    }

    private ItemStack create(Kind kind, Location target) {
        ItemStack item = new ItemStack(Material.COMPASS);
        CompassMeta meta = (CompassMeta) item.getItemMeta();
        meta.setMaxStackSize(1);
        meta.setEnchantmentGlintOverride(true);
        meta.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
        describe(meta, kind, target);
        item.setItemMeta(meta);
        return item;
    }

    private void describe(CompassMeta meta, Kind kind, Location target) {
        String name = "<aqua>" + plugin.settings().compassName;
        if (kind == null) {
            meta.customName(Icons.line(name));
            meta.lore(Icons.lines("<gray>There is nothing to point to in this dimension."));
        } else {
            meta.customName(Icons.line(name + " <dark_gray>> <white>" + kind.name()));
            List<String> lore = new ArrayList<>(List.of("<gray>Points to the nearest " + kind.name().toLowerCase(Locale.ROOT) + ".",
                    "<gray>Hold it to see how far that is."));
            if (plugin.settings().compassMenu) {
                lore.add("<yellow>Right-click <gray>to choose what it points to.");
                lore.add("<yellow>Sneak and right-click <gray>for the next kind.");
            } else {
                lore.add("<yellow>Right-click <gray>for the next kind of structure.");
            }
            meta.lore(Icons.lines(lore.toArray(new String[0])));
        }
        // With no position the needle spins, which is the game's own way of saying "nothing here".
        meta.setLodestone(target);
        meta.setLodestoneTracked(false);
    }

    /** True when this player should be carrying the compass right now. */
    private boolean entitled(Player player) {
        GameManager game = plugin.game();
        return plugin.settings().compassEnabled && (game.isRunning() || game.inMeeting())
                && game.isLiving(player.getUniqueId())
                && (player.getGameMode() != GameMode.SPECTATOR || plugin.checkpoints().isWaiting(player));
    }

    /** Gives, keeps or removes the compass so the player has exactly what they should have. */
    public void sync(Player player) {
        PlayerInventory inventory = player.getInventory();
        boolean keep = entitled(player);
        boolean found = false;
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            if (isCompass(inventory.getItem(slot))) {
                if (keep && !found) {
                    found = true;
                } else {
                    inventory.setItem(slot, null);
                }
            }
        }
        if (isCompass(player.getItemOnCursor())) {
            if (keep && !found) {
                found = true;
            } else {
                player.setItemOnCursor(null);
            }
        }
        if (keep && !found) {
            Tracking mine = tracking.computeIfAbsent(player.getUniqueId(), id -> new Tracking());
            ItemStack item = create(kind(player, mine), sameWorld(mine.target, player));
            int preferred = plugin.settings().compassSlot;
            ItemStack there = inventory.getItem(preferred);
            if (there == null || there.isEmpty()) {
                inventory.setItem(preferred, item);
            } else {
                // No room right now: the next sync tries again.
                inventory.addItem(item);
            }
        }
    }

    public void syncAll() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            sync(player);
        }
    }

    // ------------------------------------------------------------------ pointing

    private void tick() {
        GameManager game = plugin.game();
        if (!plugin.settings().compassEnabled || !game.isRunning()) {
            return;
        }
        for (Player player : game.onlineLiving()) {
            if (player.getGameMode() == GameMode.SPECTATOR || player.isDead()) {
                continue;
            }
            sync(player);
            update(player, false);
        }
    }

    /** The kind this player's compass is on: the one chosen, or the next after it that can be pointed to right now. */
    private Kind kind(Player player, Tracking mine) {
        World.Environment environment = player.getWorld().getEnvironment();
        List<Kind> list = kindsFor(player);
        for (int step = 0; step < list.size(); step++) {
            int index = Math.floorMod(mine.choice[environment.ordinal()] + step, list.size());
            if (open(list.get(index))) {
                // Stays where it landed, so the compass does not jump back when the stronghold opens.
                mine.choice[environment.ordinal()] = index;
                return list.get(index);
            }
        }
        return null;
    }

    /**
     * The stronghold is left out until the crew is past the blind: with it on the compass from
     * the first minute, the place of the last stop is known before the run has begun.
     */
    private boolean open(Kind kind) {
        return !kind.stronghold() || !plugin.settings().compassStrongholdAfterBlind || plugin.checkpoints().pastBlind();
    }

    /** The crew has just left the Nether for the stronghold: every compass turns to it, and everyone is told. */
    public void strongholdOpened() {
        if (!plugin.settings().compassEnabled || !plugin.settings().compassStrongholdAfterBlind) {
            return;
        }
        boolean inverted = InvertedWorlds.isInverted(plugin.worlds().overworld());
        World.Environment environment = inverted ? World.Environment.NETHER : World.Environment.NORMAL;
        List<Kind> list = kindsFor(environment, inverted);
        for (int index = 0; index < list.size(); index++) {
            if (list.get(index).stronghold()) {
                for (Player player : plugin.game().onlineLiving()) {
                    tracking.computeIfAbsent(player.getUniqueId(), id -> new Tracking()).choice[environment.ordinal()] = index;
                }
                plugin.game().broadcast(Text.prefixed("<gold>The structure compass points to the <white>stronghold</white> now."));
                return;
            }
        }
    }

    private static Location sameWorld(Location target, Player player) {
        return target != null && target.getWorld() == player.getWorld() ? target : null;
    }

    /** Searches again when it is due (or when told to), repoints the needle, and tells a player holding it. */
    private void update(Player player, boolean searchNow) {
        Tracking mine = tracking.computeIfAbsent(player.getUniqueId(), id -> new Tracking());
        Kind kind = kind(player, mine);
        Location here = player.getLocation();
        String wanted = here.getWorld().getName() + "/" + (kind == null ? "" : kind.name());
        int now = Bukkit.getCurrentTick();
        boolean due = searchNow || !wanted.equals(mine.searchedFor)
                || (now - mine.searchedAt >= SEARCH_AGAIN_TICKS && flat(mine.searchedFrom, here) >= SEARCH_AGAIN_BLOCKS);
        if (due) {
            Location found = null;
            if (kind != null && wanted.equals(sharedFor) && now - sharedAt <= 100 && flat(sharedFrom, here) <= 24.0) {
                found = sharedResult;
            } else if (kind != null) {
                try {
                    found = plugin.tasks().nearest(here, kind.structures());
                    sharedFor = wanted;
                    sharedFrom = here;
                    sharedResult = found;
                    sharedAt = now;
                } catch (RuntimeException e) {
                    if (!warned) {
                        warned = true;
                        plugin.getLogger().warning("The structure compass could not look for a " + kind.name() + ": " + e);
                    }
                }
            }
            boolean changed = !Objects.equals(found, mine.target) || !wanted.equals(mine.searchedFor);
            mine.target = found;
            mine.searchedFor = wanted;
            mine.searchedFrom = here;
            mine.searchedAt = now;
            if (changed) {
                repoint(player, kind, found);
            }
        }
        // A morph counts down in the same line of the screen, and that matters more. So does the
        // answer to a kill.
        if (holding(player) && !plugin.disguises().morphed(player) && !plugin.kills().justAnswered(player) && !plugin.roles().busy(player)) {
            player.sendActionBar(status(kind, mine.target, here));
        }
    }

    private static double flat(Location a, Location b) {
        return a == null || a.getWorld() != b.getWorld() ? Double.MAX_VALUE : Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ());
    }

    private void repoint(Player player, Kind kind, Location target) {
        PlayerInventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            ItemStack item = inventory.getItem(slot);
            if (isCompass(item)) {
                CompassMeta meta = (CompassMeta) item.getItemMeta();
                describe(meta, kind, target);
                item.setItemMeta(meta);
                inventory.setItem(slot, item);
            }
        }
    }

    private boolean holding(Player player) {
        PlayerInventory inventory = player.getInventory();
        return isCompass(inventory.getItemInMainHand()) || isCompass(inventory.getItemInOffHand());
    }

    private Component status(Kind kind, Location target, Location here) {
        if (kind == null) {
            return Text.mm("<gray>Nothing to point to in this dimension.");
        }
        if (target == null) {
            return Text.mm("<aqua><name> <dark_gray>| <gray>none found nearby", "name", kind.name());
        }
        double distance = flat(target, here);
        if (distance < NEAR) {
            return Text.mm("<aqua><name> <dark_gray>| <green>right here", "name", kind.name());
        }
        return plugin.settings().compassDistance
                ? Text.mm("<aqua><name> <dark_gray>| <white><n> blocks", "name", kind.name(), "n", String.valueOf(Math.round(distance)))
                : Text.mm("<aqua><name>", "name", kind.name());
    }

    // ------------------------------------------------------------------ using it

    /** Whether the main-hand compass owns this click rather than a usable block. */
    boolean mainHandClaimsClick(PlayerInteractEvent event) {
        return isCompass(event.getPlayer().getInventory().getItemInMainHand()) && compassClick(event);
    }

    private boolean compassClick(PlayerInteractEvent event) {
        Block clicked = event.getClickedBlock();
        return clicked == null || clicked.getType() == Material.LODESTONE
                || !clicked.getType().isInteractable() || event.getPlayer().isSneaking();
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        Player player = event.getPlayer();
        if (event.getHand() == EquipmentSlot.OFF_HAND && plugin.tablet().isTablet(player.getInventory().getItemInMainHand())) return;
        // A compass has no vanilla air-use action, so the client can send a second
        // use packet for the offhand even when the main-hand compass click was
        // cancelled on the server. The compass owns that click, not the food (or
        // other item) in the offhand. Do not depend on packet order or a tick window.
        boolean offhandFallback = event.getHand() == EquipmentSlot.OFF_HAND
                && isCompass(player.getInventory().getItemInMainHand());
        if (!isCompass(event.getItem()) && !offhandFallback) {
            return;
        }
        if (!compassClick(event)) {
            // A chest, a door, a crafting table: the click is for the block, not for the compass.
            return;
        }
        // Cancelling also keeps the compass from being tied to a real lodestone.
        event.setCancelled(true);
        if (offhandFallback || event.getHand() == EquipmentSlot.HAND) {
            // If a previous use has already raised the offhand, stop it without
            // finishing/consuming the item. Paper resynchronizes the denied use.
            if (player.hasActiveItem() && player.getActiveItemHand() == EquipmentSlot.OFF_HAND) {
                player.clearActiveItem();
            }
        }
        if (offhandFallback) {
            // The main-hand event alone opens/cycles the compass. Never run it twice.
            return;
        }
        int now = Bukkit.getCurrentTick();
        Integer last = lastUsed.put(player.getUniqueId(), now);
        if ((last == null || now - last > 3) && plugin.game().isRunning() && entitled(player)
                && player.getGameMode() != GameMode.SPECTATOR) {
            if (plugin.settings().compassMenu && !player.isSneaking()) {
                openMenu(player);
            } else {
                next(player);
            }
        }
    }

    /** Opens the screen of kinds for the dimension the player is in. A click on one puts the compass on it. */
    private void openMenu(Player player) {
        Tracking mine = tracking.computeIfAbsent(player.getUniqueId(), id -> new Tracking());
        World.Environment environment = player.getWorld().getEnvironment();
        List<Kind> list = kindsFor(player);
        Kind current = kind(player, mine);
        if (list.isEmpty() || current == null) {
            player.sendActionBar(status(null, null, player.getLocation()));
            return;
        }
        // How far the one it is on now is, as the line above the hotbar would say it.
        Location target = sameWorld(mine.target, player);
        String far = target == null ? "none found nearby"
                : flat(target, player.getLocation()) < NEAR ? "right here"
                : plugin.settings().compassDistance ? Math.round(flat(target, player.getLocation())) + " blocks" : null;

        Menu menu = new Menu();
        boolean drawn = plugin.pack().has(player) && list.size() <= MenuLayouts.COMPASS_MAX;
        int[] colors = new int[Math.min(list.size(), MenuLayouts.COMPASS_MAX)];
        int rows = Math.min(6, (list.size() + 8) / 9);
        if (!drawn) {
            menu.inventory = Bukkit.createInventory(menu, rows * 9, Text.mm("<dark_aqua>" + plugin.settings().compassName));
        }
        List<ItemStack> tiles = new ArrayList<>();
        for (int index = 0; index < list.size() && index < rows * 9; index++) {
            Kind kind = list.get(index);
            boolean chosen = kind == current;
            boolean locked = !open(kind);
            List<String> lore = new ArrayList<>();
            if (chosen) {
                lore.add("<green>The compass points here now.");
                if (far != null) {
                    lore.add("<gray>" + (target == null ? "None found nearby." : far.equals("right here") ? "It is right here." : far + " away."));
                }
            } else if (locked) {
                lore.add("<red>Not yet.");
                lore.add("<gray>Every compass turns to it when the crew");
                lore.add(InvertedWorlds.isInverted(player.getWorld())
                        ? "<gray>enters the second realm after the bastion and fortress."
                        : "<gray>leaves the Nether for the stronghold.");
            } else {
                lore.add("<yellow>Click <gray>to point the compass here.");
            }
            ItemStack tile = Icons.item(kind.icon(), Icons.line((locked ? "<gray>" : "<aqua>") + "<name>", "name", kind.name()),
                    Icons.lines(lore.toArray(new String[0])));
            tiles.add(chosen ? Icons.glint(tile) : tile);
            if (index < colors.length) {
                colors[index] = chosen ? MenuLayouts.AQUA : locked ? MenuLayouts.FAINT : MenuLayouts.WHITE;
            }
        }
        if (drawn) {
            menu.inventory = Bukkit.createInventory(menu, 36, Icons.title(MenuLayouts.compass(plugin.pack().font(),
                    plugin.settings().compassName, colors, current.name(), far)));
        }
        for (int index = 0; index < tiles.size(); index++) {
            // The same places with and without the pack: the tiles in the middle of their row.
            int slot = MenuLayouts.slot((drawn ? MenuLayouts.COMPASS_TILE_ROW : 0) + MenuLayouts.compassRow(index),
                    MenuLayouts.compassCol(index, tiles.size()));
            int picked = index;
            menu.inventory.setItem(slot, tiles.get(index));
            menu.actions.put(slot, () -> choose(player, environment, picked));
        }
        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.4f);
        player.openInventory(menu.inventory);
    }

    /** A click on the screen: the compass goes to that kind, if it still can. */
    private void choose(Player player, World.Environment environment, int index) {
        List<Kind> list = kindsFor(player);
        if (!player.isOnline() || index >= list.size() || player.getWorld().getEnvironment() != environment
                || !plugin.game().isRunning() || !entitled(player) || player.getGameMode() == GameMode.SPECTATOR) {
            player.closeInventory();
            return;
        }
        if (!open(list.get(index))) {
            // The stronghold before the blind: the screen stays, so another can be picked.
            player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.6f, 0.7f);
            return;
        }
        tracking.computeIfAbsent(player.getUniqueId(), id -> new Tracking()).choice[environment.ordinal()] = index;
        player.closeInventory();
        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.8f);
        update(player, true);
    }

    /** Moves on to the next kind of structure for the dimension the player is in. */
    private void next(Player player) {
        Tracking mine = tracking.computeIfAbsent(player.getUniqueId(), id -> new Tracking());
        World.Environment environment = player.getWorld().getEnvironment();
        if (kindsFor(player).size() > 1) {
            mine.choice[environment.ordinal()]++;
        }
        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.4f);
        update(player, true);
    }

    /** Keeps it out of item frames and away from allays. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        if (!(event.getRightClicked() instanceof ItemFrame) && !(event.getRightClicked() instanceof Allay)) {
            return;
        }
        Player player = event.getPlayer();
        ItemStack held = event.getHand() == EquipmentSlot.OFF_HAND
                ? player.getInventory().getItemInOffHand() : player.getInventory().getItemInMainHand();
        if (isCompass(held)) {
            event.setCancelled(true);
        }
    }

    /** It is never left lying where a player died; the next sync hands them a new one. */
    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        event.getDrops().removeIf(this::isCompass);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        lastUsed.remove(event.getPlayer().getUniqueId());
    }
}
