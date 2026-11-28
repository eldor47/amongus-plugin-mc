package com.eldor.speedrunimpostor.listeners;

import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.ItemStack;
import java.util.Map;
import java.util.HashMap;
import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.gui.ClickMenu;
import com.eldor.speedrunimpostor.gui.ConfirmMenu;
import com.eldor.speedrunimpostor.game.BodyManager.Body;
import com.eldor.speedrunimpostor.game.GameManager;
import com.eldor.speedrunimpostor.game.MeetingManager;
import com.eldor.speedrunimpostor.game.PlayerData;
import com.eldor.speedrunimpostor.game.SabotageManager;
import com.eldor.speedrunimpostor.game.SabotageManager.SabotageType;
import com.eldor.speedrunimpostor.util.Text;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.EnderDragon;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EnderDragonChangePhaseEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.SpawnerSpawnEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerAdvancementDoneEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.InventoryHolder;

import java.util.Locale;
import java.util.UUID;

/** Translates Bukkit events into game actions and enforces the match rules. */
public final class GameListener implements Listener {

    private final SpeedrunImpostorPlugin plugin;

    public GameListener(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
    }

    // ------------------------------------------------------------------ connections

    /**
     * An advancement of somebody who is not playing is nobody's news. A ghost following a player
     * into the Nether earns "We Need to Go Deeper" too, which read as if the crew had got there.
     */
    @EventHandler
    public void onAdvancement(PlayerAdvancementDoneEvent event) {
        if (plugin.game().isActive() && !plugin.game().isLiving(event.getPlayer().getUniqueId())) {
            event.message(null);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        plugin.game().handleJoin(event.getPlayer());
        plugin.pack().send(event.getPlayer());
        plugin.faces().joined(event.getPlayer());
        // Removes a tablet left over from a match that ended while this player was away.
        plugin.tablet().sync(event.getPlayer());
        plugin.compass().sync(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        plugin.game().handleQuit(event.getPlayer());
        plugin.meetings().spectatorQuit(event.getPlayer());
        plugin.hud().forget(event.getPlayer());
        plugin.kills().forget(event.getPlayer());
        swapped.remove(event.getPlayer().getUniqueId());
    }

    // ------------------------------------------------------------------ impostor kill hotkey

    /**
     * Pressed in the same moment, the two keys reach the server swap first and sneak second: the
     * client sends a key press at once but the sneak only with its next movement update. So a
     * swap by an impostor who is not sneaking is remembered for this many ticks.
     */
    private static final int CHORD_TICKS = 4;
    /** Impostors who pressed the swap key without sneaking: the tick, and the hotbar slot they held. */
    private final Map<UUID, int[]> swapped = new HashMap<>();

    @EventHandler(ignoreCancelled = true)
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (!plugin.settings().killHotkey || !plugin.kills().isKiller(player)) {
            return;
        }
        if (player.isSneaking()) {
            event.setCancelled(true);
            plugin.kills().attempt(player);
        } else {
            swapped.put(player.getUniqueId(), new int[] {Bukkit.getCurrentTick(), player.getInventory().getHeldItemSlot()});
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onSneak(PlayerToggleSneakEvent event) {
        Player player = event.getPlayer();
        int[] swap = swapped.remove(player.getUniqueId());
        if (swap == null || !event.isSneaking() || Bukkit.getCurrentTick() - swap[0] > CHORD_TICKS
                || !plugin.settings().killHotkey || !plugin.kills().isKiller(player)) {
            return;
        }
        // The swap went through a moment ago; it was meant as the kill key, so it is put back.
        PlayerInventory inventory = player.getInventory();
        if (inventory.getHeldItemSlot() == swap[1]) {
            ItemStack main = inventory.getItemInMainHand();
            inventory.setItemInMainHand(inventory.getItemInOffHand());
            inventory.setItemInOffHand(main);
        }
        plugin.kills().attempt(player);
    }

    // ------------------------------------------------------------------ bodies and the emergency button

    @EventHandler
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        Entity clicked = event.getRightClicked();
        if (!plugin.isOurs(clicked)) {
            return;
        }
        event.setCancelled(true);
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Player player = event.getPlayer();
        Body body = plugin.bodies().fromEntity(clicked);
        if (body != null) {
            if (plugin.roles().cleans(player)) {
                plugin.roles().clean(player, body);
            } else if (plugin.game().isLiving(player.getUniqueId()) && plugin.game().isRunning()) {
                plugin.meetings().report(player, body);
            }
        } else if (plugin.meetings().isStation(clicked)) {
            if (plugin.settings().meetingsPerPlayer > 0) {
                // The call is the player's own and cannot be taken back, so the button asks first too.
                ConfirmMenu.openMeeting(plugin, player);
            } else {
                plugin.meetings().callEmergency(player, false);
            }
        }
    }

    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        // Bodies and buttons left in unloaded chunks by an earlier match are removed when they load.
        for (Entity entity : event.getEntities()) {
            if (plugin.isStale(entity)) {
                Bukkit.getScheduler().runTask(plugin, entity::remove);
            }
        }
    }

    // ------------------------------------------------------------------ damage rules

    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        Entity entity = event.getEntity();
        if (plugin.isOurs(entity)) {
            event.setCancelled(true);
            return;
        }
        if (!(entity instanceof Player player) || !plugin.game().isActive()) {
            return;
        }
        PlayerData pd = plugin.game().get(player);
        if (pd == null || !pd.alive) {
            return;
        }
        if (plugin.meetings().isFrozen(player) || System.currentTimeMillis() < pd.protectedUntil) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPvp(EntityDamageByEntityEvent event) {
        GameManager game = plugin.game();
        if (!plugin.settings().disablePvp || !game.isActive() || !(event.getEntity() instanceof Player victim)) {
            return;
        }
        Entity damager = event.getDamager();
        Player attacker = damager instanceof Player direct ? direct
                : damager instanceof Projectile projectile && projectile.getShooter() instanceof Player shooter ? shooter : null;
        if (attacker != null && attacker != victim && game.get(victim) != null && game.get(attacker) != null) {
            event.setCancelled(true);
        }
    }

    /** match.keep-inventory: an ordinary death costs a living player nothing but the walk back. */
    @EventHandler(priority = EventPriority.LOW)
    public void onPlayerDeath(PlayerDeathEvent event) {
        if (plugin.settings().keepInventory && plugin.game().isActive()
                && plugin.game().isLiving(event.getPlayer().getUniqueId())) {
            event.setKeepInventory(true);
            event.getDrops().clear();
            event.setKeepLevel(true);
            event.setDroppedExp(0);
        }
    }

    /** Spawner Lockdown: the spawner keeps turning but nothing comes out. */
    @EventHandler(ignoreCancelled = true)
    public void onSpawnerSpawn(SpawnerSpawnEvent event) {
        if (plugin.sabotage().blocksSpawner(event.getEntityType())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onEntityDeath(EntityDeathEvent event) {
        if (event.getEntity() instanceof EnderDragon) {
            plugin.game().onDragonKilled();
        }
    }

    /** Second signal for the same win: the dragon entering its death animation. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDragonPhase(EnderDragonChangePhaseEvent event) {
        if (event.getNewPhase() == EnderDragon.Phase.DYING) {
            plugin.game().onDragonKilled();
        }
    }

    // ------------------------------------------------------------------ meeting freeze

    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (!plugin.meetings().active() || !plugin.meetings().isFrozen(event.getPlayer())) {
            return;
        }
        Location from = event.getFrom();
        Location to = event.getTo();
        if (from.getX() != to.getX() || from.getY() != to.getY() || from.getZ() != to.getZ()) {
            Location stay = from.clone();
            stay.setYaw(to.getYaw());
            stay.setPitch(to.getPitch());
            event.setTo(stay);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        // Stops ender pearls and chorus fruit used just before a meeting from pulling a player out of it.
        TeleportCause cause = event.getCause();
        if (plugin.meetings().isFrozen(event.getPlayer()) && cause != TeleportCause.PLUGIN
                && cause != TeleportCause.COMMAND && cause != TeleportCause.UNKNOWN) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        if (plugin.meetings().isFrozen(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        if (plugin.meetings().isFrozen(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        if (plugin.meetings().isFrozen(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (plugin.meetings().isFrozen(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    // ------------------------------------------------------------------ menus

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        InventoryHolder holder = event.getView().getTopInventory().getHolder();
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        boolean top = event.getClickedInventory() == event.getView().getTopInventory();
        if (holder instanceof MeetingManager.VoteMenu menu) {
            event.setCancelled(true);
            UUID target = top ? menu.targetAt(event.getSlot()) : null;
            if (target != null) {
                // Inventories must not be closed from inside the click event itself.
                Bukkit.getScheduler().runTask(plugin, () -> {
                    player.closeInventory();
                    plugin.meetings().castVote(player, target);
                });
            }
        } else if (holder instanceof ClickMenu menu) {
            event.setCancelled(true);
            Runnable action = top ? menu.actionAt(event.getSlot(), event.getClick(), player) : null;
            if (action != null) {
                Bukkit.getScheduler().runTask(plugin, action);
            }
        } else if (holder instanceof SabotageManager.Menu menu) {
            event.setCancelled(true);
            SabotageType type = top ? menu.typeAt(event.getSlot()) : null;
            if (type != null) {
                Bukkit.getScheduler().runTask(plugin, () -> {
                    player.closeInventory();
                    plugin.sabotage().activate(player, type);
                });
            }
        }
    }

    @EventHandler
    public void onInventoryDrag(InventoryDragEvent event) {
        InventoryHolder holder = event.getView().getTopInventory().getHolder();
        if (holder instanceof MeetingManager.VoteMenu || holder instanceof SabotageManager.Menu || holder instanceof ClickMenu) {
            event.setCancelled(true);
        }
    }

    // ------------------------------------------------------------------ ghosts cannot talk to the living

    private boolean isGhost(Player player) {
        PlayerData pd = plugin.game().get(player);
        if (pd != null) {
            return !pd.alive;
        }
        return !player.hasPermission("speedrunimpostor.admin");
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        GameManager game = plugin.game();
        if (!game.isActive() || !isGhost(event.getPlayer())) {
            return;
        }
        event.viewers().removeIf(viewer -> viewer instanceof Player player && game.isLiving(player.getUniqueId()));
        event.renderer((source, displayName, message, viewer) ->
                Text.mm("<dark_gray>[Ghost] <gray><name>: ", "name", source.getName()).append(message.color(NamedTextColor.GRAY)));
    }

    @EventHandler(ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        if (!plugin.game().isActive() || !isGhost(event.getPlayer())) {
            return;
        }
        String command = event.getMessage().substring(1).split(" ", 2)[0].toLowerCase(Locale.ROOT);
        int namespace = command.indexOf(':');
        if (namespace >= 0) {
            command = command.substring(namespace + 1);
        }
        if (plugin.settings().ghostBlockedCommands.contains(command)) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(Text.prefixed("<red>Ghosts cannot use that command during a match."));
        }
    }
}
