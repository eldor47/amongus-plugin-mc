package com.eldor.speedrunimpostor.world;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * What holds in the lobby and nowhere else (the lobby section of the config): peaceful
 * difficulty, no fighting between players, a gravity of its own and a way back for those who
 * fall out of it. The lobby is the server's own world while matches get worlds of their own;
 * a player is "in the lobby" when they stand in that world and are not in a match.
 *
 * <p>Everything here ends at the edge of the lobby: a player who goes into a match has the
 * game's own gravity, and the match worlds have the difficulty the server was set to. That
 * holds against a lobby map's datapack too, which sets a gravity of its own on every player
 * in every world: see {@link #weigh}.
 */
public final class LobbyRules implements Listener {

    private final SpeedrunImpostorPlugin plugin;
    /** On the player: the change to their gravity. On the lobby world: the difficulty it had before it was made peaceful. */
    private final NamespacedKey gravityKey;
    /** On the player: what makes up for a gravity that something else keeps setting. */
    private final NamespacedKey counterKey;
    private final NamespacedKey difficultyKey;
    /** On the player: they were taken into a match, and still carry what they had there. */
    private final NamespacedKey carriedKey;
    /** On the player: the game mode they had in the lobby when a match took them, where it was not survival. */
    private final NamespacedKey modeKey;
    /** The gravity the lobby map's datapack gives the players, as seen while it was on; null when none was seen. */
    private Double mapFloat;
    /** Whether that datapack is switched off for a match right now. */
    private boolean packsOff;
    private boolean peaceful;
    private boolean pvp;
    private boolean hunger;
    private boolean clearInventory;
    private double gravity;
    private boolean rescue;
    private int rescueBelow;
    /** What match worlds are made with. */
    private Difficulty matchDifficulty = Difficulty.NORMAL;
    /** Players whose gravity was set back a moment ago, to see whether something sets it again. */
    private final Set<UUID> probing = new HashSet<>();
    /** Whether it was said that something keeps setting the players' gravity. */
    private boolean warned;

    public LobbyRules(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
        this.gravityKey = new NamespacedKey(plugin, "lobby_gravity");
        this.counterKey = new NamespacedKey(plugin, "gravity_counterweight");
        this.difficultyKey = new NamespacedKey(plugin, "difficulty_before");
        this.carriedKey = new NamespacedKey(plugin, "carried_from_match");
        this.modeKey = new NamespacedKey(plugin, "lobby_game_mode");
        load();
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 5L);
    }

    private World lobby() {
        return plugin.worlds().lobby();
    }

    /** Reads the lobby section of the config and sets the lobby world's difficulty. */
    public void load() {
        ConfigurationSection c = plugin.getConfig();
        // A match in the server's own world is played in the lobby: its rules would be the match's.
        boolean own = plugin.settings().freshWorld;
        peaceful = own && c.getBoolean("lobby.peaceful", true);
        pvp = !own || c.getBoolean("lobby.pvp", false);
        hunger = !own || c.getBoolean("lobby.hunger", false);
        clearInventory = own && c.getBoolean("lobby.clear-inventory", true);
        gravity = own ? Math.max(0.05, Math.min(4.0, c.getDouble("lobby.gravity", 1.0))) : 1.0;
        rescue = own && c.getBoolean("lobby.void-rescue.enabled", false);
        rescueBelow = c.getInt("lobby.void-rescue.below-y", 55);
        warned = false;

        World lobby = lobby();
        Difficulty found = lobby.getDifficulty();
        Difficulty before = byName(lobby.getPersistentDataContainer().get(difficultyKey, PersistentDataType.STRING));
        Difficulty servers;
        if (peaceful) {
            if (found != Difficulty.PEACEFUL) {
                // What the server is set to: remembered, because the lobby may still be peaceful the next time.
                lobby.getPersistentDataContainer().set(difficultyKey, PersistentDataType.STRING, found.name());
                lobby.setDifficulty(Difficulty.PEACEFUL);
                servers = found;
            } else {
                servers = before != null ? before : Difficulty.PEACEFUL;
            }
        } else {
            if (before != null) {
                // It was the plugin that made it peaceful: back to what it was.
                if (found == Difficulty.PEACEFUL) {
                    lobby.setDifficulty(before);
                }
                lobby.getPersistentDataContainer().remove(difficultyKey);
            }
            servers = lobby.getDifficulty();
        }
        Difficulty asked = byName(c.getString("world.difficulty", ""));
        matchDifficulty = asked != null ? asked : servers;
        if (peaceful) {
            plugin.getLogger().info("Lobby: " + lobby.getName() + " is on peaceful. Match worlds are made on " + matchDifficulty.name().toLowerCase(Locale.ROOT) + ".");
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            apply(player);
        }
    }

    private static Difficulty byName(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        try {
            return Difficulty.valueOf(name.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** The difficulty a match world is made with: world.difficulty, or what the server was set to before the lobby was made peaceful. */
    public Difficulty matchDifficulty() {
        return matchDifficulty;
    }

    /** True for a player who stands in the lobby world and is not in a match. */
    public boolean inLobby(Player player) {
        return player.getWorld() == lobby() && !(plugin.game().isActive() && plugin.game().get(player) != null);
    }

    /** A player is taken into a match: what they carry from now on is the match's. */
    public void entered(Player player) {
        player.getPersistentDataContainer().set(carriedKey, PersistentDataType.BYTE, (byte) 1);
        rememberMode(player);
    }

    /**
     * A match is played in survival and watched in spectator mode. Who built in the lobby in
     * creative, or walked it in adventure, is that again when they are back in it.
     */
    public void rememberMode(Player player) {
        PersistentDataContainer own = player.getPersistentDataContainer();
        GameMode mode = player.getGameMode();
        if ((mode == GameMode.CREATIVE || mode == GameMode.ADVENTURE) && !own.has(modeKey, PersistentDataType.STRING)) {
            own.set(modeKey, PersistentDataType.STRING, mode.name());
        }
    }

    /** Back in the lobby, and a player again (not a ghost that waits for the reset): the game mode of before the match. */
    private void remode(Player player) {
        PersistentDataContainer own = player.getPersistentDataContainer();
        String was = own.get(modeKey, PersistentDataType.STRING);
        if (was == null || player.getGameMode() == GameMode.SPECTATOR) {
            return;
        }
        own.remove(modeKey);
        if (player.getGameMode() == GameMode.SURVIVAL) {
            try {
                player.setGameMode(GameMode.valueOf(was));
            } catch (IllegalArgumentException ignored) {
                // Written by something else: survival it is.
            }
        }
    }

    /**
     * The lobby map's float, for whoever is in the lobby while a match is on. The datapack that
     * gives it is switched off for the match, for everyone: with the game room some players stay
     * behind, and a newcomer among them would walk the lobby at the game's own gravity.
     */
    private void keepFloat(AttributeInstance pull) {
        double base = pull.getBaseValue();
        if (!packsOff) {
            if (base != pull.getDefaultValue()) {
                mapFloat = base;
            }
        } else if (mapFloat != null && base == pull.getDefaultValue()) {
            pull.setBaseValue(mapFloat);
        }
    }

    /**
     * Whoever comes back from a match comes back with empty hands: the inventory, the armour, the
     * other hand and what was on the cursor. Once, the first time they stand in the lobby with no
     * match of theirs on: after a reset, or after a start of the server that ended their match.
     */
    private void unpack(Player player) {
        PersistentDataContainer own = player.getPersistentDataContainer();
        if (!own.has(carriedKey, PersistentDataType.BYTE)) {
            return;
        }
        own.remove(carriedKey);
        if (clearInventory) {
            // Closing first puts what lies in a crafting grid back, so that it goes with the rest.
            player.closeInventory();
            player.getInventory().clear();
            player.setItemOnCursor(null);
        }
    }

    // ------------------------------------------------------------------ gravity and the way back

    private void tick() {
        packsOff = plugin.datapacks().offNow();
        for (Player player : Bukkit.getOnlinePlayers()) {
            apply(player);
        }
    }

    /** Gives the player the lobby's gravity where it holds and the game's own everywhere else, and brings back who fell out. */
    private void apply(Player player) {
        boolean here = inLobby(player);
        AttributeInstance pull = player.getAttribute(Attribute.GRAVITY);
        if (pull != null && !probing.contains(player.getUniqueId())) {
            if (here && gravity == 1.0) {
                keepFloat(pull);
            }
            weigh(pull, here);
        }
        if (here && !player.isDead()) {
            unpack(player);
            remode(player);
        }
        if (here && !hunger && (player.getFoodLevel() < 20 || player.getSaturation() < 5.0f)) {
            // Whoever comes back from a match hungry is fed, and stays fed.
            player.setFoodLevel(20);
            player.setSaturation(5.0f);
            player.setExhaustion(0.0f);
        }
        if (here && rescue && player.getLocation().getY() < rescueBelow && player.getGameMode() != GameMode.SPECTATOR && !player.isDead()
                && !plugin.courses().caught(player)) {
            Location back = lobby().getSpawnLocation().add(0.5, 0, 0.5);
            player.setFallDistance(0);
            player.teleport(back);
            player.setFallDistance(0);
        }
    }

    /**
     * Sets how hard a player is pulled down: as the game does it, and in the lobby with the lobby's
     * change on top of that.
     *
     * <p>A datapack that came with a lobby map sets the base of every player's gravity, every tick, in
     * every world, and has its turn in a tick after the plugin had its own: a base that the plugin sets
     * back is the datapack's again before anybody falls by it. What does hold is a change of the
     * plugin's own that makes up the difference, and a player gets that wherever the plugin has the
     * say: everywhere but in a lobby with no gravity of its own set, where the map's float is left
     * as the map made it.
     */
    private void weigh(AttributeInstance pull, boolean here) {
        boolean wanted = here && gravity != 1.0;
        boolean say = !here || wanted;
        double off = pull.getDefaultValue() - pull.getBaseValue();
        AttributeModifier counter = pull.getModifier(counterKey);
        if (say && off != 0.0) {
            if (counter == null || Math.abs(counter.getAmount() - off) > 1.0e-9) {
                pull.removeModifier(counterKey);
                pull.addModifier(new AttributeModifier(counterKey, off, AttributeModifier.Operation.ADD_NUMBER));
            }
        } else if (counter != null) {
            pull.removeModifier(counterKey);
        }
        AttributeModifier mine = pull.getModifier(gravityKey);
        if (wanted && (mine == null || Math.abs(mine.getAmount() - (gravity - 1.0)) > 1.0e-9)) {
            pull.removeModifier(gravityKey);
            pull.addModifier(new AttributeModifier(gravityKey, gravity - 1.0, AttributeModifier.Operation.MULTIPLY_SCALAR_1));
        } else if (!wanted && mine != null) {
            pull.removeModifier(gravityKey);
        }
    }

    /**
     * For a player who has just come into a world. A gravity that is not the game's own is set back
     * once, to find out which it is: left behind by something that is gone (then this was the end of
     * it), or set every tick (then it is back two ticks later). What makes up for it stays on in the
     * meantime, so nobody in a match floats while the plugin looks.
     */
    private void arrive(Player player) {
        apply(player);
        AttributeInstance pull = player.getAttribute(Attribute.GRAVITY);
        if (pull == null || pull.getBaseValue() == pull.getDefaultValue() || !probing.add(player.getUniqueId())) {
            return;
        }
        pull.setBaseValue(pull.getDefaultValue());
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            probing.remove(player.getUniqueId());
            if (!player.isOnline()) {
                return;
            }
            AttributeInstance now = player.getAttribute(Attribute.GRAVITY);
            if (now != null && now.getBaseValue() != now.getDefaultValue()) {
                noticed();
            }
            apply(player);
        }, 2L);
    }

    /** Says once, in the console, that something keeps setting the players' gravity and what the plugin does about it. */
    private void noticed() {
        if (warned || plugin.datapacks().any()) {
            // Known, and switched off for matches: nothing to tell.
            return;
        }
        warned = true;
        String packs = Bukkit.getDatapackManager().getEnabledPacks().stream().map(pack -> pack.getName())
                .filter(name -> name.startsWith("file/") && !name.contains("speedrunimpostor")).collect(Collectors.joining(", "));
        plugin.getLogger().warning("Lobby: something sets the players' gravity every tick, in the match worlds too. Most likely a datapack that came"
                + " with the lobby map" + (packs.isEmpty() ? "" : " (enabled here: " + packs + ")") + ". The plugin cancels that out for everyone who is in a"
                + " match, so the speedrun has the game's own gravity. Whatever else that datapack does to players it still does there: one that puts a"
                + " hat on every head puts it in place of a helmet too. To have it switched off while a match is on, name it under"
                + " lobby.datapacks-off-in-match in config.yml.");
    }

    private void soon(Player player) {
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline()) {
                arrive(player);
            }
        }, 2L);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        soon(event.getPlayer());
    }

    @EventHandler
    public void onWorld(PlayerChangedWorldEvent event) {
        arrive(event.getPlayer());
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        soon(event.getPlayer());
    }

    // ------------------------------------------------------------------ no hunger, no fighting

    @EventHandler(ignoreCancelled = true)
    public void onHunger(FoodLevelChangeEvent event) {
        if (!hunger && event.getEntity() instanceof Player player && inLobby(player) && event.getFoodLevel() < player.getFoodLevel()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHurt(EntityDamageByEntityEvent event) {
        if (pvp || !(event.getEntity() instanceof Player victim)) {
            return;
        }
        Entity damager = event.getDamager();
        Player attacker = damager instanceof Player direct ? direct
                : damager instanceof Projectile projectile && projectile.getShooter() instanceof Player shooter ? shooter : null;
        if (attacker != null && attacker != victim && inLobby(victim) && inLobby(attacker)) {
            event.setCancelled(true);
        }
    }
}
