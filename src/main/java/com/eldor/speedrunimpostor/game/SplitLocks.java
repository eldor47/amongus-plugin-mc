package com.eldor.speedrunimpostor.game;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.util.SafeLocations;
import com.eldor.speedrunimpostor.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.event.world.PortalCreateEvent;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Optional: the run cannot move on to its next part before the crew has done some of its
 * tasks. No Nether portal lights until the crew meter has reached one mark, and no eye of
 * ender goes into the End portal until it has reached another. It is the crew's meter that
 * counts, so what an impostor finishes opens nothing. A lock that has opened stays open.
 */
public final class SplitLocks implements Listener {

    public static final String NETHER = "nether";
    public static final String END = "end";

    /** What it takes: a share of the crew meter, or a number of tasks. */
    private record Mark(boolean percent, int amount) {
    }

    private final SpeedrunImpostorPlugin plugin;
    private boolean enabled;
    private final Map<String, Mark> marks = new LinkedHashMap<>();
    private final Set<String> open = new HashSet<>();
    /** When each player was last told that something is locked, so that standing in a portal is not a stream of messages. */
    private final Map<UUID, Long> told = new HashMap<>();

    public SplitLocks(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
        load();
    }

    public void load() {
        marks.clear();
        enabled = plugin.getConfig().getBoolean("tasks.locks.enabled", false);
        for (String id : new String[] {NETHER, END}) {
            String raw = String.valueOf(plugin.getConfig().get("tasks.locks." + id, "0")).trim();
            boolean percent = raw.endsWith("%");
            int amount;
            try {
                amount = Integer.parseInt(percent ? raw.substring(0, raw.length() - 1).trim() : raw);
            } catch (NumberFormatException e) {
                plugin.getLogger().warning("tasks.locks." + id + ": '" + raw + "' is neither a number of tasks (3) nor a share of the crew meter (25%); no lock.");
                continue;
            }
            if (amount > 0) {
                marks.put(id, new Mark(percent, percent ? Math.min(100, amount) : amount));
            }
        }
    }

    /** A new match: everything is locked again. */
    void reset() {
        open.clear();
        told.clear();
    }

    private boolean on() {
        return enabled && plugin.settings().tasksEnabled && plugin.game().isActive();
    }

    /** How many crew tasks this lock takes right now, or 0 when there is no such lock. */
    public int needed(String id) {
        Mark mark = marks.get(id);
        if (mark == null || !on()) {
            return 0;
        }
        int goal = plugin.tasks().meter()[1];
        // Never more than the meter holds, and a share of it is rounded up.
        return mark.percent() ? (goal * mark.amount() + 99) / 100 : Math.min(mark.amount(), goal);
    }

    public boolean locked(String id) {
        return on() && !open.contains(id) && plugin.tasks().meter()[0] < needed(id);
    }

    /** "Nether portals" or "the End portal": what the lock keeps shut. */
    public static String what(String id) {
        return id.equals(END) ? "The End portal" : "Nether portals";
    }

    /** Opens what the crew meter has reached, and tells everyone. Called whenever the meter may have moved. */
    void check() {
        if (!on()) {
            return;
        }
        for (String id : marks.keySet()) {
            if (!open.contains(id) && plugin.tasks().meter()[0] >= needed(id)) {
                open.add(id);
                // At the very start, with nobody on the crew yet, there is nothing to announce.
                if (plugin.game().isRunning() && needed(id) > 0) {
                    plugin.tasks().announce(id.equals(END)
                            ? "<green>Unlocked: <white>the End portal</white> takes eyes of ender now."
                            : "<green>Unlocked: <white>Nether portals</white> can be lit now.");
                }
            }
        }
    }

    private void refuse(Player player, String id) {
        long now = System.currentTimeMillis();
        Long last = told.get(player.getUniqueId());
        if (last != null && now - last < 3000) {
            return;
        }
        told.put(player.getUniqueId(), now);
        int[] meter = plugin.tasks().meter();
        player.sendMessage(Text.prefixed("<red>Locked. <gray><what> <reason> once the crew has finished <white><need></white> tasks (<white><done></white> so far).",
                "what", what(id), "reason", id.equals(END) ? "takes eyes of ender" : "can be lit",
                "need", String.valueOf(needed(id)), "done", String.valueOf(meter[0])));
    }

    private boolean inMatch(World world) {
        return !plugin.worlds().hasWorlds() || plugin.worlds().isMatchWorld(world);
    }

    // ------------------------------------------------------------------ the Nether

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPortalCreate(PortalCreateEvent event) {
        if (event.getReason() != PortalCreateEvent.CreateReason.FIRE || !inMatch(event.getWorld()) || !locked(NETHER)) {
            return;
        }
        event.setCancelled(true);
        if (event.getEntity() instanceof Player player) {
            refuse(player, NETHER);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPortal(PlayerPortalEvent event) {
        Player player = event.getPlayer();
        if (plugin.game().get(player) == null) {
            return;
        }
        World.Environment from = event.getFrom().getWorld().getEnvironment();
        if (event.getCause() == TeleportCause.NETHER_PORTAL && from == World.Environment.NORMAL && locked(NETHER)) {
            // A portal that was lit some other way.
            event.setCancelled(true);
            refuse(player, NETHER);
        } else if (event.getCause() == TeleportCause.END_PORTAL && from != World.Environment.THE_END && locked(END)) {
            // A portal that was filled some other way. They are standing in it, over lava: out of there.
            event.setCancelled(true);
            refuse(player, END);
            Location safe = null;
            for (int distance = 3; distance <= 8 && safe == null; distance++) {
                Location beside = SafeLocations.findNear(player.getLocation().add(distance, 1, 0), 2, 3);
                if (beside != null && beside.getBlock().getType() != Material.END_PORTAL) {
                    safe = beside;
                }
            }
            if (safe != null) {
                Location to = safe;
                Bukkit.getScheduler().runTask(plugin, () -> player.teleport(to));
            }
        }
    }

    // ------------------------------------------------------------------ the End

    @EventHandler(priority = EventPriority.LOW)
    public void onEye(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getClickedBlock() == null
                || event.getClickedBlock().getType() != Material.END_PORTAL_FRAME
                || event.getItem() == null || event.getItem().getType() != Material.ENDER_EYE
                || plugin.game().get(event.getPlayer()) == null || !locked(END)) {
            return;
        }
        event.setCancelled(true);
        refuse(event.getPlayer(), END);
    }
}
