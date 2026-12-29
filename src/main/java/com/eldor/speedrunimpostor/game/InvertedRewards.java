package com.eldor.speedrunimpostor.game;

import com.eldor.speedrunimpostor.game.TaskManager.Difficulty;
import com.eldor.speedrunimpostor.util.Loot;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.logging.Logger;

/** Inverted matches keep their own reward settings and tables, independent of ordinary matches. */
final class InvertedRewards {
    private static final String ROOT = "inverted-rewards";
    private static final List<World.Environment> REALMS = List.of(
            World.Environment.NORMAL, World.Environment.NETHER, World.Environment.THE_END);

    private final Map<World.Environment, Map<Difficulty, List<Loot>>> tables = new EnumMap<>(World.Environment.class);
    private final Map<World.Environment, Map<Difficulty, String>> descriptions = new EnumMap<>(World.Environment.class);
    private final NavigableMap<Integer, Difficulty> milestones = new TreeMap<>();
    private boolean enabled;
    private boolean objectivesEnabled;

    void load(YamlConfiguration file, Logger log) {
        enabled = file.getBoolean(ROOT + ".enabled", true);
        objectivesEnabled = file.getBoolean(ROOT + ".objectives-enabled", true);
        tables.clear();
        descriptions.clear();
        milestones.clear();
        for (World.Environment realm : REALMS) {
            Map<Difficulty, List<Loot>> byDifficulty = new EnumMap<>(Difficulty.class);
            Map<Difficulty, String> about = new EnumMap<>(Difficulty.class);
            for (Difficulty difficulty : Difficulty.values()) {
                String path = ROOT + "." + realmKey(realm) + "." + difficulty.configKey();
                List<Loot> table = read(file, path, log);
                String label = file.getString(path + ".about", "");
                // A missing or invalid override must never make an enabled task pay nothing.
                if (table.isEmpty() && file.getDefaults() != null) {
                    table = read(file.getDefaults(), path, log);
                    label = file.getDefaults().getString(path + ".about", "");
                }
                if (table.isEmpty()) {
                    Material material = realm == World.Environment.NORMAL ? Material.IRON_INGOT : Material.ENDER_PEARL;
                    int amount = difficulty.ordinal() + 2;
                    table = List.of(new Loot(material, null, null, 0, amount, amount, 1, List.of()));
                    label = table.getFirst().label();
                    log.warning("tasks.yml " + path + ": no usable items; using a safe realm reward.");
                }
                byDifficulty.put(difficulty, List.copyOf(table));
                about.put(difficulty, label == null || label.isBlank() ? "realm supplies" : label);
            }
            tables.put(realm, byDifficulty);
            descriptions.put(realm, about);
        }
        String milestonePath = ROOT + ".milestones";
        ConfigurationSection points = file.contains(milestonePath, true) || file.getDefaults() == null
                ? file.getConfigurationSection(milestonePath)
                : file.getDefaults().getConfigurationSection(milestonePath);
        if (points != null && enabled) {
            for (String key : points.getKeys(false)) {
                try {
                    int percent = Integer.parseInt(key);
                    if (percent <= 0 || percent > 100) throw new IllegalArgumentException("percent");
                    Difficulty difficulty = Difficulty.valueOf(points.getString(key, "").toUpperCase(Locale.ROOT));
                    milestones.put(percent, difficulty);
                } catch (IllegalArgumentException e) {
                    log.warning("tasks.yml " + ROOT + ".milestones." + key + ": invalid percent or difficulty, skipped.");
                }
            }
        }
    }

    private static List<Loot> read(ConfigurationSection config, String path, Logger log) {
        List<Loot> table = new ArrayList<>();
        for (Map<?, ?> row : config.getMapList(path + ".items")) {
            Loot loot = Loot.parse(row, "tasks.yml " + path, log);
            if (loot != null) table.add(loot);
        }
        return table;
    }

    private static String realmKey(World.Environment realm) {
        return switch (realm) {
            case NETHER -> "nether";
            case THE_END -> "end";
            default -> "overworld";
        };
    }

    List<Loot> table(World.Environment realm, Difficulty difficulty) {
        return tables.getOrDefault(realm, tables.get(World.Environment.NORMAL)).get(difficulty);
    }

    List<Loot> personal(World.Environment realm, Difficulty difficulty) {
        return enabled ? table(realm, difficulty) : List.of();
    }

    String description(World.Environment realm, Difficulty difficulty) {
        return enabled ? descriptions.getOrDefault(realm, descriptions.get(World.Environment.NORMAL)).get(difficulty) : "";
    }

    boolean objectivesEnabled() {
        return objectivesEnabled;
    }

    NavigableMap<Integer, Difficulty> milestones() {
        return milestones;
    }
}
