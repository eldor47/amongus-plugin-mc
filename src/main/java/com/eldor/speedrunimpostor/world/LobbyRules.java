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
import org.bukkit.persistence.PersistentDataType;

import java.util.Locale;
import java.util.stream.Collectors;

/**
 * What holds in the lobby and nowhere else (the lobby section of the config): peaceful
 * difficulty, no fighting between players, a gravity of its own and a way back for those who
 * fall out of it. The lobby is the server's own world while matches get worlds of their own;
 * a player is "in the lobby" when they stand in that world and are not in a match.
 *
 * <p>Everything here ends at the edge of the lobby: a player who goes into a match has the
 * game's own gravity, and the match worlds have the difficulty the server was set to.
 */
public final class LobbyRules implements Listener {

    private final SpeedrunImpostorPlugin plugin;
    /** On the player: the change to their gravity. On the lobby world: the difficulty it had before it was made peaceful. */
    private final NamespacedKey gravityKey;
    private final NamespacedKey difficultyKey;
    private boolean peaceful;
    private boolean pvp;
    private boolean hunger;
    private double gravity;
    private boolean rescue;
    private int rescueBelow;
    /** What match worlds are made with. */
    private Difficulty matchDifficulty = Difficulty.NORMAL;
    /** How often a player's gravity had been changed behind the plugin's back, and whether that was said. */
    private int meddled;
    private boolean warned;

    public LobbyRules(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
        this.gravityKey = new NamespacedKey(plugin, "lobby_gravity");
        this.difficultyKey = new NamespacedKey(plugin, "difficulty_before");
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
        gravity = own ? Math.max(0.05, Math.min(4.0, c.getDouble("lobby.gravity", 1.0))) : 1.0;
        rescue = own && c.getBoolean("lobby.void-rescue.enabled", false);
        rescueBelow = c.getInt("lobby.void-rescue.below-y", 55);
        meddled = 0;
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

    // ------------------------------------------------------------------ gravity and the way back

    private void tick() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            apply(player);
        }
    }

    /** Gives the player the lobby's gravity where it holds and the game's own everywhere else, and brings back who fell out. */
    private void apply(Player player) {
        boolean here = inLobby(player);
        AttributeInstance pull = player.getAttribute(Attribute.GRAVITY);
        if (pull != null) {
            AttributeModifier mine = pull.getModifier(gravityKey);
            boolean wanted = here && gravity != 1.0;
            if (pull.getBaseValue() != pull.getDefaultValue()) {
                // The game's own, always: the lobby's gravity is a change on top of it that the plugin
                // can take away again. Anything else was left behind by whatever lowered it before the
                // plugin did (it stays with the player otherwise, into every match), or set again just now.
                pull.setBaseValue(pull.getDefaultValue());
                if (++meddled > 12 && !warned) {
                    warned = true;
                    String packs = Bukkit.getDatapackManager().getEnabledPacks().stream().map(pack -> pack.getName())
                            .filter(name -> name.startsWith("file/") && !name.contains("speedrunimpostor")).collect(Collectors.joining(", "));
                    plugin.getLogger().warning("Lobby: something keeps changing the players' gravity, in the match worlds too. Most likely a datapack that came"
                            + " with the lobby map" + (packs.isEmpty() ? "" : " (enabled here: " + packs + ")") + ". The plugin does the lobby's gravity itself"
                            + " (lobby.gravity): switch that datapack off, with /datapack disable \"<name>\" in the console.");
                }
            }
            if (wanted && (mine == null || Math.abs(mine.getAmount() - (gravity - 1.0)) > 1.0e-9)) {
                pull.removeModifier(gravityKey);
                pull.addModifier(new AttributeModifier(gravityKey, gravity - 1.0, AttributeModifier.Operation.MULTIPLY_SCALAR_1));
            } else if (!wanted && mine != null) {
                pull.removeModifier(gravityKey);
            }
        }
        if (here && !hunger && (player.getFoodLevel() < 20 || player.getSaturation() < 5.0f)) {
            // Whoever comes back from a match hungry is fed, and stays fed.
            player.setFoodLevel(20);
            player.setSaturation(5.0f);
            player.setExhaustion(0.0f);
        }
        if (here && rescue && player.getLocation().getY() < rescueBelow && player.getGameMode() != GameMode.SPECTATOR && !player.isDead()) {
            Location back = lobby().getSpawnLocation().add(0.5, 0, 0.5);
            player.setFallDistance(0);
            player.teleport(back);
            player.setFallDistance(0);
        }
    }

    private void soon(Player player) {
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline()) {
                apply(player);
            }
        }, 2L);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        soon(event.getPlayer());
    }

    @EventHandler
    public void onWorld(PlayerChangedWorldEvent event) {
        apply(event.getPlayer());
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
