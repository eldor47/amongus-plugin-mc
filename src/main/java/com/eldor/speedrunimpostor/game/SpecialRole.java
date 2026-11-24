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
            "Make a body disappear: sneak and right-click it, or stand beside it and type <white>/ability</white>."),
    SNIPER("Sniper", Role.IMPOSTOR,
            "Your crossbow loads itself whenever your kill is ready. Its bolt kills a crewmate at any distance. A miss stays stuck where it landed."),
    WRAITH("Wraith", Role.IMPOSTOR,
            "<white>/ability</white> leaves your body standing where you are while you walk unseen for a short time. Kill someone, or wait, and you are back in your body."),
    UNDERDOG("Underdog", Role.IMPOSTOR,
            "Once you are the last impostor alive, your kill cooldown is much shorter."),
    /** Never dealt at the start: a crewmate becomes one when the impostors are out early. */
    TRAITOR("Traitor", Role.IMPOSTOR,
            "The impostors are gone and you have taken their place. You kill and sabotage as they did."),
    SHERIFF("Sheriff", Role.CREWMATE,
            "You can shoot a player beside you: sneak + swap-hands (F), or <white>/eliminate</white>. An impostor dies. Shoot a crewmate and you die instead."),
    TRACKER("Tracker", Role.CREWMATE,
            "<white>/track</white> a player, and an arrow at the top of your screen points to them."),
    /** Plays as a crewmate and is treated as one by everything but the vote. */
    JESTER("Jester", Role.CREWMATE,
            "You win, alone, if the crew votes you out. Get yourself suspected.");

    private final String display;
    private final Role side;
    private final String description;

    SpecialRole(String display, Role side, String description) {
        this.display = display;
        this.side = side;
        this.description = description;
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
