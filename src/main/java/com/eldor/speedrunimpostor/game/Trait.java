package com.eldor.speedrunimpostor.game;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Something a player is for one match that has nothing to do with their side: their size. */
public enum Trait {
    MINI("Mini", "You are tiny this match, and fit through gaps one block high."),
    GIANT("Giant", "You are huge this match. Sneak to get through a gap two blocks high.");

    private final String display;
    private final String description;

    Trait(String display, String description) {
        this.display = display;
        this.description = description;
    }

    public String display() {
        return display;
    }

    public String description() {
        return description;
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static Trait parse(String input) {
        for (Trait trait : values()) {
            if (trait.id().equalsIgnoreCase(input)) {
                return trait;
            }
        }
        return null;
    }

    public static List<String> ids() {
        List<String> out = new ArrayList<>();
        for (Trait trait : values()) {
            out.add(trait.id());
        }
        return out;
    }
}
