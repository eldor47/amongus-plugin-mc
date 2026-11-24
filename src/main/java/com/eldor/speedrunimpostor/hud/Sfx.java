package com.eldor.speedrunimpostor.hud;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import net.kyori.adventure.key.Key;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The moments in a match that make a sound. The plugin ships no audio of its own: each
 * moment plays the vanilla sound listed beside it, unless the server owner has put a file
 * with the moment's name in the plugin's sounds folder, which then goes into the resource
 * pack and is played to everyone who has the pack.
 */
public enum Sfx {
    ROLE_CREW("reveal", "your role is shown at the start of a match", Sound.BLOCK_NOTE_BLOCK_CHIME, 1f, 1.2f),
    ROLE_IMPOSTOR("reveal", null, Sound.ENTITY_WITHER_SPAWN, 0.4f, 1.6f),
    MEETING("meeting", "the emergency button is pressed", Sound.BLOCK_BELL_USE, 1f, 0.8f),
    REPORT("report", "a body is reported", Sound.BLOCK_BELL_USE, 1f, 0.8f),
    /** Heard by the killer only. */
    KILL("kill", "the impostor eliminates someone (killer and victim only)", Sound.ENTITY_PLAYER_ATTACK_SWEEP, 0.3f, 0.7f),
    /** Heard by the victim only. */
    KILLED("kill", null, Sound.ENTITY_PLAYER_HURT, 1f, 0.6f),
    /** Once a second while the discussion runs out, to everyone in the meeting. */
    COUNTDOWN("countdown", "each of the last 5 seconds of the discussion", Sound.BLOCK_NOTE_BLOCK_BIT, 0.9f, 1.5f),
    VOTING("voting", "voting opens", Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 1f),
    /** Heard by the voter only; silent unless the owner supplies a sound. */
    VOTE("vote", "you cast a vote (voter only; silent without a file)", null, 0f, 0f),
    EJECT("eject", "someone is voted out", Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 0.6f, 1f),
    NO_EJECT("skip", "a vote ends with nobody voted out", Sound.BLOCK_NOTE_BLOCK_BASS, 0.6f, 1f),
    TASK("task", "you finish a task (you only)", Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.3f),
    MILESTONE("milestone", "the crew's tasks reach a milestone", Sound.BLOCK_NOTE_BLOCK_BELL, 0.8f, 1f),
    SABOTAGE("sabotage", "a sabotage begins", Sound.ENTITY_ELDER_GUARDIAN_CURSE, 0.7f, 0.8f),
    EARTHQUAKE("sabotage", null, Sound.ENTITY_WARDEN_ROAR, 0.7f, 0.8f),
    VICTORY("victory", "the match ends and your side won", Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.8f, 1f),
    DEFEAT("defeat", "the match ends and your side lost", Sound.ENTITY_ENDER_DRAGON_GROWL, 0.8f, 1f);

    /** Every file name the sounds folder understands (without {@code .ogg}), with when it plays. */
    public static final Map<String, String> FILES;

    static {
        Map<String, String> names = new LinkedHashMap<>();
        for (Sfx sfx : values()) {
            if (sfx.when != null) {
                names.put(sfx.file, sfx.when);
            }
        }
        FILES = Collections.unmodifiableMap(names);
    }

    public final String file;
    private final String when;
    private final Sound fallback;
    private final float volume;
    private final float pitch;

    Sfx(String file, String when, Sound fallback, float volume, float pitch) {
        this.file = file;
        this.when = when;
        this.fallback = fallback;
        this.volume = volume;
        this.pitch = pitch;
    }

    /** Plays the sound to this player alone. */
    public void play(SpeedrunImpostorPlugin plugin, Player player) {
        if (plugin.pack().hasSound(player, file)) {
            // Tied to the player rather than a spot, so walking or being teleported does not fade it out.
            player.playSound(net.kyori.adventure.sound.Sound.sound(Key.key(HudFont.NAMESPACE, file),
                    net.kyori.adventure.sound.Sound.Source.MASTER, 1f, 1f), net.kyori.adventure.sound.Sound.Emitter.self());
        } else if (fallback != null) {
            player.playSound(player.getLocation(), fallback, volume, pitch);
        }
    }
}
