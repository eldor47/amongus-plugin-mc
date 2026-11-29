package com.eldor.speedrunimpostor.game;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.game.SabotageManager.SabotageType;
import com.eldor.speedrunimpostor.util.Text;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.UUID;

/**
 * The sabotages that are more than a nuisance.
 *
 * <ul>
 * <li><b>Build Up</b> and <b>Reactor Meltdown</b> can each be used once a match, and whoever
 * fails them is eliminated for good: Build Up wants every crewmate a hundred blocks above where
 * they stood within two minutes (under the roof in the Nether); Reactor Meltdown wants two
 * players standing at the Depot and at the Signal Fire at the same moment.</li>
 * <li><b>The clean-ups</b> leave a site of the set the crew is at in a mess, with a few mobs in
 * it. Until the crew has cleared it, no portal works and everyone is slowed. A meeting does not
 * end one: the mess is still there afterwards.</li>
 * </ul>
 */
public final class Crises implements Listener {

    /** In the Nether a Build Up never asks for more than this height: the bedrock roof is at 128. */
    private static final int NETHER_TOP = 120;
    /** How close to a reactor spot counts as standing at it. */
    private static final double AT_SPOT = 2.5;
    /** How many seconds both reactor spots have to be held together. */
    private static final int HOLD = 2;
    /** How far round a site the mess lies, sideways. */
    private static final int MESS_REACH = 3;
    /** A mob of a mess further than this from its site is put back. */
    private static final int MESS_LEASH = 16;

    private final SpeedrunImpostorPlugin plugin;
    private final NamespacedKey mobKey;
    /** The sabotages that may be used once a match and have been. */
    private final Set<SabotageType> used = EnumSet.noneOf(SabotageType.class);
    /** True while an admin's test is running: nobody is eliminated, the admins are told who would have been. */
    private boolean test;

    // Build Up
    private final Map<UUID, Integer> heights = new HashMap<>();
    private final Set<UUID> high = new HashSet<>();
    private final Map<UUID, BossBar> buildBars = new HashMap<>();

    // Reactor Meltdown
    private Sites.Site depot;
    private Sites.Site fire;
    private int held;
    private BossBar reactorBar;

    // A clean-up
    private SabotageType mess;
    private Sites.Site messSite;
    private Material junk;
    /** Blocks of the junk's kind that were there before the mess: they are not part of it. */
    private final Set<Location> before = new HashSet<>();
    private final Set<UUID> messMobs = new HashSet<>();
    private BossBar messBar;
    private final Map<UUID, Integer> toldLocked = new HashMap<>();

    public Crises(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
        this.mobKey = new NamespacedKey(plugin, "mess-mob");
    }

    static boolean onceAMatch(SabotageType type) {
        return type == SabotageType.BUILD_UP || type == SabotageType.REACTOR;
    }

    static boolean cleanUp(SabotageType type) {
        return type == SabotageType.SPILL || type == SabotageType.SMOTHER || type == SabotageType.CAVE_IN;
    }

    private static Sites.Kind siteOf(SabotageType type) {
        return switch (type) {
            case SPILL -> Sites.Kind.DEPOT;
            case SMOTHER -> Sites.Kind.FIRE;
            default -> Sites.Kind.DIG;
        };
    }

    boolean used(SabotageType type) {
        return used.contains(type);
    }

    /** Why this sabotage cannot be used now, or null. A test by an admin ignores the once-a-match rule. */
    String refusal(SabotageType type, boolean adminTest) {
        if (onceAMatch(type) && used.contains(type) && !adminTest) {
            return "<red>" + type.display + " can be used once a match, and has been.";
        }
        Sites sites = plugin.tasks().sites();
        if (type == SabotageType.REACTOR && sites.busiestSet(Sites.Kind.DEPOT, Sites.Kind.FIRE) == null) {
            return "<red>There is no Depot and Signal Fire near the crew for a meltdown.";
        }
        if (cleanUp(type)) {
            if (mess != null) {
                return "<red>" + messSite.name().substring(4) + " still needs cleaning up first.";
            }
            if (sites.busiestSet(siteOf(type)) == null) {
                return "<red>There is no " + siteOf(type).title + " near the crew.";
            }
        }
        return null;
    }

    /** True while the emergency button may not be pressed: the deadly sabotages have to be faced. */
    boolean blocksMeetings(SabotageType active) {
        return active == SabotageType.BUILD_UP || active == SabotageType.REACTOR;
    }

    /** Whether no portal works: a site is in a mess. */
    public boolean portalsLocked() {
        return mess != null;
    }

    // ------------------------------------------------------------------ starting

    /** Starts one. adminTest: an admin's test, which eliminates nobody. Returns a line for everyone, or null. */
    String start(SabotageType type, boolean adminTest) {
        if (onceAMatch(type) && !adminTest) {
            used.add(type);
        }
        test = adminTest;
        return switch (type) {
            case BUILD_UP -> buildUp();
            case REACTOR -> reactor();
            default -> makeMess(type);
        };
    }

    private String buildUp() {
        int blocks = Math.max(10, plugin.getConfig().getInt("sabotage.abilities.build-up.blocks", 100));
        boolean impostorsToo = plugin.settings().ability(SabotageType.BUILD_UP).affectImpostor;
        heights.clear();
        high.clear();
        for (PlayerData pd : plugin.game().living()) {
            Player player = pd.player();
            if (player == null || player.isDead()) {
                continue;
            }
            World world = player.getWorld();
            int top = world.getEnvironment() == World.Environment.NETHER ? NETHER_TOP : world.getMaxHeight() - 2;
            int target = Math.min(player.getLocation().getBlockY() + blocks, top);
            heights.put(pd.id, target);
            // The impostors see a height to reach too, so that they can be seen building, but nothing happens to them.
            if (pd.isImpostor() && !impostorsToo) {
                continue;
            }
            if (player.getLocation().getY() >= target) {
                high.add(pd.id);
            }
        }
        return "<gray>Reach the height on the bar at the top of your screen, about " + blocks + " blocks up, before the time runs out, or be eliminated.";
    }

    private String reactor() {
        List<Sites.Site> pair = plugin.tasks().sites().busiestSet(Sites.Kind.DEPOT, Sites.Kind.FIRE);
        depot = pair == null ? null : pair.get(0);
        fire = pair == null ? null : pair.get(1);
        held = 0;
        reactorBar = BossBar.bossBar(Text.mm("<red>Reactor Meltdown"), 1f, BossBar.Color.RED, BossBar.Overlay.PROGRESS);
        if (depot == null) {
            return null;
        }
        return "<gray>Two players must stand at <yellow>the Depot</yellow> (<white>" + depot.coords() + "</white>) and <gold>the Signal Fire</gold> (<white>"
                + fire.coords() + "</white>) at the same time. Every crewmate who is at neither when the time runs out is eliminated.";
    }

    private String makeMess(SabotageType type) {
        Sites.Kind kind = siteOf(type);
        List<Sites.Site> set = plugin.tasks().sites().busiestSet(kind);
        if (set == null) {
            return null;
        }
        Sites.Site site = set.get(0);
        mess = type;
        messSite = site;
        junk = switch (type) {
            case SPILL -> Material.COBWEB;
            case SMOTHER -> Material.GRAVEL;
            default -> Material.COBBLESTONE;
        };
        int count = type == SabotageType.SPILL ? 12 : 16;
        EntityType mobType = switch (type) {
            case SPILL -> EntityType.SPIDER;
            case SMOTHER -> EntityType.HUSK;
            default -> EntityType.CAVE_SPIDER;
        };
        Location middle = site.location();
        World world = middle.getWorld();
        before.clear();
        for (Block block : box(middle)) {
            if (block.getType() == junk) {
                before.add(block.getLocation());
            }
        }
        List<Block> room = new ArrayList<>();
        for (int dy = 0; dy <= 2; dy++) {
            for (int dx = -MESS_REACH; dx <= MESS_REACH; dx++) {
                for (int dz = -MESS_REACH; dz <= MESS_REACH; dz++) {
                    Block block = middle.getBlock().getRelative(dx, dy, dz);
                    if ((block.getType().isAir() || block.isReplaceable()) && !block.isLiquid() && !plugin.tasks().sites().owns(block)) {
                        room.add(block);
                    }
                }
            }
        }
        Collections.shuffle(room);
        // Low first, so that most of it is in the way rather than up in the air.
        room.sort((a, b) -> Integer.compare(a.getY(), b.getY()));
        List<Block> chosen = new ArrayList<>(room.subList(0, Math.min(room.size(), count * 2)));
        Collections.shuffle(chosen);
        for (Block block : chosen.subList(0, Math.min(chosen.size(), count))) {
            block.setType(junk, true);
        }
        messMobs.clear();
        for (int i = 0; i < 2; i++) {
            Location free = com.eldor.speedrunimpostor.util.SafeLocations.findNear(middle.clone().add((i - 0.5) * 2, 0, 0), 4, 3);
            Entity mob = world.spawnEntity(free != null ? free : middle.clone().add((i - 0.5) * 2, 0, 0), mobType);
            mob.getPersistentDataContainer().set(mobKey, PersistentDataType.STRING, plugin.game().matchId());
            if (mob instanceof Mob living) {
                living.setRemoveWhenFarAway(false);
                if (living.getEquipment() != null) {
                    living.getEquipment().setHelmet(new ItemStack(Material.LEATHER_HELMET));
                    living.getEquipment().setHelmetDropChance(0f);
                }
            }
            messMobs.add(mob.getUniqueId());
        }
        messBar = BossBar.bossBar(Text.mm("<red>Clean up"), 1f, BossBar.Color.YELLOW, BossBar.Overlay.PROGRESS);
        String what = switch (type) {
            case SPILL -> "cobwebs and spiders";
            case SMOTHER -> "gravel and husks";
            default -> "cobblestone and cave spiders";
        };
        return "<gray>" + site.name().substring(0, 1).toUpperCase() + site.name().substring(1) + " at <white>" + site.coords() + "</white> is full of " + what
                + ". Until it is cleared, <red>no portal works</red> and everyone is slowed.";
    }

    /** Where the mess of a site is looked for: a little wider than where it was put, for gravel that fell. */
    private static List<Block> box(Location middle) {
        List<Block> out = new ArrayList<>();
        for (int dy = -2; dy <= 3; dy++) {
            for (int dx = -MESS_REACH - 1; dx <= MESS_REACH + 1; dx++) {
                for (int dz = -MESS_REACH - 1; dz <= MESS_REACH + 1; dz++) {
                    out.add(middle.getBlock().getRelative(dx, dy, dz));
                }
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ every second

    /** Once a match second. active is the running sabotage; left, the seconds it has left. Returns true when it was dealt with early. */
    boolean tick(SabotageType active, int left, int duration) {
        tickMess();
        if (active == SabotageType.BUILD_UP) {
            tickBuildUp(left, duration);
        } else if (active == SabotageType.REACTOR) {
            return tickReactor(left, duration);
        }
        return false;
    }

    private void tickBuildUp(int left, int duration) {
        boolean impostorsToo = plugin.settings().ability(SabotageType.BUILD_UP).affectImpostor;
        for (Map.Entry<UUID, Integer> entry : heights.entrySet()) {
            Player player = Bukkit.getPlayer(entry.getKey());
            PlayerData pd = plugin.game().get(entry.getKey());
            if (player == null || pd == null || !pd.alive) {
                continue;
            }
            int target = entry.getValue();
            boolean counts = !pd.isImpostor() || impostorsToo;
            if (player.getLocation().getY() >= target && !player.isDead() && high.add(entry.getKey())) {
                player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.4f);
            }
            if (!counts && player.getLocation().getY() >= target) {
                high.add(entry.getKey());
            }
            BossBar bar = buildBars.computeIfAbsent(entry.getKey(), id -> BossBar.bossBar(Text.mm(""), 0f, BossBar.Color.RED, BossBar.Overlay.PROGRESS));
            if (high.contains(entry.getKey())) {
                bar.name(Text.mm("<green>High enough. <gray>Hold on: <white>" + Text.time(left)));
                bar.color(BossBar.Color.GREEN);
                bar.progress(1f);
            } else {
                int below = Math.max(0, target - player.getLocation().getBlockY());
                bar.name(Text.mm("<red><bold>BUILD UP</bold> <white>to Y " + target + "<gray>: " + below + " blocks to go, <white>" + Text.time(left)));
                bar.progress(Math.max(0f, Math.min(1f, left / (float) Math.max(1, duration))));
            }
            player.showBossBar(bar);
        }
    }

    private boolean at(Sites.Site site, Player player) {
        Location spot = site.location();
        return player.getWorld() == spot.getWorld() && player.getLocation().distanceSquared(spot) <= AT_SPOT * AT_SPOT;
    }

    private boolean manned(Sites.Site site) {
        for (PlayerData pd : plugin.game().living()) {
            Player player = pd.player();
            if (player != null && !player.isDead() && at(site, player)) {
                return true;
            }
        }
        return false;
    }

    private boolean tickReactor(int left, int duration) {
        if (depot == null) {
            return false;
        }
        boolean atDepot = manned(depot);
        boolean atFire = manned(fire);
        held = atDepot && atFire ? held + 1 : 0;
        if (held >= HOLD) {
            hideAll(reactorBar);
            reactorBar = null;
            plugin.game().broadcast(Text.prefixed("<green>The reactor is stable again. <gray>Nobody is eliminated."));
            for (Player online : Bukkit.getOnlinePlayers()) {
                online.playSound(online.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 0.8f, 1.2f);
            }
            return true;
        }
        reactorBar.name(Text.mm("<red><bold>REACTOR</bold> " + (atDepot ? "<green>Depot ✔" : "<yellow>Depot ✘") + " "
                + (atFire ? "<green>Signal Fire ✔" : "<gold>Signal Fire ✘") + " <white>" + Text.time(left)));
        reactorBar.progress(Math.max(0f, Math.min(1f, left / (float) Math.max(1, duration))));
        for (PlayerData pd : plugin.game().participants()) {
            Player player = pd.player();
            if (player != null) {
                player.showBossBar(reactorBar);
            }
        }
        if (left % 10 == 0 || left <= 5) {
            for (Player online : Bukkit.getOnlinePlayers()) {
                online.playSound(online.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.7f, 0.6f);
            }
        }
        return false;
    }

    /** How much of the mess is left: its blocks and its mobs. */
    private int[] messLeft() {
        int blocks = 0;
        for (Block block : box(messSite.location())) {
            if (block.getType() == junk && !before.contains(block.getLocation()) && !plugin.tasks().sites().owns(block)) {
                blocks++;
            }
        }
        int mobs = 0;
        for (UUID id : messMobs) {
            Entity mob = Bukkit.getEntity(id);
            if (mob != null && mob.isValid() && !mob.isDead()) {
                mobs++;
                if (mob.getWorld() != messSite.world() || mob.getLocation().distanceSquared(messSite.location()) > MESS_LEASH * MESS_LEASH) {
                    Location back = com.eldor.speedrunimpostor.util.SafeLocations.findNear(messSite.location(), 4, 3);
                    mob.teleport(back != null ? back : messSite.location());
                }
            }
        }
        return new int[] {blocks, mobs};
    }

    private void tickMess() {
        if (mess == null || !plugin.game().isActive()) {
            return;
        }
        int[] left = messLeft();
        if (left[0] == 0 && left[1] == 0) {
            String name = messSite.name();
            endMess();
            plugin.game().broadcast(Text.prefixed("<green>" + name.substring(0, 1).toUpperCase() + name.substring(1) + " is clean.</green> <gray>Portals work again."));
            for (Player online : Bukkit.getOnlinePlayers()) {
                online.playSound(online.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.6f, 1.1f);
            }
            return;
        }
        int level = Math.max(1, plugin.getConfig().getInt("sabotage.abilities." + mess.configKey + ".slowness-level", 1));
        messBar.name(Text.mm("<yellow>Clean up " + messSite.name() + " <white>" + messSite.coords() + "<gray>: <white>" + left[0] + "</white> blocks, <white>"
                + left[1] + "</white> mobs. <red>Portals locked"));
        for (PlayerData pd : plugin.game().participants()) {
            Player player = pd.player();
            if (player == null) {
                continue;
            }
            player.showBossBar(messBar);
            if (pd.alive && player.getGameMode() != GameMode.SPECTATOR) {
                player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 50, level - 1, false, false, true));
            }
        }
    }

    // ------------------------------------------------------------------ ending

    /** Build Up or the meltdown is over. ranOut: its time is up (not a meeting, not the end of the match). */
    void finish(SabotageType type, boolean ranOut) {
        if (type == SabotageType.BUILD_UP) {
            List<PlayerData> failed = new ArrayList<>();
            boolean impostorsToo = plugin.settings().ability(SabotageType.BUILD_UP).affectImpostor;
            for (UUID id : heights.keySet()) {
                PlayerData pd = plugin.game().get(id);
                if (pd != null && pd.alive && !high.contains(id) && (!pd.isImpostor() || impostorsToo)) {
                    failed.add(pd);
                }
            }
            for (BossBar bar : buildBars.values()) {
                hideAll(bar);
            }
            buildBars.clear();
            heights.clear();
            high.clear();
            if (ranOut) {
                eliminate(failed, "did not build up in time");
            }
        } else if (type == SabotageType.REACTOR) {
            List<PlayerData> failed = new ArrayList<>();
            if (reactorBar != null && depot != null) {
                for (PlayerData pd : plugin.game().living()) {
                    Player player = pd.player();
                    if (pd.isImpostor() || (player != null && !player.isDead() && (at(depot, player) || at(fire, player)))) {
                        continue;
                    }
                    failed.add(pd);
                }
            }
            boolean blewUp = reactorBar != null;
            hideAll(reactorBar);
            reactorBar = null;
            if (ranOut && blewUp) {
                for (Player online : Bukkit.getOnlinePlayers()) {
                    online.playSound(online.getLocation(), Sound.ENTITY_GENERIC_EXPLODE, 1f, 0.5f);
                }
                eliminate(failed, "was caught in the meltdown");
            }
        }
    }

    private void eliminate(List<PlayerData> failed, String what) {
        if (failed.isEmpty()) {
            return;
        }
        StringJoiner names = new StringJoiner(", ");
        failed.forEach(pd -> names.add(pd.name));
        if (test) {
            plugin.game().broadcast(Text.prefixed("<gray>(A test.) Out, had it been real: <white><names></white>.", "names", names.toString()));
            return;
        }
        for (PlayerData pd : failed) {
            if (!plugin.game().isActive()) {
                return;
            }
            Player player = pd.player();
            if (player != null) {
                Location at = player.getLocation().add(0, 1, 0);
                at.getWorld().spawnParticle(Particle.EXPLOSION_EMITTER, at, 1);
            }
            plugin.game().broadcast(Text.prefixed("<red><name></red> <gray>" + what + ", and is out.", "name", pd.name));
            plugin.game().eliminate(pd, GameManager.Cause.SABOTAGED, null);
        }
    }

    private void endMess() {
        if (messBar != null) {
            hideAll(messBar);
        }
        messBar = null;
        for (UUID id : messMobs) {
            Entity mob = Bukkit.getEntity(id);
            if (mob != null) {
                mob.remove();
            }
        }
        messMobs.clear();
        mess = null;
        messSite = null;
        before.clear();
        toldLocked.clear();
    }

    /** The match is over or a new one begins: everything is taken away, the mess too. */
    void reset() {
        if (mess != null && messSite != null && Bukkit.getWorld(messSite.world().getUID()) != null) {
            for (Block block : box(messSite.location())) {
                if (block.getType() == junk && !before.contains(block.getLocation()) && !plugin.tasks().sites().owns(block)) {
                    block.setType(Material.AIR, false);
                }
            }
        }
        endMess();
        for (BossBar bar : buildBars.values()) {
            hideAll(bar);
        }
        buildBars.clear();
        heights.clear();
        high.clear();
        hideAll(reactorBar);
        reactorBar = null;
        depot = null;
        fire = null;
        used.clear();
        test = false;
    }

    private static void hideAll(BossBar bar) {
        if (bar == null) {
            return;
        }
        for (Player online : Bukkit.getOnlinePlayers()) {
            online.hideBossBar(bar);
        }
    }

    // ------------------------------------------------------------------ the locked portals

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPortal(PlayerPortalEvent event) {
        Player player = event.getPlayer();
        if (mess == null || !plugin.game().isActive() || plugin.game().get(player) == null) {
            return;
        }
        event.setCancelled(true);
        int now = Bukkit.getCurrentTick();
        Integer last = toldLocked.put(player.getUniqueId(), now);
        if (last == null || now - last > 60) {
            player.sendMessage(Text.prefixed("<red>The portals are locked</red> <gray>until <site> at <white><coords></white> is cleaned up.",
                    "site", messSite.name(), "coords", messSite.coords()));
        }
    }

    /** Whether this entity is a mob of a mess: it is not a bounty, and nothing to be paid for. */
    public boolean isMessMob(Entity entity) {
        return entity instanceof LivingEntity && entity.getPersistentDataContainer().has(mobKey, PersistentDataType.STRING);
    }
}
