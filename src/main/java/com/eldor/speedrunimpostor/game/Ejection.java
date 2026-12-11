package com.eldor.speedrunimpostor.game;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FireworkEffect;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Player;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

/**
 * The way a player voted out leaves the meeting room, for everyone to watch: shot out of it like
 * a cannonball, falling away below the platform, or, for the Jester, straight up to burst like a
 * firework. The player is still alive and visible while they fly; what comes after (the verdict,
 * the ghost) runs when the flight is over, or at once if it is cut short.
 *
 * <p>Players move while the world is frozen for a meeting, so the flight needs no unfreezing.
 * Particles do not move on a client while the world is frozen: the cannon's smoke hangs where it
 * was left, drawing the arc in the air. The Jester's firework needs the world to run.
 */
final class Ejection {

    /** Up out of the seat, clear of the room's wall, before the shot. */
    private static final int RISE_TICKS = 6;
    /** The cannon's flight, until the verdict. */
    static final int CANNON_TICKS = 70;
    /** The Jester's climb before the burst. */
    private static final int CLIMB_TICKS = 30;
    /** The Jester's whole firework, burst and a moment after. */
    static final int FIREWORK_TICKS = CLIMB_TICKS + 30;

    private final SpeedrunImpostorPlugin plugin;
    private BukkitTask task;
    private Runnable then;
    private Player flier;
    private boolean wasInvulnerable;

    Ejection(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
    }

    boolean running() {
        return task != null;
    }

    boolean flying(Player player) {
        return task != null && flier != null && flier.getUniqueId().equals(player.getUniqueId());
    }

    /** Shoots the player out of the room, away from its middle. then runs when they are gone. */
    void cannon(Player player, Location center, Runnable then) {
        begin(player, then);
        Vector out = player.getLocation().toVector().subtract(center.toVector()).setY(0);
        if (out.lengthSquared() < 0.01) {
            double angle = Math.random() * 2 * Math.PI;
            out = new Vector(Math.cos(angle), 0, Math.sin(angle));
        }
        Vector direction = out.normalize();
        World world = player.getWorld();
        Location at = player.getLocation();
        world.playSound(at, Sound.ENTITY_GENERIC_EXPLODE, SoundCategory.PLAYERS, 1.2f, 0.7f);
        world.spawnParticle(Particle.EXPLOSION, at.clone().add(0, 0.5, 0), 3, 0.4, 0.3, 0.4, 0);
        int[] tick = {0};
        task = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!player.isOnline()) {
                complete();
                return;
            }
            int t = tick[0]++;
            if (t < RISE_TICKS) {
                player.setVelocity(direction.clone().multiply(0.15).setY(1.0));
            } else if (t == RISE_TICKS) {
                player.setVelocity(direction.clone().multiply(2.2).setY(0.7));
                world.playSound(player.getLocation(), Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, SoundCategory.PLAYERS, 2f, 0.6f);
            }
            Location here = player.getLocation().add(0, 0.8, 0);
            world.spawnParticle(Particle.CLOUD, here, 2, 0.15, 0.15, 0.15, 0.01);
            if (t % 3 == 0) {
                world.spawnParticle(Particle.LARGE_SMOKE, here, 1, 0.1, 0.1, 0.1, 0.0);
            }
            if (t >= CANNON_TICKS) {
                complete();
            }
        }, 1L, 1L);
    }

    /** The Jester goes straight up and bursts in their colours. The world must be running. */
    void firework(Player player, Runnable then) {
        begin(player, then);
        World world = player.getWorld();
        world.playSound(player.getLocation(), Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, SoundCategory.PLAYERS, 2f, 0.8f);
        int[] tick = {0};
        task = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!player.isOnline()) {
                complete();
                return;
            }
            int t = tick[0]++;
            Location here = player.getLocation();
            if (t < CLIMB_TICKS) {
                player.setVelocity(new Vector(0, 1.3, 0));
                world.spawnParticle(Particle.FIREWORK, here, 4, 0.15, 0.1, 0.15, 0.02);
                world.spawnParticle(Particle.SMALL_FLAME, here, 2, 0.1, 0.1, 0.1, 0.01);
            } else if (t == CLIMB_TICKS) {
                burst(player);
            }
            if (t >= FIREWORK_TICKS) {
                complete();
            }
        }, 1L, 1L);
    }

    private void burst(Player player) {
        World world = player.getWorld();
        Location at = player.getLocation().add(0, 1, 0);
        player.setVelocity(new Vector(0, 0, 0));
        // They drift down slowly afterwards, wherever they come down.
        player.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, 20 * 30, 0, false, false, false));
        Firework firework = world.spawn(at, Firework.class, rocket -> {
            FireworkMeta meta = rocket.getFireworkMeta();
            meta.addEffect(FireworkEffect.builder().with(FireworkEffect.Type.BALL_LARGE)
                    .withColor(Color.PURPLE, Color.LIME, Color.FUCHSIA).withFade(Color.GREEN).flicker(true).trail(true).build());
            meta.addEffect(FireworkEffect.builder().with(FireworkEffect.Type.STAR)
                    .withColor(Color.LIME, Color.PURPLE).withFade(Color.WHITE).flicker(true).build());
            meta.setPower(0);
            rocket.setFireworkMeta(meta);
            plugin.tag(rocket);
        });
        firework.detonate();
        world.playSound(at, Sound.ENTITY_WITCH_CELEBRATE, SoundCategory.PLAYERS, 3f, 1.1f);
        world.playSound(at, Sound.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, SoundCategory.PLAYERS, 3f, 1f);
    }

    private void begin(Player player, Runnable after) {
        if (task != null) {
            complete();
        }
        flier = player;
        then = after;
        wasInvulnerable = player.isInvulnerable();
        player.leaveVehicle();
        player.closeInventory();
        player.setGliding(false);
        player.setFallDistance(0f);
        // Nothing on the way hurts them: the fall, a wall, the firework.
        com.eldor.speedrunimpostor.util.Unhurt.keep(plugin, player);
    }

    /** The flight is over, or cut short: what comes after runs now. */
    void complete() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        Player player = flier;
        Runnable after = then;
        flier = null;
        then = null;
        if (player != null) {
            com.eldor.speedrunimpostor.util.Unhurt.release(plugin, player, wasInvulnerable);
            player.setFallDistance(0f);
        }
        if (after != null) {
            after.run();
        }
    }
}
