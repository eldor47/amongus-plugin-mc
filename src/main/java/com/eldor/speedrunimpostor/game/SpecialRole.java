package com.eldor.speedrunimpostor.game;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * What a player is on top of being a crewmate or an impostor. Each one can be turned off in
 * config.yml (roles.&lt;id&gt;.enabled), and an admin can hand any of them out to try it.
 */
public enum SpecialRole {
    JANITOR("Janitor", Role.IMPOSTOR,
            "Make a body disappear: sneak and right-click it, or stand beside it and press the ability button on your tablet.",
            "Sneak + right-click a body to make it vanish."),
    SNIPER("Sniper", Role.IMPOSTOR,
            "Your crossbow loads itself whenever your kill is ready. Its bolt kills a crewmate at any distance. A miss stays stuck where it landed.",
            "Your crossbow loads when your kill is ready. Any range."),
    WRAITH("Wraith", Role.IMPOSTOR,
            "The ability button on your tablet leaves your body standing where you are while you walk unseen for a short time. Kill someone, or wait, and you are back in your body.",
            "Tablet button: leave your body and walk unseen."),
    UNDERDOG("Underdog", Role.IMPOSTOR,
            "Once you are the last impostor alive, your kill cooldown is much shorter.",
            "Last impostor alive? Your kill cooldown gets short."),
    MORPHLING("Morphling", Role.IMPOSTOR,
            "Wear another player's skin and name for a while: the head button on your tablet. Nobody is told, and a meeting ends it.",
            "Head button on your tablet: wear someone else."),
    POISONER("Poisoner", Role.IMPOSTOR,
            "Your kill does not drop them: it poisons them, and they fall a little later, wherever they are by then. A meeting does not save them.",
            "Your kill poisons: they fall a little later."),
    /** Never dealt at the start: a crewmate becomes one when the impostors are out early. */
    TRAITOR("Traitor", Role.IMPOSTOR,
            "The impostors are gone and you have taken their place. You kill and sabotage as they did.",
            "The impostors are gone. Kill and sabotage now."),
    SHERIFF("Sheriff", Role.CREWMATE,
            "You can shoot a player beside you: sneak + swap-hands (F), or <white>/eliminate</white>. An impostor dies. Shoot a crewmate and you both die.",
            "Sneak + F beside someone to shoot. Wrong one? You both die."),
    TRACKER("Tracker", Role.CREWMATE,
            "Pick a player with the ability button on your tablet, and an arrow at the top of your screen points to them.",
            "Tablet button: pick a player, an arrow follows them."),
    PROTECTOR("Protector", Role.CREWMATE,
            "Pick a player with the ability button on your tablet: for a short while, the next kill aimed at them fails.",
            "Tablet button: shield a player from the next kill."),
    /** Passive: counts more in the tally, and nobody is told whose vote that was. */
    MAYOR("Mayor", Role.CREWMATE,
            "Your vote counts twice at every meeting. Nobody is told whose vote it was.",
            "Your vote counts twice at every meeting."),
    ENGINEER("Engineer", Role.CREWMATE,
            "Fix the sabotage that is running, from wherever you are: the ability button on your tablet. You have a few fixes a match.",
            "Tablet button: fix a running sabotage from anywhere."),
    SEER("Seer", Role.CREWMATE,
            "Face a player beside you and press the ability button on your tablet: you alone learn whether they are an impostor. Once a match, by default. And you feel every kill near you, and which way it was.",
            "Tablet button, facing a player: learn if they are evil. You feel kills nearby."),
    /** Plays as a crewmate and is treated as one by everything but the vote. */
    JESTER("Jester", Role.CREWMATE,
            "You win, alone, if the crew votes you out. Get yourself suspected.",
            "Get voted out and you win alone.");

    private final String display;
    private final Role side;
    private final String description;
    private final String hint;

    SpecialRole(String display, Role side, String description, String hint) {
        this.display = display;
        this.side = side;
        this.description = description;
        this.hint = hint;
    }

    /** Plain text, short enough for a title's subtitle: what to do with the role. */
    public String hint() {
        return hint;
    }

    public String display() {
        return display;
    }

    /** The side the role plays on, and is dealt to. */
    public Role side() {
        return side;
    }

    /** MiniMessage, one sentence or two, told to the player who has the role. */
    public String description() {
        return description;
    }

    /** The name used in config.yml and in commands. */
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static SpecialRole parse(String input) {
        for (SpecialRole role : values()) {
            if (role.id().equalsIgnoreCase(input)) {
                return role;
            }
        }
        return null;
    }

    public static List<String> ids() {
        List<String> out = new ArrayList<>();
        for (SpecialRole role : values()) {
            out.add(role.id());
        }
        return out;
    }
}
