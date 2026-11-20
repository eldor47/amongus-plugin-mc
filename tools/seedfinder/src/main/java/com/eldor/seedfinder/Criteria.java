package com.eldor.seedfinder;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

import org.bukkit.configuration.file.FileConfiguration;

/** What a seed has to offer. Distances are in blocks. */
record Criteria(
        List<StructureMath.Spread> ironSets,
        double ironMax,
        int minIron,
        boolean countGolems,
        double bastionMax,
        double fortressMax,
        boolean lavaLook,
        int lavaRadius,
        int lavaMinBlocks,
        boolean lavaRequired,
        int variants) {

    static Criteria load(FileConfiguration config, Logger log) {
        List<StructureMath.Spread> sets = new ArrayList<>();
        for (String name : config.getStringList("iron.structures")) {
            StructureMath.Spread spread = StructureMath.overworldSet(name.trim());
            if (spread == null) {
                log.warning("config.yml: iron.structures has an unknown structure '" + name + "'");
            } else if (!sets.contains(spread)) {
                sets.add(spread);
            }
        }
        if (sets.isEmpty()) {
            sets.addAll(List.of(StructureMath.VILLAGE, StructureMath.SHIPWRECK, StructureMath.ABANDONED_CAMP));
        }
        return new Criteria(
                List.copyOf(sets),
                clamp(config.getDouble("iron.max-distance", 200), 32, 1000),
                Math.max(0, config.getInt("iron.min-iron", 4)),
                config.getBoolean("iron.count-golems", true),
                clamp(config.getDouble("nether.bastion-max-distance", 128), 16, 1000),
                clamp(config.getDouble("nether.fortress-max-distance", 160), 16, 1000),
                config.getBoolean("lava.look", true),
                (int) clamp(config.getInt("lava.radius", 96), 16, 192),
                Math.max(1, config.getInt("lava.min-blocks", 12)),
                config.getBoolean("lava.required", false),
                Math.clamp(config.getInt("search.variants-per-candidate", 6), 1, 64));
    }

    /** Wide limits, for describing a seed that may not meet the real ones. */
    Criteria relaxed() {
        return new Criteria(ironSets, Math.max(ironMax, 400), 0, countGolems,
                Math.max(bastionMax, 400), Math.max(fortressMax, 400),
                true, lavaRadius, lavaMinBlocks, false, variants);
    }

    String describe() {
        StringBuilder names = new StringBuilder();
        for (StructureMath.Spread spread : ironSets) {
            names.append(names.isEmpty() ? "" : ", ").append(spread.name().replace('_', ' '));
        }
        return "at least " + minIron + " iron from structures (" + names + ") within " + (int) ironMax
                + " blocks of spawn; a bastion within " + (int) bastionMax
                + " blocks of where a portal at spawn comes out; a fortress within " + (int) fortressMax
                + " blocks of that bastion"
                + (lavaRequired ? "; a surface lava pool within " + lavaRadius + " blocks of spawn" : "");
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
