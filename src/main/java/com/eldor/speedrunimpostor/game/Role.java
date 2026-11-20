package com.eldor.speedrunimpostor.game;

public enum Role {
    CREWMATE("Crewmate"),
    IMPOSTOR("Impostor");

    private final String display;

    Role(String display) {
        this.display = display;
    }

    public String display() {
        return display;
    }

    public static Role parse(String input) {
        return switch (input.toLowerCase()) {
            case "impostor", "imposter", "imp" -> IMPOSTOR;
            case "crewmate", "crew" -> CREWMATE;
            default -> null;
        };
    }
}
