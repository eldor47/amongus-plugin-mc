package com.eldor.speedrunimpostor.game;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.hud.Sfx;
import com.eldor.speedrunimpostor.util.Loot;
import com.eldor.speedrunimpostor.util.Text;
import com.eldor.speedrunimpostor.world.InvertedWorlds;
import io.papermc.paper.event.player.PlayerTradeEvent;
import io.papermc.paper.math.Position;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Biome;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.AbstractVillager;
import org.bukkit.entity.Animals;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityBreedEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityMountEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.FurnaceExtractEvent;
import org.bukkit.event.player.PlayerShearEntityEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.generator.structure.Structure;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.StructureSearchResult;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NavigableMap;
import java.util.NavigableSet;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;

/**
 * Crew tasks. Every player holds a few personal tasks at a time, dealt from a large list in
 * tasks.yml to fit where the player is, and gets a new one whenever one is finished, so there
 * is always something to do for players who are not carrying the run. Finished tasks fill a
 * shared meter that pays out clues at milestones, and pay the player an item that is better
 * the harder the task was. Crew objectives (config.yml) are the checkpoints of the run, shared
 * by the whole crew. The impostor gets the same kind of task list, but nothing an impostor
 * completes ever counts.
 */
public final class TaskManager implements Listener {

    public enum TaskType {
        COLLECT, MINE, SMELT, CRAFT, KILL, FIND_STRUCTURE, ENTER, SHEAR, RIDE, TRADE, BREED, PEARL,
        /** Done at a site: bring items to the depot, light the signal fire, dig up the cache, kill the mob at the den. */
        DELIVER, LIGHT, DIG, BOUNTY,
        /** Done at the Parkour House: get from its start plate to its finish plate. */
        PARKOUR,
        /** Done at two sites: stand at one while anybody else stands at the other; carry a data disk from one to the other; lead a mob on a lead from one to the other. */
        CALIBRATE, CARRY, ESCORT,
        /** Ghosts only: stay close to living players. */
        WATCH,
        /** Ghosts only: fly into a block. */
        TOUCH
    }

    /** Where a task can be done. A task is only dealt to a player who is there. */
    public enum Stage {
        OVERWORLD("Overworld", World.Environment.NORMAL),
        NETHER("Nether", World.Environment.NETHER),
        END("End", World.Environment.THE_END),
        ANY("Anywhere", null);

        public final String display;
        private final World.Environment environment;

        Stage(String display, World.Environment environment) {
            this.display = display;
            this.environment = environment;
        }

        boolean fits(World.Environment where) {
            return environment == null || environment == where;
        }
    }

    /** How hard a task is, which decides what finishing it pays. */
    public enum Difficulty {
        EASY("Easy", "<green>"),
        MEDIUM("Medium", "<yellow>"),
        HARD("Hard", "<gold>"),
        EXTREME("Extreme", "<light_purple>");

        public final String display;
        /** The MiniMessage colour this difficulty is written in. */
        public final String color;

        Difficulty(String display, String color) {
            this.display = display;
            this.color = color;
        }

        public String configKey() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** One task from tasks.yml, or one crew objective from config.yml. */
    public static final class TaskDef {
        public final String id;
        public final TaskType type;
        public final String name;
        public final int amount;
        public final Stage stage;
        public final Difficulty difficulty;
        /** The id of a crew objective that has to be complete before this task is dealt, or null. */
        private String after;
        /** Only dealt while what it needs (its mob, its structure) is close to the player. */
        private boolean nearby;
        /** Only dealt while one of these structures is close to the player: hay bales are found in a village. */
        private final List<Structure> near = new ArrayList<>();
        /** PEARL: how far one throw has to carry. */
        private double distance;
        /** WATCH: how long the ghost has to stay with each player. */
        int seconds;
        private Material icon;
        private final Set<Material> materials = new HashSet<>();
        private final Set<EntityType> entities = new HashSet<>();
        private final List<Structure> structures = new ArrayList<>();
        private final Set<World.Environment> dimensions = new HashSet<>();
        private boolean edible;
        private boolean hostile;
        private boolean animal;
        /** BOUNTY: the mob, what it is called, and how it is made tougher than its kind. */
        EntityType mob;
        /** CALIBRATE, CARRY, ESCORT: the site it starts at and the one it ends at. */
        Sites.Kind from;
        Sites.Kind to;
        /** ESCORT: the mob on the lead. */
        EntityType escort;
        /** A crewmate who finishes it sends a firework up over the site; an impostor never does. */
        public boolean visual;
        public String title;
        double health;
        String gear;
        Material weapon;

        private TaskDef(String id, TaskType type, String name, int amount, Stage stage, Difficulty difficulty) {
            this.id = id;
            this.type = type;
            this.name = name;
            this.amount = amount;
            this.stage = stage;
            this.difficulty = difficulty;
        }

        boolean matches(Material material) {
            return materials.contains(material) || (edible && material.isEdible());
        }

        boolean matches(Entity entity) {
            return entities.contains(entity.getType()) || (hostile && entity instanceof Enemy)
                    || (animal && entity instanceof Animals);
        }

        private boolean hasTargets() {
            return type == TaskType.PEARL || type == TaskType.WATCH || type == TaskType.LIGHT || type == TaskType.DIG
                    || type == TaskType.PARKOUR || (from != null && to != null)
                    || mob != null || edible || hostile || animal || !materials.isEmpty() || !entities.isEmpty()
                    || !structures.isEmpty() || !dimensions.isEmpty();
        }

        /** The name without the words that only say where it is done, for where there is little room. */
        public String brief() {
            return site() == null ? name : name.replace(" to the Depot", "").replace(" at the Dig Site", "")
                    .replace(" at the Parkour House", "");
        }

        /** The kind of site this task is done at, or null for a task that is done anywhere. */
        public Sites.Kind site() {
            return switch (type) {
                case CALIBRATE, CARRY, ESCORT -> from;
                case DELIVER -> Sites.Kind.DEPOT;
                case LIGHT -> Sites.Kind.FIRE;
                case DIG -> Sites.Kind.DIG;
                case BOUNTY -> Sites.Kind.DEN;
                case PARKOUR -> Sites.Kind.PARKOUR;
                default -> null;
            };
        }

        /** ESCORT: the mob to lead, a pig unless the task names another; a strider in the Nether. */
        EntityType escortMob() {
            return escort != null ? escort : stage == Stage.NETHER ? EntityType.STRIDER : EntityType.PIG;
        }

        /** The second site of a task done at two, or null. */
        public Sites.Kind secondSite() {
            return SiteErrands.twoSites(type) ? to : null;
        }

        /** True for tasks that are finished by being somewhere rather than by doing something. */
        private boolean isPlace() {
            return type == TaskType.FIND_STRUCTURE || type == TaskType.ENTER;
        }

        /** True for the types whose targets are mobs. */
        private boolean aboutMobs() {
            return type == TaskType.KILL || type == TaskType.SHEAR || type == TaskType.RIDE || type == TaskType.TRADE
                    || type == TaskType.BREED;
        }

        /** An item that stands for this task in menus. */
        public Material icon() {
            if (icon != null) {
                return icon;
            }
            switch (type) {
                case ENTER:
                    return dimensions.contains(World.Environment.NETHER) ? Material.OBSIDIAN
                            : dimensions.contains(World.Environment.THE_END) ? Material.END_STONE
                            : Material.GRASS_BLOCK;
                case FIND_STRUCTURE: {
                    String key = id.toLowerCase(Locale.ROOT);
                    return key.contains("village") ? Material.BELL
                            : key.contains("fortress") ? Material.NETHER_BRICKS
                            : key.contains("bastion") ? Material.GILDED_BLACKSTONE
                            : key.contains("stronghold") ? Material.ENDER_EYE
                            : Material.FILLED_MAP;
                }
                case SHEAR:
                    return Material.SHEARS;
                case RIDE:
                    return Material.SADDLE;
                case TRADE:
                    return Material.EMERALD;
                case BREED:
                    return Material.WHEAT;
                case PEARL:
                    return Material.ENDER_PEARL;
                case WATCH:
                    return Material.SPYGLASS;
                case LIGHT:
                    return Material.FLINT_AND_STEEL;
                case DIG:
                    return Material.IRON_SHOVEL;
                case PARKOUR:
                    return Material.GOLDEN_BOOTS;
                case CALIBRATE:
                    return Material.COMPARATOR;
                case CARRY:
                    return Material.MUSIC_DISC_13;
                case ESCORT:
                    return Material.LEAD;
                case BOUNTY: {
                    Material egg = mob == null ? null : Material.matchMaterial(mob.name() + "_SPAWN_EGG");
                    return egg != null ? egg : Material.IRON_SWORD;
                }
                case KILL: {
                    // The mob's spawn egg, which is the closest thing the game has to a picture of it.
                    Material egg = entities.stream().min(Comparator.comparing(Enum::name))
                            .map(mob -> Material.matchMaterial(mob.name() + "_SPAWN_EGG")).orElse(null);
                    return egg != null ? egg : Material.IRON_SWORD;
                }
                default:
                    return materials.stream().filter(Material::isItem).min(Comparator.comparing(Enum::name)).orElse(Material.PAPER);
            }
        }
    }

    /** One thing the whole crew was told this match, kept for the tablet's log. */
    public record Intel(int at, String text) {
    }

    /** A task one player is working on. */
    public static final class PlayerTask {
        public final TaskDef def;
        public int progress;
        /** The site this task is done at, or null for a task that is done anywhere. */
        public Sites.Site site;
        /** Match seconds the player has spent somewhere this task cannot be done. */
        int away;
        /** WATCH: the seconds a ghost has spent with each living player. */
        final Map<UUID, Integer> watched = new HashMap<>();
        /** WATCH: the seconds with the player being watched right now, 0 when there is none. */
        int watching;
        /** CALIBRATE, CARRY, ESCORT: the site it ends at. */
        public Sites.Site site2;
        /** CALIBRATE: the seconds both sites have been held together. */
        int held;
        /** CARRY: the player has the disk. */
        public boolean carrying;
        /** ESCORT: the mob on the lead, or null before it is fetched. */
        public UUID escort;

        /** Where the player has to go next: the second site once the disk or the mob is with them. */
        public Sites.Site target() {
            return site2 != null && (carrying || escort != null) ? site2 : site;
        }

        PlayerTask(TaskDef def) {
            this.def = def;
        }
    }

    private final SpeedrunImpostorPlugin plugin;
    private final GhostTasks ghosts;
    private final MatchStats stats;
    private final Sites sites;
    private final Bounties bounties;
    private final SiteErrands errands;
    /** How often a new task is one for each kind of site, against the others. */
    private final Map<Sites.Kind, Integer> mix = new EnumMap<>(Sites.Kind.class);
    /** The same for tasks that are done anywhere. */
    private int mixPlain;
    /** What the last clue adds to the log and not to the screen: the numbers it was said about. */
    private String clueNote;
    private final List<TaskDef> pool = new ArrayList<>();
    private final List<TaskDef> special = new ArrayList<>();
    private final Set<String> specialDone = new LinkedHashSet<>();
    /** A structure the crew is pointed to when an objective is completed. */
    private record Hint(String name, List<Structure> structures) {
    }

    private static final String[] COMPASS = {"NORTH", "NORTH-EAST", "EAST", "SOUTH-EAST", "SOUTH", "SOUTH-WEST", "WEST", "NORTH-WEST"};
    /** Fortresses and bastions share one grid in the Nether: one of the two in every 27 x 27 chunks. */
    private static final int NETHER_REGION = 27 * 16;
    /** How often, in match seconds, an empty task slot is tried again. */
    private static final int REFILL_EVERY = 5;
    /** How long an answer to "is one of these close by?" is reused, in match seconds. */
    private static final int NEARBY_MEMORY = 30;

    private final Map<String, Hint> specialHints = new HashMap<>();
    /** What everyone gets when a crew objective is completed, by the objective's id. */
    private final Map<String, List<Loot>> specialRewards = new HashMap<>();
    private final Set<Integer> awarded = new HashSet<>();
    /** What the crew has been told this match, oldest first. */
    private final List<Intel> intel = new ArrayList<>();
    private int jammedUntil = -1;

    // ---- from tasks.yml ----
    /** How many tasks a player holds at a time. */
    private int active;
    /** Finished tasks per crewmate that fill the crew meter. */
    private int goalPerCrewmate;
    private boolean swapping;
    private int swapCooldown;
    /** A task is replaced once its player has been somewhere it cannot be done for this long; 0 = never. */
    private int awaySeconds;
    private double mobRange;
    private double structureRange;
    private final Map<Difficulty, Integer> weights = new EnumMap<>(Difficulty.class);
    private final Map<Difficulty, List<Loot>> rewards = new EnumMap<>(Difficulty.class);
    private final Map<Difficulty, String> rewardAbout = new EnumMap<>(Difficulty.class);
    private final InvertedRewards invertedRewards = new InvertedRewards();
    /** Percent of the crew meter -> the clue it pays. */
    private final TreeMap<Integer, String> milestones = new TreeMap<>();
    /** Percent of the crew meter -> what everyone still playing is handed. */
    private final TreeMap<Integer, List<Loot>> milestoneRewards = new TreeMap<>();
    /** Answers to "is what this task needs close to this player?", so a search is not repeated every time. */
    private final Map<String, int[]> nearbyMemory = new HashMap<>();

    public TaskManager(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
        this.ghosts = new GhostTasks(plugin, this);
        this.stats = new MatchStats(plugin, this);
        this.sites = new Sites(plugin, this);
        this.bounties = new Bounties(plugin, this);
        loadDefinitions();
        this.errands = new SiteErrands(plugin);
    }

    // ------------------------------------------------------------------ config

    /** What eliminated crewmates can still do. */
    public GhostTasks ghosts() {
        return ghosts;
    }

    /** Everyone's numbers for the match, which the clues are about. */
    public MatchStats stats() {
        return stats;
    }

    /** The marked places where tasks are done. */
    public Sites sites() {
        return sites;
    }

    public Bounties bounties() {
        return bounties;
    }

    public SiteErrands errands() {
        return errands;
    }

    public void loadDefinitions() {
        YamlConfiguration file = plugin.dataFile("tasks.yml");
        active = Math.max(0, file.getInt("active", 3));
        goalPerCrewmate = Math.max(1, file.getInt("goal-per-crewmate", 5));
        swapping = file.getBoolean("swap.enabled", true);
        swapCooldown = Math.max(0, file.getInt("swap.cooldown-seconds", 90));
        awaySeconds = Math.max(0, file.getInt("out-of-place-seconds", 60));
        mobRange = Math.max(8, file.getDouble("nearby.mob-range", 64));
        structureRange = Math.max(32, file.getDouble("nearby.structure-range", 250));
        weights.clear();
        rewards.clear();
        rewardAbout.clear();
        boolean rewarding = file.getBoolean("rewards.enabled", true);
        for (Difficulty difficulty : Difficulty.values()) {
            String key = difficulty.configKey();
            weights.put(difficulty, Math.max(0, file.getInt("weights." + key, 1)));
            List<Loot> table = new ArrayList<>();
            if (rewarding) {
                for (Map<?, ?> row : file.getMapList("rewards." + key + ".items")) {
                    Loot loot = Loot.parse(row, "tasks.yml rewards." + key, plugin.getLogger());
                    if (loot != null) {
                        table.add(loot);
                    }
                }
            }
            rewards.put(difficulty, table);
            rewardAbout.put(difficulty, table.isEmpty() ? "" : file.getString("rewards." + key + ".about", ""));
        }
        invertedRewards.load(file, plugin.getLogger());
        milestones.clear();
        // A list the server's own file has replaces the default one as a whole, line for line.
        ConfigurationSection ms = file.contains("milestones", true) || file.getDefaults() == null
                ? file.getConfigurationSection("milestones") : file.getDefaults().getConfigurationSection("milestones");
        if (ms != null) {
            for (String key : ms.getKeys(false)) {
                try {
                    int percent = Integer.parseInt(key);
                    if (percent > 0 && percent <= 100) {
                        milestones.put(percent, String.valueOf(ms.get(key)).toLowerCase(Locale.ROOT));
                    }
                } catch (NumberFormatException e) {
                    plugin.getLogger().warning("tasks.yml: ignoring a milestone whose percent is not a number: " + key);
                }
            }
        }
        milestoneRewards.clear();
        ConfigurationSection mr = file.contains("milestone-rewards", true) || file.getDefaults() == null
                ? file.getConfigurationSection("milestone-rewards") : file.getDefaults().getConfigurationSection("milestone-rewards");
        if (mr != null && rewarding) {
            for (String key : mr.getKeys(false)) {
                int percent;
                try {
                    percent = Integer.parseInt(key);
                } catch (NumberFormatException e) {
                    percent = 0;
                }
                if (percent <= 0 || percent > 100) {
                    plugin.getLogger().warning("tasks.yml: ignoring a milestone reward whose percent is not a number from 1 to 100: " + key);
                    continue;
                }
                List<Loot> items = new ArrayList<>();
                for (Map<?, ?> row : mr.getMapList(key)) {
                    Loot loot = Loot.parse(row, "tasks.yml milestone-rewards." + key, plugin.getLogger());
                    if (loot != null) {
                        items.add(loot);
                    }
                }
                if (!items.isEmpty()) {
                    milestoneRewards.put(percent, items);
                }
            }
        }

        special.clear();
        for (Map<?, ?> raw : plugin.getConfig().getMapList("tasks.special")) {
            TaskDef def = parse(raw, "config.yml");
            if (def != null && (def.type == TaskType.COLLECT || def.isPlace())) {
                special.add(def);
            } else if (def != null) {
                plugin.getLogger().warning("Special task '" + def.id + "': only COLLECT, FIND_STRUCTURE and ENTER are supported here.");
            }
        }
        pool.clear();
        Set<String> ids = new HashSet<>();
        for (Map<?, ?> raw : file.getMapList("pool")) {
            TaskDef def = parse(raw, "tasks.yml");
            if (def == null) {
                continue;
            }
            if (def.type == TaskType.WATCH || def.type == TaskType.TOUCH) {
                plugin.getLogger().warning("tasks.yml: task '" + def.id + "': " + def.type + " is a task for ghosts and belongs under ghosts.pool; skipped.");
            } else if (!ids.add(def.id)) {
                plugin.getLogger().warning("tasks.yml: there are two tasks with the id '" + def.id + "'; the second one is skipped.");
            } else if (def.after != null && special.stream().noneMatch(objective -> objective.id.equals(def.after))) {
                plugin.getLogger().warning("tasks.yml: task '" + def.id + "' waits for the crew objective '" + def.after
                        + "', which config.yml does not have; skipped.");
            } else {
                pool.add(def);
            }
        }
        ghosts.load(file);
        stats.load(file);
        sites.load(file);
        bounties.load(file);
        mix.clear();
        for (Sites.Kind kind : Sites.Kind.values()) {
            mix.put(kind, Math.max(0, file.getInt("mix." + kind.configKey(), 1)));
        }
        mixPlain = Math.max(0, file.getInt("mix.plain", 1));
        if (plugin.getConfig().contains("tasks.pool", true)) {
            plugin.getLogger().info("config.yml still has a tasks.pool list. It is no longer read: the personal tasks, their"
                    + " rewards and the clue milestones are in tasks.yml now.");
        }
        specialRewards.clear();
        if (plugin.getConfig().getBoolean("tasks.special-rewards.enabled", true)) {
            for (TaskDef def : special) {
                // An objective without a list of its own, one added by hand for instance, uses "default".
                String own = "tasks.special-rewards." + def.id;
                String path = plugin.getConfig().isList(own) ? own : "tasks.special-rewards.default";
                List<Loot> table = new ArrayList<>();
                for (Map<?, ?> row : plugin.getConfig().getMapList(path)) {
                    Loot loot = Loot.parse(row, path, plugin.getLogger());
                    if (loot != null) {
                        table.add(loot);
                    }
                }
                specialRewards.put(def.id, table);
            }
        }
        specialHints.clear();
        for (TaskDef def : special) {
            String target = plugin.getConfig().getString("tasks.special-hints." + def.id, "");
            if (target == null || target.isBlank() || target.equalsIgnoreCase("none")) {
                continue;
            }
            String prefix = target.trim().toLowerCase(Locale.ROOT);
            if (com.eldor.speedrunimpostor.world.InvertedWorlds.enabled(plugin)
                    && def.id.equals("nether") && prefix.equals("bastion")) prefix = "village";
            List<Structure> structures = structuresStartingWith(prefix);
            if (structures.isEmpty()) {
                plugin.getLogger().warning("tasks.special-hints." + def.id + ": no structure starts with '" + target + "'.");
            } else {
                specialHints.put(def.id, new Hint(prefix.replace('_', ' '), structures));
            }
        }
        if (active > 0 && pool.stream().noneMatch(def -> def.stage == Stage.OVERWORLD || def.stage == Stage.ANY)) {
            plugin.getLogger().warning("tasks.yml: the pool has no task for the Overworld, so nobody gets a task at the start.");
        }
    }

    /** A kind of site as tasks.yml names it, but not the Parkour House: null when it is none. */
    private static Sites.Kind siteKind(Object name) {
        if (name == null) {
            return null;
        }
        for (Sites.Kind kind : Sites.Kind.values()) {
            if (kind != Sites.Kind.PARKOUR && kind.configKey().equalsIgnoreCase(String.valueOf(name).trim())) {
                return kind;
            }
        }
        return null;
    }

    TaskDef parse(Map<?, ?> raw, String source) {
        String id = String.valueOf(raw.get("id"));
        TaskType type;
        try {
            type = TaskType.valueOf(String.valueOf(raw.get("type")).toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            plugin.getLogger().warning(source + ": task '" + id + "' has unknown type '" + raw.get("type") + "'; skipping.");
            return null;
        }
        int amount = raw.get("amount") instanceof Number number ? Math.max(1, number.intValue()) : 1;
        if (type == TaskType.FIND_STRUCTURE || type == TaskType.ENTER || type == TaskType.LIGHT || type == TaskType.DIG
                || type == TaskType.PARKOUR || SiteErrands.twoSites(type)) {
            amount = 1;
        }
        Stage stage = Stage.ANY;
        if (raw.get("stage") != null) {
            try {
                stage = Stage.valueOf(String.valueOf(raw.get("stage")).trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                plugin.getLogger().warning(source + ": task '" + id + "' has unknown stage '" + raw.get("stage")
                        + "' (use overworld, nether, end or any); using any.");
            }
        }
        if (com.eldor.speedrunimpostor.world.InvertedWorlds.enabled(plugin)) {
            stage = switch (id) {
                case "logs", "planks", "food", "flint", "gravel", "iron_ingots", "string", "leather", "bones", "arrows", "rotten_flesh" -> Stage.ANY;
                case "cobblestone", "flowers", "wool", "seeds", "coal", "sand", "raw_iron", "hay", "hay_many", "bread", "gunpowder",
                        "redstone", "emeralds", "diamond", "diamonds", "escort_pig", "ghost_diamond", "ghost_village",
                        "brood", "deserter", "butcher", "marksman", "hag", "raider", "beast" -> Stage.NETHER;
                case "netherrack", "quartz", "stems", "magma_blocks", "soul_sand", "glowstone", "ancient_debris", "escort_strider", "ghost_debris",
                        "gold_nuggets", "gold", "crying_obsidian", "magma_cream", "blackstone", "nether_wart", "gilded_blackstone",
                        "ghost_fortress", "ghost_bastion", "cinder", "warden", "tusk", "enforcer", "lava", "ghost_lava" -> Stage.OVERWORLD;
                default -> stage;
            };
        }
        Difficulty difficulty = Difficulty.EASY;
        if (raw.get("difficulty") != null) {
            try {
                difficulty = Difficulty.valueOf(String.valueOf(raw.get("difficulty")).trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                plugin.getLogger().warning(source + ": task '" + id + "' has unknown difficulty '" + raw.get("difficulty")
                        + "' (use easy, medium, hard or extreme); using easy.");
            }
        }
        String name = raw.get("name") != null ? String.valueOf(raw.get("name")) : Text.pretty(id);
        TaskDef def = new TaskDef(id, type, name, amount, stage, difficulty);
        if (raw.get("targets") instanceof List<?> targets) {
            for (Object target : targets) {
                addTarget(def, String.valueOf(target).trim());
            }
        }
        if (type == TaskType.BOUNTY) {
            NamespacedKey mobKey = raw.get("mob") == null ? null
                    : NamespacedKey.fromString(String.valueOf(raw.get("mob")).trim().toLowerCase(Locale.ROOT));
            EntityType mob = mobKey != null ? Registry.ENTITY_TYPE.get(mobKey) : null;
            if (mob == null || mob == EntityType.PLAYER || mob.getEntityClass() == null
                    || !LivingEntity.class.isAssignableFrom(mob.getEntityClass())) {
                plugin.getLogger().warning(source + ": bounty '" + id + "' needs a \"mob\" that is a living thing, not '" + raw.get("mob") + "'; skipping.");
                return null;
            }
            def.mob = mob;
            def.title = raw.get("title") != null ? String.valueOf(raw.get("title")) : "the " + Text.pretty(mob.name());
            def.health = raw.get("health") instanceof Number number ? Math.max(1, Math.min(1024, number.doubleValue())) : 0;
            if (raw.get("gear") != null) {
                String gear = String.valueOf(raw.get("gear")).trim().toUpperCase(Locale.ROOT);
                gear = gear.equals("GOLD") ? "GOLDEN" : gear.equals("CHAIN") ? "CHAINMAIL" : gear;
                if (Material.matchMaterial(gear + "_HELMET") != null) {
                    def.gear = gear;
                } else if (!gear.equals("NONE")) {
                    plugin.getLogger().warning(source + ": bounty '" + id + "': unknown gear '" + raw.get("gear")
                            + "' (use leather, chainmail, iron, golden, diamond or netherite).");
                }
            }
            if (raw.get("weapon") != null) {
                def.weapon = Material.matchMaterial(String.valueOf(raw.get("weapon")));
                if (def.weapon == null || !def.weapon.isItem()) {
                    plugin.getLogger().warning(source + ": bounty '" + id + "': unknown weapon '" + raw.get("weapon") + "'.");
                    def.weapon = null;
                }
            }
        }
        def.visual = Boolean.TRUE.equals(raw.get("visual"));
        if (SiteErrands.twoSites(type)) {
            def.from = siteKind(raw.get("from"));
            def.to = siteKind(raw.get("to"));
            if (def.from == null || def.to == null || def.from == def.to) {
                plugin.getLogger().warning(source + ": task '" + id + "' needs two different sites, \"from\" and \"to\" (depot, fire, dig or den); skipping.");
                return null;
            }
            if (type == TaskType.ESCORT && raw.get("mob") != null) {
                try {
                    def.escort = EntityType.valueOf(String.valueOf(raw.get("mob")).trim().toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException e) {
                    plugin.getLogger().warning(source + ": task '" + id + "' has unknown mob '" + raw.get("mob") + "'; using a pig.");
                }
            }
        }
        if (!def.hasTargets()) {
            plugin.getLogger().warning(source + ": task '" + id + "' has no valid targets; skipping.");
            return null;
        }
        if (raw.get("after") != null && !String.valueOf(raw.get("after")).isBlank()) {
            def.after = String.valueOf(raw.get("after")).trim();
        }
        def.nearby = Boolean.TRUE.equals(raw.get("nearby"));
        if (def.nearby && !(def.type == TaskType.FIND_STRUCTURE || def.aboutMobs())) {
            plugin.getLogger().warning(source + ": task '" + id + "': \"nearby\" only means something for tasks about mobs or structures; ignored.");
            def.nearby = false;
        }
        if (raw.get("near") != null && !String.valueOf(raw.get("near")).isBlank()) {
            String prefix = String.valueOf(raw.get("near")).trim().toLowerCase(Locale.ROOT);
            def.near.addAll(structuresStartingWith(prefix));
            if (def.near.isEmpty()) {
                plugin.getLogger().warning(source + ": task '" + id + "': no structure starts with '" + raw.get("near") + "'; \"near\" ignored.");
            }
        }
        def.distance = raw.get("distance") instanceof Number number ? Math.max(1, number.doubleValue()) : 30;
        def.seconds = raw.get("seconds") instanceof Number number ? Math.max(1, number.intValue()) : 20;
        if (raw.get("icon") != null) {
            Material icon = Material.matchMaterial(String.valueOf(raw.get("icon")));
            if (icon != null && icon.isItem()) {
                def.icon = icon;
            } else {
                plugin.getLogger().warning(source + ": task '" + id + "': unknown icon '" + raw.get("icon") + "'.");
            }
        }
        return def;
    }

    private void addTarget(TaskDef def, String target) {
        String lower = target.toLowerCase(Locale.ROOT);
        switch (def.type) {
            case KILL, SHEAR, RIDE, TRADE, BREED -> {
                if (lower.equals("@hostile")) {
                    def.hostile = true;
                    return;
                }
                if (lower.equals("@animal")) {
                    def.animal = true;
                    return;
                }
                NamespacedKey key = NamespacedKey.fromString(lower);
                EntityType type = key != null ? Registry.ENTITY_TYPE.get(key) : null;
                if (type != null) {
                    def.entities.add(type);
                } else {
                    plugin.getLogger().warning("Task '" + def.id + "': unknown entity '" + target + "'.");
                }
            }
            case PEARL -> plugin.getLogger().warning("Task '" + def.id + "': a PEARL task takes no targets, only a distance.");
            case WATCH -> plugin.getLogger().warning("Task '" + def.id + "': a WATCH task takes no targets, only an amount and seconds.");
            case ENTER -> {
                switch (lower) {
                    case "nether", "the_nether" -> def.dimensions.add(World.Environment.NETHER);
                    case "end", "the_end" -> def.dimensions.add(World.Environment.THE_END);
                    case "overworld" -> def.dimensions.add(World.Environment.NORMAL);
                    default -> plugin.getLogger().warning("Task '" + def.id + "': unknown dimension '" + target
                            + "' (use overworld, nether or end).");
                }
            }
            case FIND_STRUCTURE -> {
                List<Structure> found = structuresStartingWith(lower);
                def.structures.addAll(found);
                if (found.isEmpty()) {
                    plugin.getLogger().warning("Task '" + def.id + "': no structure starts with '" + target + "'.");
                }
            }
            default -> {
                if (lower.equals("@edible")) {
                    def.edible = true;
                    return;
                }
                if (lower.startsWith("#")) {
                    NamespacedKey key = NamespacedKey.fromString(lower.substring(1));
                    boolean blocks = def.type == TaskType.MINE || def.type == TaskType.TOUCH;
                    String first = blocks ? Tag.REGISTRY_BLOCKS : Tag.REGISTRY_ITEMS;
                    String second = blocks ? Tag.REGISTRY_ITEMS : Tag.REGISTRY_BLOCKS;
                    Tag<Material> tag = key != null ? Bukkit.getTag(first, key, Material.class) : null;
                    if (tag == null && key != null) {
                        tag = Bukkit.getTag(second, key, Material.class);
                    }
                    if (tag != null) {
                        def.materials.addAll(tag.getValues());
                    } else {
                        plugin.getLogger().warning("Task '" + def.id + "': unknown tag '" + target + "'.");
                    }
                    return;
                }
                Material material = Material.matchMaterial(target);
                if (material != null) {
                    def.materials.add(material);
                } else {
                    plugin.getLogger().warning("Task '" + def.id + "': unknown material '" + target + "'.");
                }
            }
        }
    }

    public static List<Structure> structuresStartingWith(String prefix) {
        List<Structure> found = new ArrayList<>();
        Registry<Structure> registry = RegistryAccess.registryAccess().getRegistry(RegistryKey.STRUCTURE);
        registry.stream().forEach(structure -> {
            NamespacedKey key = registry.getKey(structure);
            if (key != null && key.getKey().startsWith(prefix)) {
                found.add(structure);
            }
        });
        return found;
    }

    // ------------------------------------------------------------------ assignment and state

    /** Starts a match: clears what the last one left and deals everyone, the impostor included, their first tasks. */
    void assignAll() {
        specialDone.clear();
        awarded.clear();
        intel.clear();
        nearbyMemory.clear();
        jammedUntil = -1;
        stats.reset();
        plugin.locks().reset();
        bounties.reset();
        // The first set of sites goes up around the spawn while the match counts down.
        Location start = plugin.worlds().hasWorlds() ? plugin.worlds().spawnPoint() : null;
        for (PlayerData pd : plugin.game().participants()) {
            if (start == null && pd.player() != null) {
                start = pd.player().getLocation();
            }
        }
        sites.begin(plugin.settings().tasksEnabled && !pool.isEmpty() ? start : null);
        if (!plugin.settings().tasksEnabled || pool.isEmpty()) {
            return;
        }
        for (PlayerData pd : plugin.game().participants()) {
            pd.tasks.clear();
            Player player = pd.player();
            if (player != null) {
                fill(pd, player, false, null);
            }
        }
    }

    /** The match is over: the bounties and the sites go, and in a world that stays the ground is put back. */
    void matchOver() {
        errands.clear();
        bounties.reset();
        sites.clear(!plugin.worlds().hasWorlds());
    }

    /** A set of sites has been built: tasks that were waiting for one can be dealt. */
    void sitesReady(World world) {
        if (!plugin.game().isActive() || !plugin.settings().tasksEnabled) {
            return;
        }
        // The first set is ready while the match is still counting down: those tasks need no announcing.
        boolean announce = plugin.game().isRunning() && plugin.game().elapsed() > 5;
        for (PlayerData pd : plugin.game().living()) {
            Player player = pd.player();
            if (player != null && player.getWorld() == world) {
                fill(pd, player, announce, null);
            }
        }
    }

    /** True when the list has a task that is done at this kind of site, which is why one is built. */
    boolean usesSite(Sites.Kind kind) {
        return pool.stream().anyMatch(def -> def.site() == kind || def.secondSite() == kind);
    }

    /** The bounties that fit a dimension right now. */
    List<TaskDef> bounties(World.Environment where) {
        List<TaskDef> fitting = new ArrayList<>();
        for (TaskDef def : pool) {
            if (def.type == TaskType.BOUNTY && def.stage.fits(where) && (def.after == null || specialDone.contains(def.after))) {
                fitting.add(def);
            }
        }
        return fitting;
    }

    /** What the crew has been told this match, oldest first. */
    public List<Intel> intel() {
        return Collections.unmodifiableList(intel);
    }

    /** Tells one player something short: on their screen, in chat, or both (hud.notices). */
    private void note(Player player, int seconds, String message, String... placeholders) {
        String where = plugin.settings().notices;
        if (!where.equals("chat")) {
            plugin.hud().notice(player, Text.mm(message, placeholders), seconds);
        }
        if (!where.equals("screen")) {
            player.sendMessage(Text.prefixed(message, placeholders));
        }
    }

    /** A note about the player's own tasks, which stays a little shorter than the crew's intel. */
    void taskNote(Player player, String message, String... placeholders) {
        note(player, Math.max(4, plugin.settings().noticeSeconds * 2 / 3), message, placeholders);
    }

    /** Tells everyone something about the impostor or the route, and keeps it for the tablet's log. */
    private void tellCrew(String message, String... placeholders) {
        remember(message, placeholders);
        for (Player player : plugin.game().audience()) {
            note(player, plugin.settings().noticeSeconds, message, placeholders);
        }
    }

    /** As {@link #tellCrew}, with something more that only the log keeps. */
    private void tellCrewNoting(String logOnly, String message, String... placeholders) {
        tellCrew(message, placeholders);
        if (logOnly != null && !intel.isEmpty()) {
            Intel last = intel.remove(intel.size() - 1);
            intel.add(new Intel(last.at(), last.text() + " " + logOnly));
            Bukkit.getConsoleSender().sendMessage(Text.prefixed("<gray><note>", "note", logOnly));
        }
    }

    /** For the rest of the game package: something everyone is told, and that the log keeps. */
    void announce(String message, String... placeholders) {
        tellCrew(message, placeholders);
    }

    /** Something everyone is told that is no intel: the log does not keep it. */
    void tellAll(String message, String... placeholders) {
        Bukkit.getConsoleSender().sendMessage(Text.prefixed(message, placeholders));
        for (Player player : plugin.game().audience()) {
            note(player, plugin.settings().noticeSeconds, message, placeholders);
        }
    }

    private void remember(String message, String... placeholders) {
        intel.add(new Intel(plugin.game().elapsed(), PlainTextComponentSerializer.plainText().serialize(Text.mm(message, placeholders))));
        Bukkit.getConsoleSender().sendMessage(Text.prefixed(message, placeholders));
    }

    /**
     * Deals tasks into the player's empty slots, as far as there are tasks that fit.
     * {@code justDone} is the task that made room, which is not dealt straight back.
     */
    private void fill(PlayerData pd, Player player, boolean announce, String justDone) {
        while (pd.tasks.size() < active) {
            PlayerTask task = choose(pd, player, justDone);
            if (task == null) {
                return;
            }
            pd.tasks.add(task);
            pd.taskHistory.add(task.def.id);
            if (announce) {
                taskNote(player, "<gray>New task: <white><task></white> <dark_gray>(<level>)",
                        "task", task.def.name, "level", task.def.difficulty.display);
            }
            if (task.site != null && task.site.kind == Sites.Kind.PARKOUR && sites.parkour().teleports()) {
                // The house is far off and found by a command few know: a button for it.
                player.sendMessage(Text.prefixed("<gray>Your task is at the Parkour House. ")
                        .append(net.kyori.adventure.text.Component.text("[Take me there]", net.kyori.adventure.text.format.NamedTextColor.GREEN)
                                .clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/parkour"))
                                .hoverEvent(net.kyori.adventure.text.event.HoverEvent.showText(
                                        Text.mm("<gray>Stand still for a moment and you are taken there; you come back when you finish. Also /parkour, or the task in the tablet.")))));
            }
        }
    }

    /**
     * Picks a task for the player: one that can be done where they are, that they do not hold,
     * would not finish on the spot and, as long as there is a choice, have not had this match.
     * Harder tasks come up less often (the weights in tasks.yml).
     */
    private PlayerTask choose(PlayerData pd, Player player, String except) {
        World.Environment where = player.getWorld().getEnvironment();
        // The site of each kind this player can be sent to, as long as they have room for another task there:
        // one at a time at the fire, the dig and the den, two at the depot.
        Map<Sites.Kind, Sites.Site> open = new EnumMap<>(Sites.Kind.class);
        if (sites.enabled()) {
            for (Sites.Kind kind : Sites.Kind.values()) {
                Sites.Site site = sites.nearest(player.getLocation(), kind);
                if (site != null && pd.tasks.stream().filter(task -> task.site == site).count() < (kind == Sites.Kind.DEPOT ? 2 : 1)) {
                    open.put(kind, site);
                }
            }
        }
        // Sorted by where they are done; the key is null for tasks that are done anywhere.
        Map<Sites.Kind, List<TaskDef>> groups = new HashMap<>();
        for (TaskDef def : pool) {
            Sites.Kind kind = def.site();
            if (weights.getOrDefault(def.difficulty, 1) <= 0 || share(kind) <= 0 || def.id.equals(except) || !def.stage.fits(where)
                    || (kind != null && !open.containsKey(kind))
                    || (def.secondSite() != null && (open.get(kind) == null || secondFor(player, open.get(kind), def.secondSite()) == null))
                    || (def.after != null && !specialDone.contains(def.after))
                    || pd.tasks.stream().anyMatch(task -> task.def.id.equals(def.id))
                    || finishedOnTheSpot(player, def)) {
                continue;
            }
            groups.computeIfAbsent(kind, key -> new ArrayList<>()).add(def);
        }
        while (!groups.isEmpty()) {
            // First what kind of task it is, by the mix; then which one of that kind.
            List<Sites.Kind> kinds = new ArrayList<>(groups.keySet());
            int total = 0;
            for (Sites.Kind kind : kinds) {
                total += share(kind);
            }
            int roll = ThreadLocalRandom.current().nextInt(total);
            Sites.Kind picked = kinds.get(0);
            for (Sites.Kind kind : kinds) {
                roll -= share(kind);
                if (roll < 0) {
                    picked = kind;
                    break;
                }
            }
            List<TaskDef> group = groups.remove(picked);
            // One the player has not had this match, as long as there is one.
            List<TaskDef> fresh = new ArrayList<>(group);
            fresh.removeIf(def -> pd.taskHistory.contains(def.id));
            group.removeAll(fresh);
            TaskDef def = draw(player, fresh);
            if (def == null) {
                def = draw(player, group);
            }
            if (def != null) {
                PlayerTask task = new PlayerTask(def);
                task.site = picked == null ? null : open.get(picked);
                if (def.secondSite() != null) {
                    task.site2 = secondFor(player, task.site, def.secondSite());
                }
                return task;
            }
        }
        return null;
    }

    /**
     * Any site of its kind will do for a task, so it always points at the nearest one: that is the
     * one the tablet shows and the one a bounty's mob waits at. Not while a two-site task is under
     * way: the disk or the mob already came from its first site, and a calibration is being held.
     */
    private void retarget(Player player, PlayerTask task) {
        if (task.site == null || task.site.kind == Sites.Kind.PARKOUR || task.held > 0) {
            return;
        }
        boolean underway = task.carrying || task.escort != null;
        if (!underway) {
            Sites.Site near = sites.nearest(player.getLocation(), task.site.kind);
            if (near != null) {
                task.site = near;
            }
        }
        if (task.site2 != null) {
            Sites.Site second = underway ? sites.nearest(player.getLocation(), task.site2.kind) : secondFor(player, task.site, task.site2.kind);
            if (second != null) {
                task.site2 = second;
            }
        }
    }

    /** The second site of a task that starts at this one: of the same set, or else the nearest of its kind. */
    private Sites.Site secondFor(Player player, Sites.Site first, Sites.Kind kind) {
        Sites.Site same = sites.sibling(first, kind);
        return same != null ? same : sites.nearest(player.getLocation(), kind);
    }

    private int share(Sites.Kind kind) {
        return kind == null ? mixPlain : mix.getOrDefault(kind, 1);
    }

    /** One of these tasks, the harder ones less often (the weights in tasks.yml), that can be done near the player. */
    private TaskDef draw(Player player, List<TaskDef> fitting) {
        int total = 0;
        for (TaskDef def : fitting) {
            total += weights.getOrDefault(def.difficulty, 1);
        }
        while (!fitting.isEmpty()) {
            int roll = ThreadLocalRandom.current().nextInt(total);
            int at = 0;
            while (roll >= weights.getOrDefault(fitting.get(at).difficulty, 1)) {
                roll -= weights.getOrDefault(fitting.get(at).difficulty, 1);
                at++;
            }
            TaskDef def = fitting.remove(at);
            total -= weights.getOrDefault(def.difficulty, 1);
            if ((!def.nearby && def.near.isEmpty()) || isNearby(player, def)) {
                return def;
            }
        }
        return null;
    }

    /** True when dealing this task would complete it at once: the items are already held, the place already reached. */
    private boolean finishedOnTheSpot(Player player, TaskDef def) {
        return switch (def.type) {
            case COLLECT -> countItems(player, def) >= def.amount;
            case ENTER -> def.dimensions.contains(player.getWorld().getEnvironment());
            case FIND_STRUCTURE -> insideStructure(player.getLocation(), def);
            default -> false;
        };
    }

    /** Whether what a "nearby" task needs is close to the player: its mob, or its structure. */
    private boolean isNearby(Player player, TaskDef def) {
        String key = player.getUniqueId() + ":" + def.id;
        int now = plugin.game().elapsed();
        int[] known = nearbyMemory.get(key);
        if (known != null && now - known[0] < NEARBY_MEMORY) {
            return known[1] == 1;
        }
        boolean near = false;
        Location here = player.getLocation();
        if (def.type == TaskType.FIND_STRUCTURE || !def.near.isEmpty()) {
            try {
                Location found = nearest(here, def.near.isEmpty() ? def.structures : def.near, 1);
                near = found != null && Math.hypot(found.getX() - here.getX(), found.getZ() - here.getZ()) <= structureRange;
            } catch (RuntimeException e) {
                plugin.getLogger().warning("Could not look for the structure of task '" + def.id + "': " + e);
            }
        } else {
            near = !here.getWorld().getNearbyEntities(here, mobRange, mobRange, mobRange, entity -> entity instanceof LivingEntity
                    && !(entity instanceof Player) && def.matches(entity)
                    // A villager without a job has nothing to sell.
                    && (def.type != TaskType.TRADE || (entity instanceof AbstractVillager trader && trader.getRecipeCount() > 0))).isEmpty();
        }
        nearbyMemory.put(key, new int[] {now, near ? 1 : 0});
        return near;
    }

    /**
     * Takes a task away and deals another in its place. False, and nothing changes, when no
     * other task fits. Without a message the player is not told: the caller does that.
     */
    private boolean replace(PlayerData pd, Player player, PlayerTask task, String message) {
        // Looked for with the old task out of the way, so that its site has room for the new one.
        int slot = pd.tasks.indexOf(task);
        pd.tasks.remove(slot);
        PlayerTask next = choose(pd, player, task.def.id);
        if (next == null) {
            pd.tasks.add(slot, task);
            return false;
        }
        pd.tasks.add(slot, next);
        pd.taskHistory.add(next.def.id);
        if (message != null) {
            taskNote(player, message, "old", task.def.name, "task", next.def.name, "level", next.def.difficulty.display);
        }
        return true;
    }

    public boolean swappingAllowed() {
        return swapping;
    }

    /** Match seconds until this player may swap a task again; 0 when they may now. */
    public int swapWait(PlayerData pd) {
        return Math.max(0, pd.taskSwapReadyAt - plugin.game().elapsed());
    }

    /** The tablet's swap: trades one of the player's tasks for another, on a cooldown. */
    public void swap(Player player, TaskDef def) {
        PlayerData pd = plugin.game().get(player);
        if (pd == null || !pd.alive || !swapping || !plugin.settings().tasksEnabled) {
            return;
        }
        if (!plugin.game().isRunning()) {
            player.sendMessage(Text.prefixed("<gray>Tasks can be swapped again once the meeting is over."));
            return;
        }
        PlayerTask task = pd.tasks.stream().filter(held -> held.def == def).findFirst().orElse(null);
        if (task == null) {
            return;
        }
        int wait = swapWait(pd);
        if (wait > 0) {
            player.sendMessage(Text.prefixed("<gray>You can swap a task again in <white><time></white>.", "time", Text.time(wait)));
            return;
        }
        if (replace(pd, player, task, "<gray>Swapped <white><old></white> for <white><task></white> <dark_gray>(<level>)")) {
            pd.taskSwapReadyAt = plugin.game().elapsed() + swapCooldown;
        } else {
            player.sendMessage(Text.prefixed("<gray>No other task fits where you are right now."));
        }
    }

    /** Resource Crisis: no task progress is recorded until the given match second (-1 clears it). */
    void jam(int untilElapsed) {
        jammedUntil = untilElapsed;
    }

    public boolean jammed() {
        return plugin.game().elapsed() < jammedUntil;
    }

    /**
     * {finished, goal} for the crew meter. The goal is a number of finished tasks for each
     * crewmate; a crewmate known to be dead only counts for what they finished.
     */
    public int[] meter() {
        int done = 0;
        int goal = 0;
        for (PlayerData pd : plugin.game().participants()) {
            if (pd.isImpostor()) {
                continue;
            }
            done += pd.tasksDone;
            goal += pd.tasksPruned ? Math.min(pd.tasksDone, goalPerCrewmate) : goalPerCrewmate;
        }
        // What the ghosts did comes on top: it fills the meter without making it any longer.
        done += ghosts.credit();
        return new int[] {Math.min(done, goal), goal};
    }

    public int activeTasks() {
        return active;
    }

    /** Percent of the crew meter -> the clue it pays. */
    public NavigableMap<Integer, String> milestones() {
        return milestones;
    }

    /** Every percentage of the crew meter that pays a clue, an item or both, lowest first. */
    public NavigableSet<Integer> milestonePoints() {
        TreeSet<Integer> points = new TreeSet<>(milestones.keySet());
        points.addAll(invertedMatch() ? invertedRewards.milestones().keySet() : milestoneRewards.keySet());
        return points;
    }

    /** "Ender Pearl x2 + Obsidian x4": what everyone is handed at this percentage, or "" for nothing. */
    public String milestoneRewardLabel(int percent) {
        if (invertedMatch()) {
            Difficulty difficulty = invertedRewards.milestones().get(percent);
            return difficulty == null ? "" : difficulty.display + " realm supplies";
        }
        List<String> labels = new ArrayList<>();
        for (Loot loot : milestoneRewards.getOrDefault(percent, List.of())) {
            labels.add(loot.label());
        }
        return String.join(" + ", labels);
    }

    /** A few words on what finishing a task of this difficulty pays, or "" when it pays nothing. */
    public String rewardAbout(Player player, Difficulty difficulty) {
        World world = rewardWorld(player);
        return InvertedWorlds.isInverted(world) ? invertedRewards.description(world.getEnvironment(), difficulty)
                : rewardAbout.getOrDefault(difficulty, "");
    }

    private boolean invertedMatch() {
        return InvertedWorlds.isInverted(plugin.worlds().overworld());
    }

    /** A parkour visit is temporary; reward the dimension the player is returning to. */
    private World rewardWorld(Player player) {
        return sites.parkour().rewardWorld(player);
    }

    private List<Loot> rewardTable(Player player, Difficulty difficulty) {
        World world = rewardWorld(player);
        return InvertedWorlds.isInverted(world) ? invertedRewards.personal(world.getEnvironment(), difficulty)
                : rewards.getOrDefault(difficulty, List.of());
    }

    public List<TaskDef> specialTasks() {
        return special;
    }

    /**
     * True when the crew has done what it came to the Nether for, the fortress and the bastion,
     * and has not found the stronghold yet. Leaving the Nether at that point is "the blind".
     */
    public boolean readyForBlind() {
        boolean any = false;
        for (TaskDef def : special) {
            boolean done = specialDone.contains(def.id);
            if (def.id.equals("stronghold") && done) {
                return false;
            }
            if (def.id.equals("fortress") || def.id.equals("bastion")) {
                if (!done) {
                    return false;
                }
                any = true;
            }
        }
        return any;
    }

    public boolean specialDone(TaskDef def) {
        return specialDone.contains(def.id);
    }

    public boolean objectiveDone(String id) {
        return specialDone.contains(id);
    }

    /**
     * Whether the objective completed as number {@code completion} (1 for the first) names
     * three players ({@link #threeNames()}). These are spread over the run and lean late: with
     * four objectives and two of them it is the second and the fourth one completed, whichever
     * they are.
     */
    private boolean clearsAt(int completion) {
        int total = special.size();
        int clears = Math.min(plugin.settings().specialClears, total);
        return total > 0 && completion * clears / total > (completion - 1) * clears / total;
    }

    /** True when the next crew objective to be completed names three players. */
    public boolean nextObjectiveClears() {
        return clearsAt(specialDone.size() + 1);
    }

    /** How many of the objectives still open will name three players. */
    public int clearsLeft() {
        int left = 0;
        for (int completion = specialDone.size() + 1; completion <= special.size(); completion++) {
            if (clearsAt(completion)) {
                left++;
            }
        }
        return left;
    }

    /** What completing this objective points the crew to ("bastion"), or null. */
    public String hintFor(TaskDef def) {
        Hint hint = specialHints.get(def.id);
        return hint == null || alreadyFound(hint) ? null : hint.name();
    }

    /** True when the crew has completed an objective for finding one of these structures. */
    private boolean alreadyFound(Hint hint) {
        for (TaskDef other : special) {
            if (other.type == TaskType.FIND_STRUCTURE && specialDone.contains(other.id)
                    && !Collections.disjoint(other.structures, hint.structures())) {
                return true;
            }
        }
        return false;
    }

    /** True when completing an objective hands everyone an item. */
    public boolean objectiveGivesItems(TaskDef def) {
        return invertedMatch() ? invertedRewards.objectivesEnabled() : !specialRewards.getOrDefault(def.id, List.of()).isEmpty();
    }

    // ------------------------------------------------------------------ progress

    /**
     * Once per match second: inventory-based tasks, tasks finished by reaching a place, tasks
     * that have to make way because their player has gone somewhere else, and empty slots.
     */
    void tick() {
        stats.tick();
        plugin.locks().check();
        int now = plugin.game().elapsed();
        sites.tick(now);
        bounties.tick(now);
        boolean checkStructures = now % 2 == 0;
        if (!plugin.settings().tasksEnabled) {
            objectivesForCheckpoints(checkStructures);
            return;
        }
        if (jammed()) {
            return;
        }
        ghosts.tick(checkStructures);
        for (PlayerData pd : plugin.game().living()) {
            Player player = pd.player();
            if (player == null || player.isDead()) {
                continue;
            }
            World.Environment where = player.getWorld().getEnvironment();
            int refreshed = 0;
            // A copy, because finishing or replacing a task changes the list.
            for (PlayerTask task : List.copyOf(pd.tasks)) {
                retarget(player, task);
                if (task.def.type == TaskType.COLLECT) {
                    advance(pd, task, countItems(player, task.def));
                } else if (task.def.type == TaskType.DELIVER) {
                    // What they are carrying right now. It only counts once it is handed in at the depot.
                    task.progress = Math.min(task.def.amount, countItems(player, task.def));
                } else if (task.def.isPlace() && reached(player, task.def, checkStructures)) {
                    advance(pd, task, 1);
                } else if (SiteErrands.twoSites(task.def.type) && errands.tick(pd, player, task)) {
                    advance(pd, task, 1);
                }
                if (!pd.tasks.contains(task)) {
                    continue;
                }
                // Out of place: in the wrong dimension, or its site left far behind.
                boolean misplaced = !task.def.stage.fits(where) || (task.site != null && sites.leftBehind(player, task.site));
                task.away = misplaced ? task.away + 1 : 0;
                if (awaySeconds > 0 && task.away >= awaySeconds) {
                    if (replace(pd, player, task, null)) {
                        refreshed++;
                    } else {
                        // Nothing else fits right now; look again in a while.
                        task.away = Math.max(0, awaySeconds - 15);
                    }
                }
            }
            // A player who has changed dimension loses all their tasks for the old one in the
            // same second. One line in chat says so: a note on screen for each of them covered it.
            if (refreshed > 0) {
                player.sendMessage(Text.prefixed("<gray>Tasks refreshed for <white><where></white>: <white><n></white> new.",
                        "where", dimensionName(player.getWorld()), "n", String.valueOf(refreshed)));
            }
            if (pd.tasks.size() < active && now % REFILL_EVERY == 0) {
                fill(pd, player, true, null);
            }
            // The impostor completes these like anyone else. If their arrival did not count, the
            // objective staying open after they walked in first would tell everyone what they are.
            for (TaskDef def : special) {
                if (specialDone.contains(def.id)) {
                    continue;
                }
                boolean complete = def.type == TaskType.COLLECT
                        ? countItems(player, def) >= def.amount
                        : reached(player, def, checkStructures);
                if (complete) {
                    completeSpecial(def, pd);
                }
            }
        }
        errands.sweep();
    }

    private int countItems(Player player, TaskDef def) {
        int count = 0;
        for (ItemStack item : player.getInventory().getContents()) {
            if (item != null && def.matches(item.getType())) {
                count += item.getAmount();
            }
        }
        return count;
    }

    /** True when the player is standing where a FIND_STRUCTURE or ENTER task wants them. */
    /**
     * With tasks switched off there are no crew objectives to announce or reward, but the
     * checkpoint still moves with them (the Nether portal, the fortress, the bastion, the
     * stronghold, and the blind after those), so they are watched for quietly.
     */
    private void objectivesForCheckpoints(boolean checkStructures) {
        if (!plugin.settings().checkpointsEnabled || special.isEmpty()) {
            return;
        }
        for (PlayerData pd : plugin.game().living()) {
            Player player = pd.player();
            if (player == null || player.isDead()) {
                continue;
            }
            for (TaskDef def : special) {
                if (specialDone.contains(def.id)) {
                    continue;
                }
                boolean complete = def.type == TaskType.COLLECT ? countItems(player, def) >= def.amount : reached(player, def, checkStructures);
                if (complete) {
                    specialDone.add(def.id);
                    plugin.checkpoints().objectiveCompleted(def, pd);
                }
            }
        }
    }

    private boolean reached(Player player, TaskDef def, boolean checkStructures) {
        if (def.type == TaskType.ENTER) {
            return def.dimensions.contains(player.getWorld().getEnvironment());
        }
        return def.type == TaskType.FIND_STRUCTURE && checkStructures && insideStructure(player.getLocation(), def);
    }

    boolean insideStructure(Location location, TaskDef def) {
        World world = location.getWorld();
        for (Structure structure : def.structures) {
            if (world.hasStructureAt(Position.block(location), structure)) {
                return true;
            }
        }
        return false;
    }

    /** Counts something a player just did towards every task of theirs that it fits. */
    private void progress(Player player, TaskType type, Predicate<TaskDef> fits, int amount) {
        if (!plugin.game().isRunning() || !plugin.settings().tasksEnabled || jammed()) {
            return;
        }
        PlayerData pd = plugin.game().get(player);
        if (pd == null || !pd.alive) {
            return;
        }
        for (PlayerTask task : List.copyOf(pd.tasks)) {
            if (task.def.type == type && fits.test(task.def)) {
                advance(pd, task, task.progress + amount);
            }
        }
    }

    private void advance(PlayerData pd, PlayerTask task, int value) {
        task.progress = Math.min(task.def.amount, Math.max(task.progress, value));
        if (task.progress < task.def.amount || !pd.tasks.remove(task)) {
            return;
        }
        pd.tasksDone++;
        if (task.def.visual && !pd.isImpostor()) {
            // Seen by anyone around: the one thing an impostor's fake task cannot do.
            errands.flare(task.site2 != null ? task.site2 : task.site);
        }
        Player player = pd.player();
        if (player != null) {
            Component message = Text.prefixed("<green>Task complete: <white><task></white><fake>", "task", task.def.name,
                    "fake", pd.isImpostor() ? " (fake - no crew progress)" : "");
            // The impostor is rewarded like anyone else, so a reward never gives a player away.
            List<ItemStack> reward = personalReward(player, task.def.difficulty, 1);
            if (!reward.isEmpty()) {
                message = message.append(Text.mm(" <gray>Reward: ")).append(Loot.describe(reward));
            }
            player.sendMessage(message);
            Sfx.TASK.play(plugin, player);
            // The next one, straight away. A slot nothing else fits stays empty and is tried again by the
            // clock, which is also when a task the player has had before can come round again.
            fill(pd, player, true, task.def.id);
        }
        if (!pd.isImpostor()) {
            checkMilestones();
        }
    }

    private static void give(Player player, List<ItemStack> items) {
        for (ItemStack left : player.getInventory().addItem(items.stream().map(ItemStack::clone).toArray(ItemStack[]::new)).values()) {
            player.getWorld().dropItemNaturally(player.getLocation(), left);
        }
    }

    /** Both personal completions and open bounties use this single item-delivery path. */
    private List<ItemStack> personalReward(Player player, Difficulty difficulty, int rolls) {
        List<Loot> table = rewardTable(player, difficulty);
        if (table.isEmpty() || rolls <= 0) return List.of();
        List<ItemStack> all = new ArrayList<>();
        for (int i = 0; i < rolls; i++) {
            all.addAll(Loot.pick(table).rollAll());
        }
        give(player, all);
        return all;
    }

    /** Hands a player what a task of this difficulty pays, a number of times over, and tells them. */
    void pay(Player player, Difficulty difficulty, int rolls, String lead) {
        List<ItemStack> all = personalReward(player, difficulty, rolls);
        if (all.isEmpty()) return;
        player.sendMessage(Text.prefixed(lead + " ").append(Loot.describe(all)));
        Sfx.TASK.play(plugin, player);
    }

    /** The same roll for everyone in a realm, including the impostor. Other realms receive
     * supplies useful there; each recipient sees exactly what was delivered. */
    private void payInvertedCrew(Difficulty difficulty) {
        Map<World.Environment, List<ItemStack>> byRealm = new EnumMap<>(World.Environment.class);
        for (PlayerData living : plugin.game().living()) {
            Player player = living.player();
            if (player == null) continue;
            World.Environment realm = rewardWorld(player).getEnvironment();
            List<ItemStack> items = byRealm.computeIfAbsent(realm,
                    where -> Loot.pick(invertedRewards.table(where, difficulty)).rollAll());
            give(player, items);
            player.sendMessage(Text.prefixed("<gold>Crew reward: ").append(Loot.describe(items)));
        }
    }

    // ------------------------------------------------------------------ at a site

    /** The player's record if what they do right now can count, or null. */
    private PlayerData doer(Player player, boolean tell) {
        PlayerData pd = plugin.game().get(player);
        if (pd == null || !pd.alive || !plugin.game().isRunning() || !plugin.settings().tasksEnabled) {
            return null;
        }
        if (jammed()) {
            if (tell) {
                player.sendMessage(Text.prefixed("<red>Resource Crisis: <gray>nothing counts until it is over."));
            }
            return null;
        }
        return pd;
    }

    /** True when the player holds a task that is done at this site. */
    boolean holds(Player player, Sites.Site site) {
        PlayerData pd = plugin.game().get(player);
        return pd != null && pd.tasks.stream().anyMatch(task -> task.site != null && task.site.kind == site.kind);
    }

    /** The depot was clicked: every delivery for it that the player carries enough for is handed in. */
    void deliver(Player player, Sites.Site site) {
        PlayerData pd = doer(player, true);
        if (pd == null) {
            return;
        }
        PlayerTask lacking = null;
        boolean handedIn = false;
        for (PlayerTask task : List.copyOf(pd.tasks)) {
            // Any depot takes it.
            if (task.def.type != TaskType.DELIVER || task.site == null) {
                continue;
            }
            if (countItems(player, task.def) < task.def.amount) {
                lacking = lacking == null ? task : lacking;
                continue;
            }
            take(player, task.def, task.def.amount);
            advance(pd, task, task.def.amount);
            handedIn = true;
        }
        if (handedIn) {
            return;
        }
        if (lacking != null) {
            player.sendMessage(Text.prefixed("<gray>The Depot is waiting for <white><task></white>: you are carrying <white><held></white> of <white><amount></white>.",
                    "task", lacking.def.name, "held", String.valueOf(countItems(player, lacking.def)), "amount", String.valueOf(lacking.def.amount)));
        } else {
            player.sendMessage(Text.prefixed("<gray>None of your tasks brings anything to this depot."));
        }
    }

    private void take(Player player, TaskDef def, int amount) {
        ItemStack[] contents = player.getInventory().getContents();
        for (int slot = 0; slot < contents.length && amount > 0; slot++) {
            ItemStack item = contents[slot];
            if (item == null || !def.matches(item.getType())) {
                continue;
            }
            int used = Math.min(amount, item.getAmount());
            amount -= used;
            if (used >= item.getAmount()) {
                player.getInventory().setItem(slot, null);
            } else {
                item.setAmount(item.getAmount() - used);
                player.getInventory().setItem(slot, item);
            }
        }
    }

    /** The signal fire was lit, or kept going, by this player. */
    void lit(Player player, Sites.Site site) {
        PlayerData pd = doer(player, true);
        if (pd == null) {
            return;
        }
        for (PlayerTask task : List.copyOf(pd.tasks)) {
            if (task.def.type == TaskType.LIGHT && task.site != null) {
                // Any fire will do; the flare goes up from this one.
                task.site = site;
                advance(pd, task, 1);
            }
        }
    }

    /** The course of a Parkour House was finished. True when that was a task of this player's, and it counted. */
    boolean parkoured(Player player, Sites.Site site) {
        if (!holds(player, site)) {
            return false;
        }
        PlayerData pd = doer(player, true);
        if (pd == null) {
            return false;
        }
        boolean any = false;
        for (PlayerTask task : List.copyOf(pd.tasks)) {
            if (task.def.type == TaskType.PARKOUR && task.site != null) {
                advance(pd, task, 1);
                any = true;
            }
        }
        return any;
    }

    /** The cache of a dig site was opened. True when that was a task of this player's. */
    boolean dug(Player player, Sites.Site site) {
        PlayerData pd = doer(player, true);
        if (pd == null) {
            return false;
        }
        boolean any = false;
        for (PlayerTask task : List.copyOf(pd.tasks)) {
            if (task.def.type == TaskType.DIG && task.site != null) {
                advance(pd, task, 1);
                any = true;
            }
        }
        return any;
    }

    /** A bounty mob was killed. True when the killer was after it, and it counted. */
    boolean bountyKill(Player killer, TaskDef def, Sites.Site den) {
        PlayerData pd = doer(killer, false);
        if (pd == null) {
            return false;
        }
        for (PlayerTask task : List.copyOf(pd.tasks)) {
            if (task.def == def && task.site != null) {
                advance(pd, task, task.progress + 1);
                return true;
            }
        }
        return false;
    }

    private void completeSpecial(TaskDef def, PlayerData pd) {
        specialDone.add(def.id);
        Component done = Text.prefixed("<gold>Crew objective complete: <white><task></white> <gray>(<name>)", "task", def.name, "name", pd.name);
        // Something small for everyone still playing, the impostor too, so it gives nobody away.
        List<Loot> rewards = specialRewards.getOrDefault(def.id, List.of());
        if (invertedMatch()) {
            plugin.game().broadcast(done);
            if (invertedRewards.objectivesEnabled()) payInvertedCrew(Difficulty.EASY);
        } else if (rewards.isEmpty()) {
            plugin.game().broadcast(done);
        } else {
            ItemStack reward = Loot.pick(rewards).roll();
            plugin.game().broadcast(done.append(Text.mm(" <gold>Reward: <gray>everyone gets <white><n> x ", "n", String.valueOf(reward.getAmount())))
                    .append(reward.effectiveName().color(NamedTextColor.WHITE)).append(Text.mm("<gray>.")));
            for (PlayerData living : plugin.game().living()) {
                Player player = living.player();
                if (player == null) {
                    continue;
                }
                for (ItemStack left : player.getInventory().addItem(reward.clone()).values()) {
                    player.getWorld().dropItemNaturally(player.getLocation(), left);
                }
            }
        }
        pointTheWay(def, pd);
        plugin.checkpoints().objectiveCompleted(def, pd);
        if (clearsAt(specialDone.size())) {
            List<String> names = threeNames();
            if (names == null) {
                tellCrew("<gold>Intel: <gray>too few players are left to name three.");
            } else {
                tellCrew("<gold>Intel: <gray>at least one of <white><a></white>, <white><b></white> and <white><c></white> is"
                        + " <green>NOT</green> an impostor.", "a", names.get(0), "b", names.get(1), "c", names.get(2));
            }
        }
    }

    /**
     * The one thing the crew is ever told about who is who: three living players, of whom at
     * least one is no impostor. One crewmate is picked to make that true, somebody who has not
     * been picked before while there is one; the other two are anyone else alive, an impostor as
     * likely as a crewmate. Which of the three is the sure one is not said, so nobody is cleared
     * and nobody is accused. Null when fewer than three players are alive.
     */
    private List<String> threeNames() {
        List<PlayerData> crew = plugin.game().livingCrew();
        List<PlayerData> others = plugin.game().living();
        if (crew.isEmpty() || others.size() < 3) {
            return null;
        }
        Collections.shuffle(crew);
        crew.sort((a, b) -> Boolean.compare(a.exonerated, b.exonerated));
        PlayerData sure = crew.get(0);
        sure.exonerated = true;
        others.remove(sure);
        Collections.shuffle(others);
        List<String> names = new ArrayList<>(List.of(sure.name, others.get(0).name, others.get(1).name));
        Collections.shuffle(names);
        return names;
    }

    /** Tells everyone which way the next structure lies from the player who completed the objective. */
    private void pointTheWay(TaskDef def, PlayerData finder) {
        Hint hint = specialHints.get(def.id);
        Player at = finder.player();
        if (hint == null || at == null || alreadyFound(hint)) {
            return;
        }
        Location from = at.getLocation();
        Location target;
        try {
            target = nearest(from, hint.structures());
        } catch (RuntimeException e) {
            plugin.getLogger().warning("Could not look for a " + hint.name() + ": " + e);
            return;
        }
        if (target == null) {
            return;
        }
        double dx = target.getX() - from.getX();
        double dz = target.getZ() - from.getZ();
        double distance = Math.hypot(dx, dz);
        // North is towards negative z, east towards positive x.
        int point = (int) Math.round(Math.toDegrees(Math.atan2(dx, -dz)) / 45.0);
        String direction = COMPASS[((point % 8) + 8) % 8];
        String far = plugin.getConfig().getBoolean("tasks.hint-distance", false)
                ? " (about " + Math.max(10, Math.round(distance / 10.0) * 10) + " blocks)" : "";
        String message = distance < 32 ? "<gold>Hint: <gray>the nearest <white><what></white> is right next to <who>."
                : "<gold>Hint: <gray>the nearest <white><what></white> is <white><direction></white> of <who><far>.";
        remember(message, "what", hint.name(), "direction", direction, "who", finder.name, "far", far);
        for (PlayerData pd : plugin.game().participants()) {
            Player player = pd.player();
            if (player != null) {
                note(player, plugin.settings().noticeSeconds, message, "what", hint.name(), "direction", direction,
                        "who", pd == finder ? "you" : finder.name, "far", far);
            }
        }
    }

    /**
     * The nearest of these structures. The game's own search goes ring by ring and returns the
     * first one it meets in a ring, which is often not the nearest, so in the Nether each of the
     * nine regions around the player is asked for its structure and the nearest one is taken.
     */
    public Location nearest(Location from, List<Structure> structures) {
        return nearest(from, structures, 24);
    }

    /**
     * As above, looking no further than {@code reach} rings of the game's structure grid around
     * the player (one ring is roughly 500 blocks in the Overworld), which is much quicker when
     * the question is only whether one is close.
     */
    private Location nearest(Location from, List<Structure> structures, int reach) {
        World world = from.getWorld();
        boolean inverted = com.eldor.speedrunimpostor.world.InvertedWorlds.isInverted(world);
        boolean nether = (world.getEnvironment() == World.Environment.NETHER && !inverted)
                || (world.getEnvironment() == World.Environment.NORMAL && inverted);
        List<Location> origins = new ArrayList<>();
        if (nether) {
            for (int x = -1; x <= 1; x++) {
                for (int z = -1; z <= 1; z++) {
                    origins.add(from.clone().add(x * NETHER_REGION, 0, z * NETHER_REGION));
                }
            }
        } else {
            origins.add(from);
        }
        Location best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int attempt = 0; attempt < 2 && best == null; attempt++) {
            // Second attempt, only when the regions around the player had none: the game's wider search.
            int radius = nether && attempt == 0 ? 0 : reach;
            for (Location origin : attempt == 0 ? origins : List.of(from)) {
                for (Structure structure : structures) {
                    NamespacedKey id = RegistryAccess.registryAccess().getRegistry(RegistryKey.STRUCTURE).getKey(structure);
                    if (id != null) {
                        boolean customInverted = id.getNamespace().equals("inverted");
                        if (customInverted && !inverted || inverted && world.getEnvironment() != World.Environment.THE_END
                                && !customInverted && (id.getNamespace().equals("minecraft") || plugin.customGen().owns(structure))) continue;
                    }
                    // The plugin's own structures are never searched for. The datapack offers a
                    // place for one in every 12 by 12 chunks of the world and one is built: a
                    // search would have the game ask about thousands of places that are all
                    // refused, and the server would stand still for it. Where the one that was
                    // built stands is known.
                    Location found;
                    if (plugin.customGen().owns(structure)) {
                        found = plugin.customGen().where(world, structure);
                        if (found == null) {
                            continue;
                        }
                    } else {
                        StructureSearchResult result = world.locateNearestStructure(origin, structure, radius, false);
                        if (result == null) {
                            continue;
                        }
                        // The search reports the corner of the structure's first chunk.
                        found = result.getLocation().add(8, 0, 8);
                    }
                    double distance = Math.hypot(found.getX() - from.getX(), found.getZ() - from.getZ());
                    if (distance < bestDistance) {
                        bestDistance = distance;
                        best = found;
                    }
                }
            }
            if (!nether) {
                break;
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ milestones and clues

    /** Pays out every milestone the crew meter has reached. Safe to call at any time. */
    void checkMilestones() {
        // A lock that the meter has just reached opens with the task that did it, not a second later.
        plugin.locks().check();
        int[] meter = meter();
        if (meter[1] == 0 || !plugin.game().isActive()) {
            return;
        }
        int percent = meter[0] * 100 / meter[1];
        for (int point : milestonePoints().headSet(percent, true)) {
            if (!awarded.add(point)) {
                continue;
            }
            String clue = milestones.get(point);
            if (clue != null) {
                clueNote = null;
                String said = clue(clue);
                tellCrewNoting(clueNote, "<gold>Crew tasks reached <white><pct>%</white>! <yellow><clue>", "pct", String.valueOf(point), "clue", said);
            }
            List<Loot> items = milestoneRewards.getOrDefault(point, List.of());
            if (invertedMatch()) {
                Difficulty difficulty = invertedRewards.milestones().get(point);
                if (difficulty != null) {
                    tellCrew("<gold>Crew tasks reached <white><pct>%</white>! <gray>Realm supplies awarded.",
                            "pct", String.valueOf(point));
                    payInvertedCrew(difficulty);
                }
            } else if (!items.isEmpty()) {
                // For everyone still playing, the impostor too, so it gives nobody away.
                tellCrew(clue != null ? "<gold>Crew reward: <gray>everyone gets <white><items></white>."
                        : "<gold>Crew tasks reached <white><pct>%</white>! <gray>Everyone gets <white><items></white>.",
                        "pct", String.valueOf(point), "items", milestoneRewardLabel(point));
                for (PlayerData living : plugin.game().living()) {
                    Player player = living.player();
                    if (player == null) {
                        continue;
                    }
                    for (Loot loot : items) {
                        for (ItemStack left : player.getInventory().addItem(loot.rollAll().toArray(new ItemStack[0])).values()) {
                            player.getWorld().dropItemNaturally(player.getLocation(), left);
                        }
                    }
                }
            }
            for (Player online : plugin.game().audience()) {
                Sfx.MILESTONE.play(plugin, online);
            }
        }
    }

    private String clue(String reward) {
        List<PlayerData> impostors = plugin.game().livingImpostors();
        PlayerData impostor = impostors.isEmpty() ? null : impostors.get(ThreadLocalRandom.current().nextInt(impostors.size()));
        Player tracked = impostor != null ? impostor.player() : null;
        switch (reward) {
            case "impostor-stat":
            case "stat": {
                // Something about the impostor's numbers, to hold against the table on the tablet.
                int planned = (int) milestones.values().stream().filter(name -> name.equals("impostor-stat") || name.equals("stat")).count();
                MatchStats.Clue said = stats.clue(planned);
                clueNote = said.then();
                return said.sentence();
            }
            case "sabotage-count":
                return "Sabotages triggered so far: " + plugin.sabotage().count() + ".";
            case "unfound-bodies": {
                // Kills the "Alive" count does not show yet. How many there are, never who or where.
                int unfound = 0;
                for (PlayerData pd : plugin.game().participants()) {
                    if (!pd.alive && !pd.deathPublic) {
                        unfound++;
                    }
                }
                return unfound == 0 ? "There is no body waiting to be found right now."
                        : unfound == 1 ? "There is 1 body that nobody has found yet."
                        : "There are " + unfound + " bodies that nobody has found yet.";
            }
            case "impostor-dimension":
            // What used to be a clue about the letters of the impostor's name. That narrowed it down too far.
            case "vague-clue":
                return tracked == null ? "The impostor could not be tracked right now."
                        : "The impostor is in " + dimensionName(tracked.getWorld()) + " right now.";
            case "impostor-biome": {
                if (tracked == null) {
                    return "The impostor could not be tracked right now.";
                }
                Biome biome = tracked.getLocation().getBlock().getBiome();
                NamespacedKey key = RegistryAccess.registryAccess().getRegistry(RegistryKey.BIOME).getKey(biome);
                return "The impostor was just tracked to a " + (key != null ? Text.pretty(key.getKey()) : "unknown") + " biome in "
                        + dimensionName(tracked.getWorld()) + ".";
            }
            case "impostor-item": {
                if (tracked == null) {
                    return "The impostor could not be tracked right now.";
                }
                ItemStack held = tracked.getInventory().getItemInMainHand();
                return held.isEmpty() || plugin.tablet().isTablet(held) ? "The impostor has nothing in their hand right now."
                        : "The impostor is holding " + Text.pretty(held.getType().name()) + " right now.";
            }
            case "three-names":
            // What used to be a list of suspects with the impostor on it. A tasks.yml that still asks for it gets this.
            case "suspects":
            case "major-clue": {
                List<String> names = threeNames();
                return names == null ? "Too few players are left to name three."
                        : "At least one of " + names.get(0) + ", " + names.get(1) + " and " + names.get(2) + " is NOT an impostor.";
            }
            default:
                plugin.getLogger().warning("Unknown milestone reward '" + reward + "'.");
                return "No intel was recovered.";
        }
    }

    private static String dimensionName(World world) {
        return switch (world.getEnvironment()) {
            case NETHER -> "the Nether";
            case THE_END -> "the End";
            default -> "the Overworld";
        };
    }

    // ------------------------------------------------------------------ events

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        Material block = event.getBlock().getType();
        progress(event.getPlayer(), TaskType.MINE, def -> def.matches(block), 1);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onFurnaceExtract(FurnaceExtractEvent event) {
        progress(event.getPlayer(), TaskType.SMELT, def -> def.matches(event.getItemType()), event.getItemAmount());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCraft(CraftItemEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        ItemStack result = event.getRecipe().getResult();
        int crafts = 1;
        if (event.isShiftClick()) {
            // Shift-click crafts as many as the scarcest ingredient allows.
            int smallest = Integer.MAX_VALUE;
            for (ItemStack ingredient : event.getInventory().getMatrix()) {
                if (ingredient != null && !ingredient.isEmpty()) {
                    smallest = Math.min(smallest, ingredient.getAmount());
                }
            }
            crafts = smallest == Integer.MAX_VALUE ? 1 : smallest;
        }
        progress(player, TaskType.CRAFT, def -> def.matches(result.getType()), result.getAmount() * crafts);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityDeath(EntityDeathEvent event) {
        Player killer = event.getEntity().getKiller();
        if (killer != null) {
            progress(killer, TaskType.KILL, def -> def.matches(event.getEntity()), 1);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onShear(PlayerShearEntityEvent event) {
        progress(event.getPlayer(), TaskType.SHEAR, def -> def.matches(event.getEntity()), 1);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMount(EntityMountEvent event) {
        if (event.getEntity() instanceof Player player) {
            progress(player, TaskType.RIDE, def -> def.matches(event.getMount()), 1);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTrade(PlayerTradeEvent event) {
        progress(event.getPlayer(), TaskType.TRADE, def -> def.matches(event.getVillager()), 1);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreed(EntityBreedEvent event) {
        if (event.getBreeder() instanceof Player player) {
            progress(player, TaskType.BREED, def -> def.matches(event.getEntity()), 1);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPearl(PlayerTeleportEvent event) {
        if (event.getCause() != PlayerTeleportEvent.TeleportCause.ENDER_PEARL || event.getTo() == null
                || event.getTo().getWorld() != event.getFrom().getWorld()) {
            return;
        }
        double carried = event.getFrom().distance(event.getTo());
        progress(event.getPlayer(), TaskType.PEARL, def -> carried >= def.distance, 1);
    }
}
