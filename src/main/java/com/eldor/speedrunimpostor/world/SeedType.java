package com.eldor.speedrunimpostor.world;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * What a match starts next to. The names are the ones speedrunners use for the kinds of seed
 * they play: each is the structure that gets the run into the Nether.
 */
public enum SeedType {
    /** Built by the plugin's datapack near the middle of the world, so it is there in every seed. */
    VILLAGE("village", "Village", "village", true, new int[] {56, 72, 40}, 3),
    /** The nearest one the seed has, on a beach or in the sea close to land. */
    SHIPWRECK("shipwreck", "Shipwreck", "shipwreck", false, new int[] {16, 32, 48, 64, 88}, 4),
    /** The nearest one the seed has. Its grid is one chunk wide, so the reach is in chunks. */
    BURIED_TREASURE("buried-treasure", "Buried treasure", "buried_treasure", false, new int[] {4, 8, 12, 20}, 48),
    /** Built by the datapack near the middle of the world, always above ground. */
    RUINED_PORTAL("ruined-portal", "Ruined portal", "ruined_portal", true, new int[] {10, 16, 24, 32}, 2),
    /**
     * Built by the datapack near the middle of the world, on whatever land is there: a seed
     * often has no desert for thousands of blocks, and one in three none within 4000. Where the
     * datapack's cannot be used, the nearest one the seed has, looked for twice as far out as
     * the others.
     */
    DESERT_TEMPLE("desert-temple", "Desert temple", "desert_pyramid", true, new int[] {20, 28, 36}, 8);

    /** The name in config.yml and in commands. */
    public final String id;
    public final String display;
    /** What the ids of its structures start with, in the game and in the plugin's datapack alike. */
    public final String prefix;
    /** True when the plugin's datapack builds one near the middle of the world. */
    public final boolean inDatapack;
    /** How far from the structure the players start, in blocks: tried in this order. */
    final int[] spawnDistances;
    /** How far one of the game's own may be, in rings of that structure's grid. */
    final int reach;

    SeedType(String id, String display, String prefix, boolean inDatapack, int[] spawnDistances, int reach) {
        this.id = id;
        this.display = display;
        this.prefix = prefix;
        this.inDatapack = inDatapack;
        this.spawnDistances = spawnDistances;
        this.reach = reach;
    }

    public static SeedType byId(String text) {
        String wanted = text.trim().toLowerCase(Locale.ROOT).replace('_', '-').replace(' ', '-');
        for (SeedType type : values()) {
            if (type.id.equals(wanted)) {
                return type;
            }
        }
        return null;
    }

    public static List<String> ids() {
        List<String> ids = new ArrayList<>();
        for (SeedType type : values()) {
            ids.add(type.id);
        }
        return ids;
    }
}
