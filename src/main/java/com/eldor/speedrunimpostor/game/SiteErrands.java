package com.eldor.speedrunimpostor.game;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.game.TaskManager.PlayerTask;
import com.eldor.speedrunimpostor.game.TaskManager.TaskType;
import com.eldor.speedrunimpostor.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FireworkEffect;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Firework;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityUnleashEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.PlayerLeashEntityEvent;
import org.bukkit.event.player.PlayerUnleashEntityEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The tasks that take two sites, and the flare of a visual task.
 *
 * <ul>
 * <li><b>CALIBRATE</b>: the player stands at one of its two sites while anybody else alive stands
 * at the other, for {@value #HOLD} seconds together.</li>
 * <li><b>CARRY</b>: a data disk is picked up at the first site and brought to the second. Dying
 * loses it; nothing else does, and it cannot be dropped or put away.</li>
 * <li><b>ESCORT</b>: a mob on a lead is walked from the first site to the second. A lead that
 * snaps ties itself again when the player comes back to the mob; a mob that dies has to be
 * fetched again from the first site.</li>
 * <li>A task marked <b>visual</b> sends a firework up over its site when a crewmate finishes it.
 * An impostor's never does.</li>
 * </ul>
 */
public final class SiteErrands implements Listener {

    /** Seconds both sites of a calibration have to be held together. */
    static final int HOLD = 3;
    public static final int HOLD_SECONDS = HOLD;
    /** How close to a site counts as being at it. */
    private static final double AT = 3.5;
    /** How close a player has to come to a mob that got loose for the lead to tie itself again. */
    private static final double RETIE = 5;

    private final SpeedrunImpostorPlugin plugin;
    private final NamespacedKey diskKey;
    private final NamespacedKey escortKey;
    private final NamespacedKey flareKey;
    /** Every escorted mob, with the player who leads it. */
    private final Map<UUID, UUID> escorts = new HashMap<>();

    public SiteErrands(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
        this.diskKey = new NamespacedKey(plugin, "data-disk");
        this.escortKey = new NamespacedKey(plugin, "escort");
        this.flareKey = new NamespacedKey(plugin, "task-flare");
    }

    static boolean twoSites(TaskType type) {
        return type == TaskType.CALIBRATE || type == TaskType.CARRY || type == TaskType.ESCORT;
    }

    private static boolean at(Player player, Sites.Site site) {
        if (site == null) {
            return false;
        }
        Location spot = site.location();
        return player.getWorld() == spot.getWorld() && player.getLocation().distanceSquared(spot) <= AT * AT;
    }

    // ------------------------------------------------------------------ every second

    /** One second of a two-site task. True when it is done now. */
    boolean tick(PlayerData pd, Player player, PlayerTask task) {
        if (task.site == null || task.site2 == null) {
            return false;
        }
        return switch (task.def.type) {
            case CALIBRATE -> calibrate(pd, player, task);
            case CARRY -> carry(player, task);
            case ESCORT -> escort(player, task);
            default -> false;
        };
    }

    private boolean calibrate(PlayerData pd, Player player, PlayerTask task) {
        Sites.Site mine = at(player, task.site) ? task.site : at(player, task.site2) ? task.site2 : null;
        if (mine == null) {
            task.held = 0;
            return false;
        }
        Sites.Site other = mine == task.site ? task.site2 : task.site;
        boolean helped = false;
        for (PlayerData living : plugin.game().living()) {
            Player them = living.player();
            if (living != pd && them != null && !them.isDead() && at(them, other)) {
                helped = true;
                break;
            }
        }
        task.held = helped ? task.held + 1 : 0;
        if (task.held >= HOLD) {
            return true;
        }
        player.sendActionBar(Text.mm(helped ? "<green>Calibrating... <white>" + task.held + "/" + HOLD
                : "<yellow>Calibrating: <gray>someone has to stand at <white><site></white> (<coords>) at the same time",
                "site", other.name(), "coords", other.coords()));
        return false;
    }

    private boolean carry(Player player, PlayerTask task) {
        boolean holding = hasDisk(player);
        if (task.carrying && !holding) {
            task.carrying = false;
            player.sendMessage(Text.prefixed("<red>The data disk is lost.</red> <gray>Fetch another at <white><site></white> (<coords>).",
                    "site", task.site.name(), "coords", task.site.coords()));
        }
        if (!task.carrying && at(player, task.site)) {
            if (giveDisk(player)) {
                task.carrying = true;
                player.playSound(player.getLocation(), Sound.ITEM_ARMOR_EQUIP_IRON, 0.8f, 1.3f);
                player.sendMessage(Text.prefixed("<gray>You have the data disk. Bring it to <white><site></white> (<coords>). Dying loses it.",
                        "site", task.site2.name(), "coords", task.site2.coords()));
            } else {
                player.sendActionBar(Text.mm("<red>No room for the data disk: free a slot."));
            }
            return false;
        }
        if (task.carrying && at(player, task.site2)) {
            takeDisk(player);
            task.carrying = false;
            return true;
        }
        return false;
    }

    private boolean escort(Player player, PlayerTask task) {
        Entity mob = task.escort == null ? null : Bukkit.getEntity(task.escort);
        if (task.escort != null && (mob == null || !mob.isValid() || mob.isDead())) {
            escorts.remove(task.escort);
            task.escort = null;
            mob = null;
            player.sendMessage(Text.prefixed("<red>Your <mob> is gone.</red> <gray>Fetch another at <white><site></white> (<coords>).",
                    "mob", mobName(task), "site", task.site.name(), "coords", task.site.coords()));
        }
        if (mob == null) {
            if (at(player, task.site)) {
                // Beside the site, not in it: its spot is inside what it is built of (the hay bale of a fire).
                Location spawn = com.eldor.speedrunimpostor.util.SafeLocations.findNear(task.site.location(), 4, 3);
                if (spawn == null) {
                    spawn = player.getLocation();
                }
                EntityType type = task.def.escortMob();
                Entity spawned = spawn.getWorld().spawnEntity(spawn, type);
                spawned.getPersistentDataContainer().set(escortKey, PersistentDataType.STRING, player.getUniqueId().toString());
                // A tag a command can find it by: /kill @e[tag=sri_escort] and the like.
                spawned.addScoreboardTag("sri_escort");
                if (spawned instanceof Mob living) {
                    living.setRemoveWhenFarAway(false);
                    living.setLeashHolder(player);
                }
                task.escort = spawned.getUniqueId();
                escorts.put(spawned.getUniqueId(), player.getUniqueId());
                player.playSound(player.getLocation(), Sound.ITEM_LEAD_TIED, 1f, 1f);
                player.sendMessage(Text.prefixed("<gray>Lead the <mob> to <white><site></white> (<coords>). If it dies, you start again here.",
                        "mob", mobName(task), "site", task.site2.name(), "coords", task.site2.coords()));
            }
            return false;
        }
        if (mob instanceof LivingEntity living && !living.isLeashed() && mob.getWorld() == player.getWorld()
                && mob.getLocation().distanceSquared(player.getLocation()) <= RETIE * RETIE) {
            living.setLeashHolder(player);
            player.playSound(player.getLocation(), Sound.ITEM_LEAD_TIED, 0.8f, 1f);
        }
        Location there = task.site2.location();
        if (mob.getWorld() == there.getWorld() && mob.getLocation().distanceSquared(there) <= AT * AT) {
            escorts.remove(mob.getUniqueId());
            mob.remove();
            task.escort = null;
            return true;
        }
        return false;
    }

    private static String mobName(PlayerTask task) {
        return task.def.escortMob().getKey().getKey().replace('_', ' ');
    }

    /**
     * Once a second, after every task: what nobody needs any more goes. A mob whose task is
     * done, swapped, given up or whose player is out; a disk nobody is carrying for a task.
     */
    void sweep() {
        escorts.entrySet().removeIf(entry -> {
            PlayerData pd = plugin.game().get(entry.getValue());
            boolean wanted = pd != null && pd.alive && pd.tasks.stream().anyMatch(task -> entry.getKey().equals(task.escort));
            if (!wanted) {
                Entity mob = Bukkit.getEntity(entry.getKey());
                if (mob != null) {
                    mob.remove();
                }
            }
            return !wanted;
        });
        for (Player player : Bukkit.getOnlinePlayers()) {
            PlayerData pd = plugin.game().get(player);
            boolean wanted = pd != null && pd.alive && pd.tasks.stream().anyMatch(task -> task.def.type == TaskType.CARRY && task.carrying);
            if (!wanted && hasDisk(player)) {
                takeDisk(player);
            }
        }
    }

    /** The match is over: every escorted mob and every disk goes. */
    void clear() {
        for (UUID id : escorts.keySet()) {
            Entity mob = Bukkit.getEntity(id);
            if (mob != null) {
                mob.remove();
            }
        }
        escorts.clear();
        for (Player player : Bukkit.getOnlinePlayers()) {
            takeDisk(player);
        }
    }

    // ------------------------------------------------------------------ the disk

    public boolean isDisk(ItemStack item) {
        return item != null && item.getType() == Material.MUSIC_DISC_13 && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(diskKey, PersistentDataType.BYTE);
    }

    private boolean hasDisk(Player player) {
        for (ItemStack item : player.getInventory().getContents()) {
            if (isDisk(item)) {
                return true;
            }
        }
        return isDisk(player.getItemOnCursor());
    }

    private boolean giveDisk(Player player) {
        ItemStack disk = com.eldor.speedrunimpostor.gui.Icons.item(Material.MUSIC_DISC_13, Text.mm("<!italic><aqua>Data disk"),
                List.of(Text.mm("<!italic><gray>Bring it to the site your task names."), Text.mm("<!italic><dark_gray>Lost if you die.")));
        ItemMeta meta = disk.getItemMeta();
        meta.getPersistentDataContainer().set(diskKey, PersistentDataType.BYTE, (byte) 1);
        disk.setItemMeta(meta);
        return player.getInventory().addItem(disk).isEmpty();
    }

    private void takeDisk(Player player) {
        PlayerInventory inventory = player.getInventory();
        ItemStack[] contents = inventory.getContents();
        for (int i = 0; i < contents.length; i++) {
            if (isDisk(contents[i])) {
                inventory.setItem(i, null);
            }
        }
        if (isDisk(player.getItemOnCursor())) {
            player.setItemOnCursor(null);
        }
    }

    // ------------------------------------------------------------------ the flare

    /** A firework high over the site where a visual task was finished: everyone around can see it. */
    void flare(Sites.Site site) {
        if (site == null) {
            return;
        }
        // Above whatever the site is built of: a rocket that starts inside a block bursts on the spot.
        Location spot = site.location();
        Location at = new Location(spot.getWorld(), spot.getX(), spot.getWorld().getHighestBlockYAt(spot) + 2, spot.getZ());
        at.getWorld().spawn(at, Firework.class, firework -> {
            FireworkMeta meta = firework.getFireworkMeta();
            meta.addEffect(FireworkEffect.builder().with(FireworkEffect.Type.BALL_LARGE).withColor(Color.fromRGB(0x5BD1FF), Color.WHITE)
                    .withFade(Color.fromRGB(0xFFD24A)).trail(true).flicker(true).build());
            meta.setPower(2);
            firework.setFireworkMeta(meta);
            firework.getPersistentDataContainer().set(flareKey, PersistentDataType.BYTE, (byte) 1);
        });
    }

    // ------------------------------------------------------------------ events

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        event.getDrops().removeIf(this::isDisk);
    }

    /** A lead that snaps drops nothing: there is no lead to farm. */
    @EventHandler
    public void onUnleash(EntityUnleashEvent event) {
        if (event.getEntity().getPersistentDataContainer().has(escortKey, PersistentDataType.STRING)) {
            event.setDropLeash(false);
        }
    }

    /** Nobody takes an escorted mob off its lead by hand. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onUntie(PlayerUnleashEntityEvent event) {
        if (event.getEntity().getPersistentDataContainer().has(escortKey, PersistentDataType.STRING)) {
            event.setCancelled(true);
        }
    }

    /** Nor puts it on a lead of their own. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onTie(PlayerLeashEntityEvent event) {
        String owner = event.getEntity().getPersistentDataContainer().get(escortKey, PersistentDataType.STRING);
        if (owner != null && !owner.equals(event.getPlayer().getUniqueId().toString())) {
            event.setCancelled(true);
        }
    }

    /** The flare is for the eyes only. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onFlareHurts(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Firework firework && firework.getPersistentDataContainer().has(flareKey, PersistentDataType.BYTE)) {
            event.setCancelled(true);
        }
    }
}
