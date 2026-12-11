package com.eldor.speedrunimpostor.game;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.util.SafeLocations;
import com.eldor.speedrunimpostor.util.Teleports;
import com.eldor.speedrunimpostor.util.Text;
import com.eldor.speedrunimpostor.util.Unhurt;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FireworkEffect;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * The end of a match won by the crew or by the impostors: everyone is brought up to the meeting
 * room, where the winners still standing are lined up in the middle and the rest watch, with
 * fireworks for the crew and lightning for the impostors. Afterwards everyone is put back where
 * they were, and the room is taken down.
 */
public final class WinScene {

    /** Winners side by side in one row, before a second row starts behind it. */
    private static final int PER_ROW = 6;
    private static final double SPACING = 1.5;
    /** Fireworks and lightning go off this far from the middle, outside the room's wall. */
    private static final double SHOW_RADIUS = 11.0;

    private final SpeedrunImpostorPlugin plugin;
    private final Random random = new Random();
    private final Map<UUID, Location> returns = new LinkedHashMap<>();
    private final Set<UUID> guarded = new HashSet<>();
    private final List<UUID> props = new ArrayList<>();
    private BukkitTask task;

    public WinScene(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean playing() {
        return task != null;
    }

    /**
     * Plays the scene around center for this long. crew is who won. winners stand in the middle,
     * standing (the living who lost) face them, watchers (spectators) look on from above.
     */
    void play(Location center, boolean crew, int seconds, List<Player> winners, List<Player> standing, List<Player> watchers) {
        // A scene still playing ends, but the room stays: this one is about to use it.
        end(false);
        World world = center.getWorld();
        if (world == null || seconds <= 0) {
            return;
        }
        // Winners face south (towards +z), where the others stand.
        int rows = (winners.size() + PER_ROW - 1) / PER_ROW;
        for (int i = 0; i < winners.size(); i++) {
            int row = i / PER_ROW;
            int inRow = row == rows - 1 ? winners.size() - row * PER_ROW : PER_ROW;
            double x = ((i % PER_ROW) - (inRow - 1) / 2.0) * SPACING;
            double z = -1.0 - row * SPACING;
            Location spot = standOn(center.clone().add(x, 0, z), center);
            spot.setYaw(0f);
            spot.setPitch(0f);
            bring(winners.get(i), spot, true);
        }
        for (int i = 0; i < standing.size(); i++) {
            // An arc in front of the winners, facing them.
            double angle = Math.toRadians(standing.size() == 1 ? 90 : 35 + 110.0 * i / (standing.size() - 1));
            Location spot = standOn(center.clone().add(Math.cos(angle) * 5.0, 0, Math.sin(angle) * 5.0), center);
            spot.setDirection(center.clone().add(0, 0, -1).toVector().subtract(spot.toVector()).setY(0));
            spot.setPitch(0f);
            bring(standing.get(i), spot, false);
        }
        for (Player watcher : watchers) {
            Location above = center.clone().add(0, 3.0, 6.5);
            above.setYaw(180f);
            above.setPitch(20f);
            bring(watcher, above, false);
        }
        Location sign = center.clone().add(0, 3.6, -1.5 - rows * SPACING);
        TextDisplay label = world.spawn(sign, TextDisplay.class, display -> {
            display.text(Text.mm(crew ? "<green><bold>CREW WINS" : "<red><bold>IMPOSTORS WIN"));
            display.setBillboard(Display.Billboard.CENTER);
            display.setShadowed(true);
            display.setBrightness(new Display.Brightness(15, 15));
            display.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(3f, 3f, 3f), new AxisAngle4f()));
            display.setPersistent(false);
            plugin.tag(display);
        });
        props.add(label.getUniqueId());
        if (!crew) {
            world.playSound(center, Sound.ENTITY_WITHER_SPAWN, SoundCategory.PLAYERS, 0.8f, 0.7f);
        }

        int total = seconds * 20;
        int[] tick = {0};
        task = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            int t = tick[0]++;
            if (t >= total) {
                stop();
                return;
            }
            if (crew) {
                if (t % 8 == 0) {
                    launch(center, Color.LIME, Color.GREEN, Color.WHITE, Color.AQUA);
                }
                if (t % 10 == 0) {
                    for (UUID id : guarded) {
                        Player player = Bukkit.getPlayer(id);
                        if (player != null && returns.containsKey(id) && winnersHas(player, winners)) {
                            world.spawnParticle(Particle.HAPPY_VILLAGER, player.getLocation().add(0, 1, 0), 6, 0.4, 0.6, 0.4, 0);
                        }
                    }
                }
            } else {
                if (t % 12 == 0) {
                    launch(center, Color.RED, Color.MAROON, Color.BLACK, Color.ORANGE);
                }
                if (t % 30 == 0) {
                    world.strikeLightningEffect(ring(center));
                }
                if (t % 10 == 0) {
                    for (Player player : winners) {
                        if (player.isOnline() && returns.containsKey(player.getUniqueId())) {
                            world.spawnParticle(Particle.SOUL_FIRE_FLAME, player.getLocation().add(0, 0.2, 0), 6, 0.35, 0.05, 0.35, 0.01);
                        }
                    }
                }
            }
        }, 10L, 1L);
    }

    private static boolean winnersHas(Player player, List<Player> winners) {
        for (Player winner : winners) {
            if (winner.getUniqueId().equals(player.getUniqueId())) {
                return true;
            }
        }
        return false;
    }

    /** Somewhere to stand at spot, or the middle if there is nothing near. */
    private static Location standOn(Location spot, Location center) {
        if (SafeLocations.canStand(spot.getBlock())) {
            return spot;
        }
        Location near = SafeLocations.findNear(spot, 1, 3);
        return near != null ? near : center.clone();
    }

    private void bring(Player player, Location spot, boolean winner) {
        if (!player.isOnline() || player.isDead()) {
            return;
        }
        Location from = player.getLocation();
        returns.put(player.getUniqueId(), from);
        plugin.meetings().markAway(player, from);
        player.closeInventory();
        player.leaveVehicle();
        player.setGliding(false);
        player.setFallDistance(0f);
        player.setVelocity(new Vector(0, 0, 0));
        if (player.getGameMode() != GameMode.SPECTATOR) {
            if (!player.isInvulnerable()) {
                Unhurt.keep(plugin, player);
                guarded.add(player.getUniqueId());
            }
            if (winner) {
                player.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 20 * 60, 0, false, false, false));
            }
        }
        Teleports.go(plugin, player, spot);
    }

    private Location ring(Location center) {
        double angle = random.nextDouble() * 2 * Math.PI;
        return center.clone().add(Math.cos(angle) * SHOW_RADIUS, -1, Math.sin(angle) * SHOW_RADIUS);
    }

    private void launch(Location center, Color... colors) {
        Location from = ring(center);
        World world = from.getWorld();
        FireworkEffect.Type[] types = {FireworkEffect.Type.BALL_LARGE, FireworkEffect.Type.STAR, FireworkEffect.Type.BURST, FireworkEffect.Type.BALL};
        Color first = colors[random.nextInt(colors.length)];
        Color second = colors[random.nextInt(colors.length)];
        world.spawn(from, Firework.class, rocket -> {
            FireworkMeta meta = rocket.getFireworkMeta();
            meta.addEffect(FireworkEffect.builder().with(types[random.nextInt(types.length)]).withColor(first, second)
                    .withFade(colors[random.nextInt(colors.length)]).flicker(random.nextBoolean()).trail(true).build());
            // High enough to burst well above everyone's heads.
            meta.setPower(2);
            rocket.setFireworkMeta(meta);
            plugin.tag(rocket);
        });
    }

    /** Ends the scene now: everyone back where they were, the room taken down. */
    public void stop() {
        end(true);
    }

    private void end(boolean takeDownRoom) {
        if (task != null) {
            task.cancel();
            task = null;
        }
        for (UUID id : props) {
            Entity entity = Bukkit.getEntity(id);
            if (entity != null) {
                entity.remove();
            }
        }
        props.clear();
        for (Map.Entry<UUID, Location> entry : returns.entrySet()) {
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player == null) {
                continue;
            }
            if (guarded.contains(entry.getKey())) {
                Unhurt.release(plugin, player, false);
            }
            player.removePotionEffect(PotionEffectType.GLOWING);
            plugin.meetings().clearAway(player);
            Location back = entry.getValue();
            if (back.getWorld() != null && Bukkit.getWorld(back.getWorld().getUID()) != null && !player.isDead()) {
                player.setFallDistance(0f);
                player.setVelocity(new Vector(0, 0, 0));
                Teleports.go(plugin, player, back);
            }
        }
        boolean had = !returns.isEmpty();
        returns.clear();
        guarded.clear();
        if (takeDownRoom && (had || !plugin.game().isActive())) {
            plugin.meetings().releaseRoom();
        }
    }
}
