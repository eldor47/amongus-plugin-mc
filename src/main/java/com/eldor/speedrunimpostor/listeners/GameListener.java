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
import io.papermc.paper.advancement.AdvancementDisplay;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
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

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Translates Bukkit events into game actions and enforces the match rules. */
public final class GameListener implements Listener {

    private final SpeedrunImpostorPlugin plugin;

    public GameListener(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
    }

    // ------------------------------------------------------------------ connections

    /** The same advancement made by several players within this long is told as one line. */
    private static final long NEWS_TICKS = 60L;

    /** An advancement waiting to be told: what it is called, and who has made it so far. */
    private record News(String title, boolean challenge, List<String> names) {
    }

    private final Map<NamespacedKey, News> news = new HashMap<>();

    /**
     * An advancement of somebody who is not playing is nobody's news. A ghost following a player
     * into the Nether earns "We Need to Go Deeper" too, which read as if the crew had got there.
     *
     * <p>In a match the game's own line is replaced by a short one (hud.advancements). They say
     * where the others have got to, which is worth knowing, but the game tells every one of
     * them, a line per player: more than half of all chat in a full match. So only those that
     * say where somebody is are told ("progress"), and several players making the same one in
     * the same moment are one line. The console is told every one of them, as before.
     */
    @EventHandler
    public void onAdvancement(PlayerAdvancementDoneEvent event) {
        if (!plugin.game().isActive()) {
            return;
        }
        Player player = event.getPlayer();
        if (!plugin.game().isLiving(player.getUniqueId())) {
            event.message(null);
            return;
        }
        String mode = plugin.settings().advancements;
        // No message: a recipe, or the world's own rule keeps advancements out of chat.
        if (mode.equals("vanilla") || event.message() == null) {
            return;
        }
        AdvancementDisplay display = event.getAdvancement().getDisplay();
        if (display == null) {
            return;
        }
        event.message(null);
        // The name everyone sees them under: a disguise is not given away here.
        String name = PlainTextComponentSerializer.plainText().serialize(player.displayName());
        String title = PlainTextComponentSerializer.plainText().serialize(display.title());
        plugin.getLogger().info(name + " has made the advancement [" + title + "]");
        NamespacedKey key = event.getAdvancement().getKey();
        if (mode.equals("off") || (mode.equals("progress") && !tellsWhere(key))) {
            return;
        }
        News waiting = news.get(key);
        if (waiting == null) {
            waiting = new News(title, display.frame() == AdvancementDisplay.Frame.CHALLENGE, new ArrayList<>());
            news.put(key, waiting);
            Bukkit.getScheduler().runTaskLater(plugin, () -> tell(news.remove(key)), NEWS_TICKS);
        }
        if (!waiting.names().contains(name)) {
            waiting.names().add(name);
        }
    }

    /** The Nether and End tabs, and the three steps of the story that say where a player has got to. */
    private static boolean tellsWhere(NamespacedKey key) {
        if (!key.getNamespace().equals(NamespacedKey.MINECRAFT)) {
            return false;
        }
        String path = key.getKey();
        return path.startsWith("nether/") || path.startsWith("end/") || path.equals("story/enter_the_nether")
                || path.equals("story/follow_ender_eye") || path.equals("story/enter_the_end");
    }

    private void tell(News told) {
        if (told == null || told.names().isEmpty() || !plugin.game().isActive()) {
            return;
        }
        int living = plugin.game().living().size();
        String who = told.names().size() > 3 && told.names().size() >= living ? "everyone" : String.join(", ", told.names());
        Component line = Text.mm((told.challenge() ? "<dark_purple>" : "<green>") + "<title><dark_gray>: <gray><who>",
                "title", told.title(), "who", who);
        for (Player online : plugin.game().audience()) {
            online.sendMessage(line);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        com.eldor.speedrunimpostor.util.Unhurt.joined(plugin, event.getPlayer());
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
    /** Living players who pressed the swap key without sneaking: the tick, and the hotbar slot they held. */
    private final Map<UUID, int[]> swapped = new HashMap<>();

    /**
     * Sneak + swap-hands is the kill key, and it has to look the same whoever presses it. If a
     * crewmate's items swapped while an impostor's stayed put, anyone could prove they are crew
     * by pressing it in front of the others. So for every living player in a match the swap is
     * held back while they sneak, and only an impostor (or the Sheriff) gets a kill out of it.
     */
    private boolean chordApplies(Player player) {
        return plugin.settings().killHotkey && plugin.game().isActive() && plugin.game().isLiving(player.getUniqueId());
    }

    @EventHandler(ignoreCancelled = true)
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (!chordApplies(player)) {
            return;
        }
        if (player.isSneaking()) {
            event.setCancelled(true);
            if (plugin.kills().isKiller(player)) {
                plugin.kills().attempt(player);
            }
        } else {
            swapped.put(player.getUniqueId(), new int[] {Bukkit.getCurrentTick(), player.getInventory().getHeldItemSlot()});
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onSneak(PlayerToggleSneakEvent event) {
        Player player = event.getPlayer();
        int[] swap = swapped.remove(player.getUniqueId());
        if (swap == null || !event.isSneaking() || Bukkit.getCurrentTick() - swap[0] > CHORD_TICKS || !chordApplies(player)) {
            return;
        }
        // The swap went through a moment ago; it was meant as the kill key, so it is put back.
        PlayerInventory inventory = player.getInventory();
        if (inventory.getHeldItemSlot() == swap[1]) {
            ItemStack main = inventory.getItemInMainHand();
            inventory.setItemInMainHand(inventory.getItemInOffHand());
            inventory.setItemInOffHand(main);
        }
        if (plugin.kills().isKiller(player)) {
            plugin.kills().attempt(player);
        }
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
                PlayerData reporter = plugin.game().get(player);
                if (reporter != null && reporter.isImpostor()) {
                    // A click on a body can land through a wall or by accident; an impostor who
                    // reports one by mistake starts a meeting about their own kill. Nobody else
                    // can see the question, so it gives nothing away.
                    ConfirmMenu.openReport(plugin, player, body);
                } else {
                    plugin.meetings().report(player, body);
                }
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

    /**
     * A plugin that guards the lobby may refuse every living thing that spawns there: WorldGuard
     * does, with mob-spawning denied on a region, and to it a copy of a player is a mob like any
     * other. What this plugin spawns itself (a body, a copy of a player in the game room) is
     * let through all the same. Last of all listeners, so that it has the last word.
     */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onOwnSpawn(org.bukkit.event.entity.EntitySpawnEvent event) {
        if (event.isCancelled() && plugin.isOurs(event.getEntity())) {
            event.setCancelled(false);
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
        if (!game.isActive() || !(event.getEntity() instanceof Player victim)) {
            return;
        }
        Entity damager = event.getDamager();
        Player attacker = damager instanceof Player direct ? direct
                : damager instanceof Projectile projectile && projectile.getShooter() instanceof Player shooter ? shooter : null;
        if (attacker == null || attacker == victim) {
            return;
        }
        boolean both = game.get(victim) != null && game.get(attacker) != null;
        // With the game room the lobby and the match meet in the meeting room: neither can hurt the other.
        boolean across = plugin.room().inUse() && (game.get(victim) != null) != (game.get(attacker) != null);
        if (across || (plugin.settings().disablePvp && both)) {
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
        if (!game.isActive()) {
            return;
        }
        if (!game.concerns(event.getPlayer())) {
            // In the lobby while a match is on (the game room): the lobby talks, and the living of the match do not hear it.
            event.viewers().removeIf(viewer -> viewer instanceof Player player && game.isLiving(player.getUniqueId()));
            return;
        }
        if (!isGhost(event.getPlayer())) {
            // The living are heard by the match, not by the lobby.
            event.viewers().removeIf(viewer -> viewer instanceof Player player && !game.concerns(player));
            return;
        }
        // A ghost is heard by the other ghosts: not by the living, and not by the lobby, which could pass it on.
        event.viewers().removeIf(viewer -> viewer instanceof Player player && (game.isLiving(player.getUniqueId()) || !game.concerns(player)));
        event.renderer((source, displayName, message, viewer) ->
                Text.mm("<dark_gray>[Ghost] <gray><name>: ", "name", source.getName()).append(message.color(NamedTextColor.GRAY)));
    }

    @EventHandler(ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        if (!plugin.game().isActive() || !isGhost(event.getPlayer()) || !plugin.game().concerns(event.getPlayer())) {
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
