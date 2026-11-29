package com.eldor.speedrunimpostor.game;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.game.TaskManager.Difficulty;
import com.eldor.speedrunimpostor.game.TaskManager.PlayerTask;
import com.eldor.speedrunimpostor.game.TaskManager.TaskDef;
import com.eldor.speedrunimpostor.game.TaskManager.TaskType;
import com.eldor.speedrunimpostor.util.SafeLocations;
import com.eldor.speedrunimpostor.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.AbstractSkeleton;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Hoglin;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.PiglinAbstract;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Bounties: a named mob, tougher than its kind, that waits at a bounty den for whoever is sent
 * to kill it. A bounty comes up as one of a player's tasks, and every few minutes an open one
 * is called out to everyone: the first to kill it takes what it pays.
 *
 * <p>The mob is only there while someone who is after it is near the den. If it dies by
 * anything but that player's hand it is back a little later; if nobody is after it any more
 * it is taken away.
 */
public final class Bounties implements Listener {

    /** One bounty that is out right now: a mob, or a few, at one den. */
    private static final class Hunt {
        final String key;
        final TaskDef def;
        final Sites.Site den;
        final boolean open;
        /** The mobs that are out for it, with the match second each was last not found (-1 = it is there). */
        final Map<UUID, Integer> mobs = new HashMap<>();
        /** How many are still to be killed. */
        int wanted;
        int respawnAt;
        /** The match second somebody was last after it. */
        int seen;
        /** Open bounties: how many of its mobs have been killed, and when it lapses. */
        int killed;
        int until;

        Hunt(String key, TaskDef def, Sites.Site den, boolean open) {
            this.key = key;
            this.def = def;
            this.den = den;
            this.open = open;
        }
    }

    /** The mob appears when a player who is after it is this close to the den. */
    private static final int SPAWN_RANGE = 40;
    /** A mob further than this from its den is put back. */
    private static final int LEASH = 44;
    /** Seconds before a mob that died without counting is back. */
    private static final int RESPAWN = 10;
    /** Seconds a mob may be missing (its chunk unloaded, say) before it is given up. */
    private static final int MISSING = 6;

    private final SpeedrunImpostorPlugin plugin;
    private final TaskManager tasks;
    private final NamespacedKey key;
    private final Map<String, Hunt> hunts = new HashMap<>();
    private Hunt open;
    private int nextOpenAt;

    private boolean openEnabled;
    private int openFirst;
    private int openEvery;
    private int openLasts;
    private Difficulty openPays;
    private int openRolls;

    Bounties(SpeedrunImpostorPlugin plugin, TaskManager tasks) {
        this.plugin = plugin;
        this.tasks = tasks;
        this.key = new NamespacedKey(plugin, "bounty");
    }

    void load(YamlConfiguration file) {
        openEnabled = file.getBoolean("bounties.open.enabled", true);
        openFirst = Math.max(10, file.getInt("bounties.open.first-after-seconds", 240));
        openEvery = Math.max(30, file.getInt("bounties.open.every-seconds", 360));
        openLasts = Math.max(30, file.getInt("bounties.open.lasts-seconds", 300));
        openRolls = Math.max(1, Math.min(5, file.getInt("bounties.open.rolls", 2)));
        try {
            openPays = Difficulty.valueOf(String.valueOf(file.getString("bounties.open.pays", "extreme")).trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            plugin.getLogger().warning("tasks.yml: bounties.open.pays is not one of easy, medium, hard or extreme; using extreme.");
            openPays = Difficulty.EXTREME;
        }
    }

    /** A new match, or the end of one: no bounty is out and no mob of one is left. */
    void reset() {
        for (Hunt hunt : hunts.values()) {
            removeMobs(hunt);
        }
        hunts.clear();
        open = null;
        nextOpenAt = openFirst;
    }

    private void removeMobs(Hunt hunt) {
        for (UUID id : hunt.mobs.keySet()) {
            Entity entity = Bukkit.getEntity(id);
            if (entity != null) {
                entity.remove();
            }
        }
        hunt.mobs.clear();
    }

    /** The open bounty that is out right now, or null. */
    public TaskDef openBounty() {
        return open == null ? null : open.def;
    }

    public Sites.Site openDen() {
        return open == null ? null : open.den;
    }

    /** Match seconds the open bounty still stands. */
    public int openLeft() {
        return open == null ? 0 : Math.max(0, open.until - plugin.game().elapsed());
    }

    // ------------------------------------------------------------------ the clock

    /** Once per match second. */
    void tick(int now) {
        if (!tasks.sites().enabled()) {
            return;
        }
        for (PlayerData pd : plugin.game().living()) {
            for (PlayerTask task : pd.tasks) {
                if (task.def.type != TaskType.BOUNTY || task.site == null) {
                    continue;
                }
                String id = task.def.id + "@" + task.site.id;
                Hunt hunt = hunts.computeIfAbsent(id, name -> new Hunt(name, task.def, task.site, false));
                if (hunt.seen != now) {
                    hunt.seen = now;
                    hunt.wanted = 0;
                }
                hunt.wanted = Math.max(hunt.wanted, task.def.amount - task.progress);
            }
        }
        if (open != null) {
            if (now >= open.until) {
                // Nobody took it. The next one is called out in its own time.
                removeMobs(open);
                hunts.remove(open.key);
                open = null;
                nextOpenAt = now + openEvery;
            } else {
                open.seen = now;
                open.wanted = open.def.amount - open.killed;
            }
        } else if (openEnabled && now >= nextOpenAt && !tasks.jammed()) {
            if (!callOut(null, now)) {
                nextOpenAt = now + 30;
            }
        }
        for (Iterator<Hunt> all = hunts.values().iterator(); all.hasNext(); ) {
            Hunt hunt = all.next();
            if (hunt.seen != now) {
                removeMobs(hunt);
                all.remove();
                continue;
            }
            tend(hunt, now);
        }
    }

    /** Keeps the mobs of one bounty where they belong, and brings out the ones that are missing. */
    private void tend(Hunt hunt, int now) {
        Location den = hunt.den.location();
        for (Iterator<Map.Entry<UUID, Integer>> mobs = hunt.mobs.entrySet().iterator(); mobs.hasNext(); ) {
            Map.Entry<UUID, Integer> mob = mobs.next();
            Entity entity = Bukkit.getEntity(mob.getKey());
            if (entity == null || entity.isDead()) {
                // Not found: dead, or in a chunk that is not loaded. It is given a moment to turn up.
                if (mob.getValue() < 0) {
                    mob.setValue(now);
                } else if (now - mob.getValue() >= MISSING) {
                    mobs.remove();
                }
                continue;
            }
            mob.setValue(-1);
            if (entity.getWorld() != den.getWorld() || entity.getLocation().distanceSquared(den) > LEASH * LEASH) {
                entity.teleport(den);
            }
        }
        if (hunt.mobs.size() >= hunt.wanted || now < hunt.respawnAt || !someoneNear(hunt, den)) {
            return;
        }
        for (int i = hunt.mobs.size(); i < hunt.wanted; i++) {
            Location at = SafeLocations.randomNearby(den, 1, 2.5);
            Entity mob = bring(hunt, at != null ? at : den);
            if (mob != null) {
                hunt.mobs.put(mob.getUniqueId(), -1);
            }
        }
    }

    /** True when a player who is after this bounty is close enough to the den for its mob to be there. */
    private boolean someoneNear(Hunt hunt, Location den) {
        for (PlayerData pd : plugin.game().living()) {
            Player player = pd.player();
            if (player == null || player.isDead() || player.getWorld() != den.getWorld()
                    || player.getLocation().distanceSquared(den) > SPAWN_RANGE * SPAWN_RANGE) {
                continue;
            }
            if (hunt.open || pd.tasks.stream().anyMatch(task -> task.def == hunt.def && task.site == hunt.den)) {
                return true;
            }
        }
        return false;
    }

    private Entity bring(Hunt hunt, Location at) {
        TaskDef def = hunt.def;
        Class<? extends Entity> type = def.mob.getEntityClass();
        if (type == null) {
            return null;
        }
        try {
            return at.getWorld().spawn(at, type, entity -> dress(entity, hunt));
        } catch (RuntimeException e) {
            plugin.getLogger().warning("Bounty '" + def.id + "': could not bring out a " + def.mob + ": " + e);
            hunt.respawnAt = plugin.game().elapsed() + 60;
            return null;
        }
    }

    private void dress(Entity entity, Hunt hunt) {
        TaskDef def = hunt.def;
        entity.getPersistentDataContainer().set(key, PersistentDataType.STRING, plugin.game().matchId() + "|" + hunt.key);
        entity.customName(Text.mm("<red><title>", "title", def.title));
        entity.setCustomNameVisible(true);
        entity.setGlowing(true);
        entity.setPersistent(true);
        if (entity instanceof Ageable ageable) {
            ageable.setAdult();
        }
        if (entity instanceof Zombie zombie) {
            zombie.setShouldBurnInDay(false);
        }
        if (entity instanceof AbstractSkeleton skeleton) {
            skeleton.setShouldBurnInDay(false);
        }
        if (entity instanceof PiglinAbstract piglin) {
            piglin.setImmuneToZombification(true);
        }
        if (entity instanceof Hoglin hoglin) {
            hoglin.setImmuneToZombification(true);
        }
        if (!(entity instanceof LivingEntity living)) {
            return;
        }
        living.setRemoveWhenFarAway(false);
        living.setCanPickupItems(false);
        AttributeInstance health = living.getAttribute(Attribute.MAX_HEALTH);
        if (health != null && def.health > 0) {
            health.setBaseValue(def.health);
            living.setHealth(Math.min(def.health, health.getValue()));
        }
        EntityEquipment gear = living.getEquipment();
        if (gear == null) {
            return;
        }
        if (def.gear != null) {
            gear.setHelmet(piece(def.gear, "HELMET"));
            gear.setChestplate(piece(def.gear, "CHESTPLATE"));
            gear.setLeggings(piece(def.gear, "LEGGINGS"));
            gear.setBoots(piece(def.gear, "BOOTS"));
        }
        if (def.weapon != null) {
            gear.setItemInMainHand(new ItemStack(def.weapon));
        }
        // What it wears is its own: a bounty is paid by the task, not by its armour.
        gear.setHelmetDropChance(0f);
        gear.setChestplateDropChance(0f);
        gear.setLeggingsDropChance(0f);
        gear.setBootsDropChance(0f);
        gear.setItemInMainHandDropChance(0f);
        gear.setItemInOffHandDropChance(0f);
    }

    private static ItemStack piece(String gear, String part) {
        Material material = Material.matchMaterial(gear + "_" + part);
        return material == null ? null : new ItemStack(material);
    }

    // ------------------------------------------------------------------ open bounties

    /**
     * Calls an open bounty out to everyone: at the den most players are around, on one of the
     * bounties that fit there. False when there is no den or no bounty for it.
     */
    private boolean callOut(CommandSender asked, int now) {
        Sites.Site den = tasks.sites().busiestDen();
        List<TaskDef> fitting = den == null ? List.of() : tasks.bounties(den.world().getEnvironment());
        if (fitting.isEmpty()) {
            if (asked != null) {
                asked.sendMessage(Text.prefixed(den == null ? "<gray>There is no bounty den near the players yet."
                        : "<gray>tasks.yml has no bounty for that dimension."));
            }
            return false;
        }
        TaskDef def = fitting.get(ThreadLocalRandom.current().nextInt(fitting.size()));
        open = new Hunt("open:" + def.id + "@" + den.id, def, den, true);
        open.until = now + openLasts;
        open.seen = now;
        open.wanted = def.amount;
        hunts.put(open.key, open);
        tasks.tellAll("<gold>Open bounty: <white><title></white> at the Bounty Den, <white><coords></white>. <gray>The first kill takes it.",
                "title", def.title, "coords", den.coords());
        return true;
    }

    /** /impostor bounty: an open bounty now, whatever the clock says. */
    public void callOutNow(CommandSender sender) {
        if (!plugin.game().isRunning()) {
            sender.sendMessage(Text.prefixed("<gray>An open bounty can be called out while a match is running."));
            return;
        }
        if (open != null) {
            sender.sendMessage(Text.prefixed("<gray>There is an open bounty out already: <white><title></white> at <coords>.",
                    "title", open.def.title, "coords", open.den.coords()));
            return;
        }
        callOut(sender, plugin.game().elapsed());
    }

    // ------------------------------------------------------------------ events

    /** How far round the checkpoint a bounty mob leaves players alone: they respawn there. */
    private static final int CHECKPOINT_PEACE = 16;

    private boolean atCheckpoint(Entity entity) {
        Location checkpoint = plugin.checkpoints().location();
        return entity instanceof Player && checkpoint != null && entity.getWorld() == checkpoint.getWorld()
                && entity.getLocation().distanceSquared(checkpoint) < CHECKPOINT_PEACE * CHECKPOINT_PEACE;
    }

    /** A bounty mob does not go after a player at the checkpoint, so a den near it cannot kill them again and again. */
    @EventHandler(ignoreCancelled = true)
    public void onTarget(org.bukkit.event.entity.EntityTargetLivingEntityEvent event) {
        if (event.getEntity().getPersistentDataContainer().has(key, PersistentDataType.STRING) && atCheckpoint(event.getTarget())) {
            event.setCancelled(true);
        }
    }

    /** Nor hurts one there, by hand or by arrow. */
    @EventHandler(ignoreCancelled = true)
    public void onHurt(org.bukkit.event.entity.EntityDamageByEntityEvent event) {
        Entity from = event.getDamager();
        if (from instanceof org.bukkit.entity.Projectile shot && shot.getShooter() instanceof Entity shooter) {
            from = shooter;
        }
        if (from.getPersistentDataContainer().has(key, PersistentDataType.STRING) && atCheckpoint(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(EntityDeathEvent event) {
        String tag = event.getEntity().getPersistentDataContainer().get(key, PersistentDataType.STRING);
        if (tag == null || !plugin.game().isActive()) {
            return;
        }
        Hunt hunt = hunts.get(tag.substring(tag.indexOf('|') + 1));
        if (hunt == null) {
            return;
        }
        hunt.mobs.remove(event.getEntity().getUniqueId());
        int now = plugin.game().elapsed();
        Player killer = event.getEntity().getKiller();
        PlayerData pd = killer == null ? null : plugin.game().get(killer);
        if (pd == null || !pd.alive || !plugin.game().isRunning()) {
            hunt.respawnAt = now + RESPAWN;
            return;
        }
        if (!hunt.open) {
            // Killed by somebody it was not meant for: it is back for the player who is after it.
            if (!tasks.bountyKill(killer, hunt.def, hunt.den)) {
                hunt.respawnAt = now + RESPAWN;
            }
            return;
        }
        hunt.killed++;
        if (hunt.killed < hunt.def.amount) {
            return;
        }
        removeMobs(hunt);
        hunts.remove(hunt.key);
        open = null;
        nextOpenAt = now + openEvery;
        tasks.tellAll("<gold><name></gold> <gray>took the open bounty on <white><title></white>.", "name", pd.name, "title", hunt.def.title);
        tasks.pay(killer, openPays, openRolls, "<gold>Bounty paid:");
    }

    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        // A bounty mob left in an unloaded chunk by a match that is over, or by a bounty nobody is after any more.
        for (Entity entity : event.getEntities()) {
            String tag = entity.getPersistentDataContainer().get(key, PersistentDataType.STRING);
            if (tag == null) {
                continue;
            }
            int cut = tag.indexOf('|');
            boolean ours = plugin.game().isActive() && cut > 0 && tag.substring(0, cut).equals(plugin.game().matchId());
            Hunt hunt = ours ? hunts.get(tag.substring(cut + 1)) : null;
            if (hunt == null || !hunt.mobs.containsKey(entity.getUniqueId())) {
                Bukkit.getScheduler().runTask(plugin, entity::remove);
            }
        }
    }
}
