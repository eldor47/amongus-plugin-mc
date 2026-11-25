package com.eldor.speedrunimpostor.game;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.game.SabotageManager.SabotageType;
import com.eldor.speedrunimpostor.util.Text;
import com.destroystokyo.paper.event.player.PlayerStartSpectatingEntityEvent;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.entity.Pose;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The sabotages that are small games: a pumpkin stuck on the head, a hot potato to drop, a
 * minute of not standing still, a shot to duck under, and tag. SabotageManager decides when one
 * starts and ends; what happens in between is here.
 *
 * <p>Those that kill, kill the ordinary way: the player respawns as after a fall or lava, and
 * loses the time. Nobody is eliminated by a sabotage.
 */
public final class SabotageGames implements Listener {
    /** How often Need for Speed looks at where everyone is, in ticks. Every tick, so that no step is missed. */
    private static final int SPEED_PERIOD = 1;
    /**
     * How far a player has to walk for it to count as moving: this many blocks over the ground,
     * in whatever direction, to and fro included. Up or down it is this far from where they
     * were, which is further than a jump on the spot.
     */
    private static final double SPEED_DISTANCE = 1.5;
    private static final byte PUMPKIN = 1;
    private static final byte POTATO = 2;

    /** What a hot potato pushed out of a player's hand, to be put back. item is null for an empty slot. */
    private record Stash(int slot, ItemStack item) {
    }

    private final SpeedrunImpostorPlugin plugin;
    private final NamespacedKey itemKey;
    /** The line the death of a player we killed is announced with (MiniMessage, with a name placeholder). */
    private final Map<UUID, String> deathLines = new HashMap<>();

    /** Halloween: the helmet each player wore, null for none. */
    private final Map<UUID, ItemStack> helmets = new HashMap<>();
    /** Hot Potato: everyone who has not dropped theirs yet. */
    private final Map<UUID, Stash> potatoes = new HashMap<>();
    private BukkitTask potatoFuse;
    /** Sniper: everyone the shot is aimed at. */
    private final Set<UUID> sniped = new HashSet<>();
    private BukkitTask sniperShot;
    /**
     * Need for Speed: who it applies to, where each was when they last counted as moving, where
     * they were a tick ago, how far they have walked since, and for how many ticks that has not
     * been far enough.
     */
    private final Set<UUID> racers = new HashSet<>();
    private final Map<UUID, Location> lastSpot = new HashMap<>();
    private final Map<UUID, Location> lastSeen = new HashMap<>();
    private final Map<UUID, Double> walked = new HashMap<>();
    private final Map<UUID, Integer> stillTicks = new HashMap<>();
    private BukkitTask speedWatch;
    /** Tag: who can be it, who is, who just was, and until which server tick that one cannot be tagged back. */
    private final Set<UUID> tagPlayers = new HashSet<>();
    private UUID it;
    private UUID wasIt;
    private int tagBackTick;
    private int tagSeconds;
    private BossBar tagBar;

    public SabotageGames(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
        this.itemKey = new NamespacedKey(plugin, "sabotage_item");
    }

    // ------------------------------------------------------------------ what SabotageManager asks

    /** Starts one of the five for these players. seconds is the ability's duration-seconds. */
    void start(SabotageType type, List<Player> targets, int seconds) {
        List<Player> playing = new ArrayList<>();
        for (Player target : targets) {
            if (playing(target)) {
                playing.add(target);
            }
        }
        switch (type) {
            case PUMPKINS -> startPumpkins(playing);
            case HOT_POTATO -> startPotato(playing, seconds);
            case SNIPER -> startSniper(playing, seconds);
            case SPEED -> startSpeed(playing);
            case TAG -> startTag(playing, seconds);
            default -> {
            }
        }
    }

    /**
     * Ends one. ranOut is true when its time is up, which is when a potato goes off, the shot is
     * fired and whoever is it dies; false when it is cut short by a meeting or the end of the
     * match, and nothing happens to anyone.
     */
    void finish(SabotageType type, boolean ranOut) {
        switch (type) {
            case PUMPKINS -> endPumpkins();
            case HOT_POTATO -> endPotato(ranOut);
            case SNIPER -> endSniper(ranOut);
            case SPEED -> endSpeed();
            case TAG -> endTag(ranOut);
            default -> {
            }
        }
    }

    /** Once per match second while Tag is the active sabotage. */
    void tick(int secondsLeft) {
        if (tagBar == null) {
            return;
        }
        Player holder = it == null ? null : Bukkit.getPlayer(it);
        if (holder == null || !playing(holder)) {
            // Whoever was it has left, died or been eliminated: someone else is.
            if (holder != null) {
                holder.removePotionEffect(PotionEffectType.GLOWING);
            }
            Player next = randomTagPlayer(null);
            it = next == null ? null : next.getUniqueId();
            if (next != null) {
                becomeIt(next);
            }
        }
        updateTagBar(secondsLeft);
    }

    /** Everything is put back and nothing happens to anyone: the match is starting or over. */
    void reset() {
        for (SabotageType type : List.of(SabotageType.PUMPKINS, SabotageType.HOT_POTATO, SabotageType.SNIPER, SabotageType.SPEED, SabotageType.TAG)) {
            finish(type, false);
        }
        deathLines.clear();
    }

    /** Gives a player back what a sabotage is holding for them: before they are made a ghost, or when they leave. */
    void release(Player player) {
        UUID id = player.getUniqueId();
        if (helmets.containsKey(id)) {
            takeOurs(player, PUMPKIN);
            giveHelmet(player, helmets.remove(id));
        }
        Stash stash = potatoes.remove(id);
        if (stash != null) {
            takeOurs(player, POTATO);
            giveBack(player, stash);
        }
    }

    /** The player Tag started with, for the announcement. Null when Tag is not running. */
    String tagName() {
        Player holder = it == null ? null : Bukkit.getPlayer(it);
        return holder == null ? null : holder.getName();
    }

    // ------------------------------------------------------------------ shared

    /** In the match, alive, and on their feet: not on the death screen and not waiting to respawn. */
    private boolean playing(Player player) {
        PlayerData pd = plugin.game().get(player);
        return pd != null && pd.alive && player.isOnline() && !player.isDead() && player.getGameMode() != GameMode.SPECTATOR;
    }

    /** An ordinary death with a bang. line is MiniMessage and may use the name placeholder. */
    private void kill(Player player, String line) {
        Location at = player.getLocation().add(0, 1, 0);
        at.getWorld().spawnParticle(Particle.EXPLOSION_EMITTER, at, 1);
        at.getWorld().playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 1f, 1f);
        deathLines.put(player.getUniqueId(), line);
        player.setHealth(0);
        if (plugin.settings().killLogAttempts) {
            plugin.getLogger().info("Sabotage death: " + plugin.disguises().realName(player));
        }
    }

    private ItemStack marked(Material material, byte kind, String name, String lore) {
        ItemStack item = new ItemStack(material);
        item.editMeta(meta -> {
            meta.customName(Text.mm(name).decoration(TextDecoration.ITALIC, false));
            meta.lore(List.of(Text.mm(lore).decoration(TextDecoration.ITALIC, false)));
            meta.getPersistentDataContainer().set(itemKey, PersistentDataType.BYTE, kind);
        });
        return item;
    }

    private byte kind(ItemStack item) {
        if (item == null || item.isEmpty() || !item.hasItemMeta()) {
            return 0;
        }
        Byte kind = item.getItemMeta().getPersistentDataContainer().get(itemKey, PersistentDataType.BYTE);
        return kind == null ? 0 : kind;
    }

    /** Removes every item of that kind (0 = either) from the player, wherever they put it. */
    private void takeOurs(Player player, byte wanted) {
        PlayerInventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            byte kind = kind(inventory.getItem(slot));
            if (kind != 0 && (wanted == 0 || kind == wanted)) {
                inventory.setItem(slot, null);
            }
        }
        byte onCursor = kind(player.getItemOnCursor());
        if (onCursor != 0 && (wanted == 0 || onCursor == wanted)) {
            player.setItemOnCursor(null);
        }
    }

    /** Into the inventory, or at the player's feet when there is no room. */
    private void overflow(Player player, ItemStack item) {
        for (ItemStack left : player.getInventory().addItem(item).values()) {
            player.getWorld().dropItemNaturally(player.getLocation(), left);
        }
    }

    private void title(Player player, String title, String subtitle, int staySeconds) {
        player.showTitle(Title.title(Text.mm(title), Text.mm(subtitle),
                Title.Times.times(Duration.ZERO, Duration.ofSeconds(staySeconds), Duration.ofMillis(400))));
    }

    // ------------------------------------------------------------------ Halloween

    private void startPumpkins(List<Player> players) {
        ItemStack pumpkin = marked(Material.CARVED_PUMPKIN, PUMPKIN, "<gold>Cursed Pumpkin", "<gray>It comes off by itself.");
        pumpkin.addUnsafeEnchantment(Enchantment.BINDING_CURSE, 1);
        for (Player player : players) {
            PlayerInventory inventory = player.getInventory();
            ItemStack helmet = inventory.getHelmet();
            helmets.put(player.getUniqueId(), helmet == null || helmet.isEmpty() ? null : helmet.clone());
            inventory.setHelmet(pumpkin.clone());
            player.playSound(player.getLocation(), Sound.ENTITY_WITCH_CELEBRATE, 0.8f, 0.8f);
        }
    }

    private void endPumpkins() {
        for (Map.Entry<UUID, ItemStack> entry : new ArrayList<>(helmets.entrySet())) {
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player != null) {
                takeOurs(player, PUMPKIN);
                giveHelmet(player, entry.getValue());
            }
        }
        helmets.clear();
    }

    private void giveHelmet(Player player, ItemStack helmet) {
        if (helmet == null) {
            return;
        }
        ItemStack worn = player.getInventory().getHelmet();
        if (worn == null || worn.isEmpty()) {
            player.getInventory().setHelmet(helmet);
        } else {
            overflow(player, helmet);
        }
    }

    // ------------------------------------------------------------------ Hot Potato

    private void startPotato(List<Player> players, int seconds) {
        ItemStack potato = marked(Material.BAKED_POTATO, POTATO, "<red><bold>Hot Potato", "<yellow>Drop it! <gray>(the drop key, Q)");
        for (Player player : players) {
            PlayerInventory inventory = player.getInventory();
            // Into the hand, so that the drop key is all it takes. What was there comes back afterwards.
            int slot = inventory.getHeldItemSlot();
            if (plugin.tablet().locked(inventory.getItem(slot))) {
                int free = -1;
                int other = -1;
                for (int i = 0; i < 9; i++) {
                    ItemStack there = inventory.getItem(i);
                    if (there == null || there.isEmpty()) {
                        free = free < 0 ? i : free;
                    } else if (!plugin.tablet().locked(there)) {
                        other = other < 0 ? i : other;
                    }
                }
                slot = free >= 0 ? free : other >= 0 ? other : slot;
            }
            player.closeInventory();
            ItemStack held = inventory.getItem(slot);
            potatoes.put(player.getUniqueId(), new Stash(slot, held == null || held.isEmpty() ? null : held.clone()));
            inventory.setItem(slot, potato.clone());
            inventory.setHeldItemSlot(slot);
            player.playSound(player.getLocation(), Sound.ENTITY_TNT_PRIMED, 1f, 1f);
        }
        potatoFuse = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            potatoFuse = null;
            endPotato(true);
            plugin.sabotage().finished(SabotageType.HOT_POTATO);
        }, seconds * 20L);
    }

    private void endPotato(boolean ranOut) {
        if (potatoFuse != null) {
            potatoFuse.cancel();
            potatoFuse = null;
        }
        for (UUID id : new ArrayList<>(potatoes.keySet())) {
            // Out of the list before anything else: the death below must find nothing left to hand back twice.
            Stash stash = potatoes.remove(id);
            Player player = Bukkit.getPlayer(id);
            if (player == null) {
                continue;
            }
            takeOurs(player, POTATO);
            giveBack(player, stash);
            if (ranOut && playing(player)) {
                kill(player, "<name> held the hot potato too long.");
            }
        }
        potatoes.clear();
    }

    private void giveBack(Player player, Stash stash) {
        if (stash.item() == null) {
            return;
        }
        ItemStack there = player.getInventory().getItem(stash.slot());
        if (there == null || there.isEmpty()) {
            player.getInventory().setItem(stash.slot(), stash.item());
        } else {
            overflow(player, stash.item());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrop(PlayerDropItemEvent event) {
        if (kind(event.getItemDrop().getItemStack()) != POTATO) {
            return;
        }
        Player player = event.getPlayer();
        // The potato is gone the moment it leaves the hand, and what it pushed aside is back.
        event.getItemDrop().remove();
        Stash stash = potatoes.remove(player.getUniqueId());
        if (stash != null) {
            // The slot empties after this event, so the item goes back a tick later.
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (player.isOnline()) {
                    takeOurs(player, POTATO);
                    giveBack(player, stash);
                }
            });
            plugin.kills().answered(player);
            player.sendActionBar(Text.mm("<green>You dropped it in time."));
            player.playSound(player.getLocation(), Sound.BLOCK_FIRE_EXTINGUISH, 0.7f, 1.2f);
        }
    }

    /** The potato stays where it was put: it can be dropped, and nothing else. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        boolean dropping = event.getClick() == ClickType.DROP || event.getClick() == ClickType.CONTROL_DROP;
        boolean potato = kind(event.getCurrentItem()) == POTATO || kind(event.getCursor()) == POTATO
                || (event.getClick() == ClickType.NUMBER_KEY && kind(player.getInventory().getItem(event.getHotbarButton())) == POTATO)
                || (event.getClick() == ClickType.SWAP_OFFHAND && kind(player.getInventory().getItemInOffHand()) == POTATO);
        if (potato && !dropping) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrag(InventoryDragEvent event) {
        if (kind(event.getOldCursor()) == POTATO) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onEat(PlayerItemConsumeEvent event) {
        if (kind(event.getItem()) == POTATO) {
            event.setCancelled(true);
            event.getPlayer().sendActionBar(Text.mm("<red>Too hot to eat. Drop it!"));
        }
    }

    // ------------------------------------------------------------------ Sniper

    private void startSniper(List<Player> players, int seconds) {
        for (Player player : players) {
            sniped.add(player.getUniqueId());
            player.playSound(player.getLocation(), Sound.ITEM_CROSSBOW_LOADING_END, 1f, 0.7f);
        }
        sniperShot = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            sniperShot = null;
            endSniper(true);
            plugin.sabotage().finished(SabotageType.SNIPER);
        }, seconds * 20L);
    }

    private void endSniper(boolean ranOut) {
        if (sniperShot != null) {
            sniperShot.cancel();
            sniperShot = null;
        }
        if (ranOut) {
            for (UUID id : new ArrayList<>(sniped)) {
                Player player = Bukkit.getPlayer(id);
                if (player == null || !playing(player)) {
                    continue;
                }
                player.playSound(player.getLocation(), Sound.ENTITY_ARROW_SHOOT, 1f, 0.6f);
                if (down(player)) {
                    plugin.kills().answered(player);
                    player.sendActionBar(Text.mm("<green>The shot went over your head."));
                } else {
                    kill(player, "<name> did not get down, and was sniped.");
                }
            }
        }
        sniped.clear();
    }

    /**
     * True for a player who is crouching, or as good as. The game throws a player out of a boat,
     * a minecart or a saddle when they press the crouch key, and from then on has them standing
     * although they are still holding the key and see themselves crouched: so the key counts
     * too. Lying down (swimming, crawling, in a bed) is down as well.
     */
    private static boolean down(Player player) {
        return player.isSneaking() || player.getCurrentInput().isSneak()
                || player.getPose() == Pose.SWIMMING || player.getPose() == Pose.SLEEPING;
    }

    // ------------------------------------------------------------------ Need for Speed

    private void startSpeed(List<Player> players) {
        for (Player player : players) {
            racers.add(player.getUniqueId());
        }
        int limit = plugin.settings().speedStandStill * 20;
        speedWatch = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!plugin.game().isRunning()) {
                return;
            }
            for (UUID id : racers) {
                Player player = Bukkit.getPlayer(id);
                if (player == null || !playing(player)) {
                    // Back from a death, the count starts again.
                    forgetRacer(id);
                    continue;
                }
                Location here = player.getLocation();
                Location from = lastSpot.get(id);
                Location before = lastSeen.put(id, here);
                boolean moved = from == null || before == null || from.getWorld() != here.getWorld() || before.getWorld() != here.getWorld();
                if (!moved) {
                    // What counts is the way walked, not how far from the start it has led: a
                    // player going to and fro between two blocks is moving.
                    double step = Math.hypot(here.getX() - before.getX(), here.getZ() - before.getZ());
                    moved = walked.merge(id, step, Double::sum) >= SPEED_DISTANCE || Math.abs(here.getY() - from.getY()) >= SPEED_DISTANCE;
                }
                if (moved) {
                    lastSpot.put(id, here);
                    walked.put(id, 0.0);
                    stillTicks.put(id, 0);
                    continue;
                }
                int still = stillTicks.merge(id, SPEED_PERIOD, Integer::sum);
                if (still >= limit) {
                    forgetRacer(id);
                    kill(player, "<name> stopped moving.");
                } else if (still >= 20 && still % 10 == 0) {
                    plugin.kills().answered(player);
                    player.sendActionBar(Text.mm("<red><bold>KEEP MOVING!</bold> <white><left>s", "left", String.format("%.1f", (limit - still) / 20.0)));
                    player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.7f, 1.8f);
                }
            }
        }, SPEED_PERIOD, SPEED_PERIOD);
    }

    private void endSpeed() {
        if (speedWatch != null) {
            speedWatch.cancel();
            speedWatch = null;
        }
        racers.clear();
        lastSpot.clear();
        lastSeen.clear();
        walked.clear();
        stillTicks.clear();
    }

    private void forgetRacer(UUID id) {
        lastSpot.remove(id);
        lastSeen.remove(id);
        walked.remove(id);
        stillTicks.remove(id);
    }

    // ------------------------------------------------------------------ Tag

    private void startTag(List<Player> players, int seconds) {
        for (Player player : players) {
            tagPlayers.add(player.getUniqueId());
        }
        tagSeconds = Math.max(1, seconds);
        wasIt = null;
        tagBar = BossBar.bossBar(Component.empty(), 1f, BossBar.Color.RED, BossBar.Overlay.PROGRESS);
        Player first = randomTagPlayer(null);
        it = first == null ? null : first.getUniqueId();
        if (first != null) {
            becomeIt(first);
        }
        updateTagBar(seconds);
        for (Player online : Bukkit.getOnlinePlayers()) {
            online.showBossBar(tagBar);
        }
    }

    private Player randomTagPlayer(UUID not) {
        List<Player> from = new ArrayList<>();
        for (UUID id : tagPlayers) {
            Player player = Bukkit.getPlayer(id);
            if (player != null && playing(player) && !id.equals(not)) {
                from.add(player);
            }
        }
        return from.isEmpty() ? null : from.get(ThreadLocalRandom.current().nextInt(from.size()));
    }

    private void becomeIt(Player player) {
        player.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, (tagSeconds + 5) * 20, 0, false, false, false));
        title(player, "<red><bold>YOU ARE IT", "<yellow>Hit a player to pass it on", 2);
        player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 1f, 0.6f);
    }

    private void updateTagBar(int secondsLeft) {
        if (tagBar == null) {
            return;
        }
        String name = tagName();
        tagBar.name(name == null ? Text.mm("<red>Tag: nobody is it")
                : Text.mm("<red><bold>TAG</bold> <white><name></white> is it <dark_gray>| <yellow><time>", "name", name, "time", Text.time(Math.max(0, secondsLeft))));
        tagBar.progress(Math.max(0f, Math.min(1f, secondsLeft / (float) tagSeconds)));
    }

    private void endTag(boolean ranOut) {
        if (tagBar == null) {
            return;
        }
        for (Player online : Bukkit.getOnlinePlayers()) {
            online.hideBossBar(tagBar);
        }
        tagBar = null;
        Player holder = it == null ? null : Bukkit.getPlayer(it);
        if (holder != null) {
            holder.removePotionEffect(PotionEffectType.GLOWING);
            if (ranOut && playing(holder)) {
                kill(holder, "<name> was it when the time ran out.");
            }
        }
        it = null;
        wasIt = null;
        tagPlayers.clear();
    }

    /** A hit from whoever is it passes it on. Nobody is hurt by it. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onHit(PrePlayerAttackEntityEvent event) {
        if (tagBar == null || it == null || !(event.getAttacked() instanceof Player target)) {
            return;
        }
        Player hitter = event.getPlayer();
        if (!hitter.getUniqueId().equals(it) || !plugin.game().isRunning() || !playing(hitter)) {
            return;
        }
        event.setCancelled(true);
        UUID targetId = target.getUniqueId();
        if (!tagPlayers.contains(targetId) || !playing(target)) {
            return;
        }
        if (targetId.equals(wasIt) && Bukkit.getCurrentTick() < tagBackTick) {
            hitter.sendActionBar(Text.mm("<red>No tagging straight back. Find someone else."));
            return;
        }
        hitter.removePotionEffect(PotionEffectType.GLOWING);
        wasIt = it;
        tagBackTick = Bukkit.getCurrentTick() + plugin.settings().tagBackSeconds * 20;
        it = targetId;
        becomeIt(target);
        plugin.kills().answered(hitter);
        hitter.sendActionBar(Text.mm("<green>You tagged <white><name></white>. Run!", "name", target.getName()));
        hitter.playSound(hitter.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.4f);
        updateTagBar(plugin.sabotage().activeLeft());
    }

    // ------------------------------------------------------------------ an eliminated impostor's click

    /** A left click in the air is a swing of the arm. For an eliminated impostor it opens the sabotage menu. */
    @EventHandler
    public void onSwing(PlayerAnimationEvent event) {
        if (event.getPlayer().getGameMode() == GameMode.SPECTATOR) {
            plugin.sabotage().ghostClicked(event.getPlayer());
        }
    }

    /** A click on a player is the game's own way of watching them, and swings the arm too. */
    @EventHandler
    public void onWatch(PlayerStartSpectatingEntityEvent event) {
        plugin.sabotage().ghostWatched(event.getPlayer());
    }

    // ------------------------------------------------------------------ deaths, leaving and coming back

    @EventHandler(priority = EventPriority.NORMAL)
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        String line = deathLines.remove(id);
        if (line != null) {
            event.deathMessage(Text.mm("<gray>" + line, "name", player.getName()).color(NamedTextColor.GRAY));
        }
        // Neither a pumpkin nor a potato is ever among the things a player drops.
        event.getDrops().removeIf(item -> kind(item) != 0);
        Stash stash = potatoes.remove(id);
        if (stash != null) {
            takeOurs(player, POTATO);
            if (event.getKeepInventory()) {
                giveBack(player, stash);
            } else if (stash.item() != null) {
                event.getDrops().add(stash.item());
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onQuit(PlayerQuitEvent event) {
        release(event.getPlayer());
        deathLines.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        // Left on a player by a server that stopped in the middle of one.
        if (!helmets.containsKey(player.getUniqueId()) && !potatoes.containsKey(player.getUniqueId())) {
            takeOurs(player, (byte) 0);
        }
        if (tagBar != null) {
            player.showBossBar(tagBar);
        }
    }
}
