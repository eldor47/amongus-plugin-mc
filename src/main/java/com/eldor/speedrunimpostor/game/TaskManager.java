package com.eldor.speedrunimpostor.game;

import com.eldor.speedrunimpostor.Settings;
import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.hud.Sfx;
import com.eldor.speedrunimpostor.util.Loot;
import com.eldor.speedrunimpostor.util.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import io.papermc.paper.math.Position;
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
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.FurnaceExtractEvent;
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
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Crew tasks, built around the route of a speedrun. Every player gets tasks from each stage
 * of the run (Overworld, Nether, Stronghold), all of them things a runner does anyway.
 * Personal tasks feed a shared progress meter that pays out clues at configurable milestones;
 * special objectives are shared by the whole crew. The impostor gets the same kind of task
 * list, but nothing an impostor completes ever counts.
 */
public final class TaskManager implements Listener {

    public enum TaskType { COLLECT, MINE, SMELT, CRAFT, KILL, FIND_STRUCTURE, ENTER }

    /** The part of the run a task belongs to. Tasks are handed out and listed in this order. */
    public enum Stage {
        OVERWORLD("Overworld", Material.GRASS_BLOCK),
        NETHER("Nether", Material.NETHERRACK),
        STRONGHOLD("Stronghold", Material.ENDER_EYE);

        public final String display;
        /** Shown beside an unfinished task of this stage. */
        public final Material icon;

        Stage(String display, Material icon) {
            this.display = display;
            this.icon = icon;
        }

        public String configKey() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** One task from config.yml. */
    public static final class TaskDef {
        public final String id;
        public final TaskType type;
        public final String name;
        public final int amount;
        public final Stage stage;
        private final Set<Material> materials = new HashSet<>();
        private final Set<EntityType> entities = new HashSet<>();
        private final List<Structure> structures = new ArrayList<>();
        private final Set<World.Environment> dimensions = new HashSet<>();
        private boolean edible;
        private boolean hostile;

        private TaskDef(String id, TaskType type, String name, int amount, Stage stage) {
            this.id = id;
            this.type = type;
            this.name = name;
            this.amount = amount;
            this.stage = stage;
        }

        boolean matches(Material material) {
            return materials.contains(material) || (edible && material.isEdible());
        }

        boolean matches(Entity entity) {
            return entities.contains(entity.getType()) || (hostile && entity instanceof Enemy);
        }

        private boolean hasTargets() {
            return edible || hostile || !materials.isEmpty() || !entities.isEmpty() || !structures.isEmpty() || !dimensions.isEmpty();
        }

        /** True for tasks that are finished by being somewhere rather than by doing something. */
        private boolean isPlace() {
            return type == TaskType.FIND_STRUCTURE || type == TaskType.ENTER;
        }

        /** An item that stands for this task in menus. */
        public Material icon() {
            if (type == TaskType.ENTER) {
                return dimensions.contains(World.Environment.NETHER) ? Material.OBSIDIAN
                        : dimensions.contains(World.Environment.THE_END) ? Material.END_STONE
                        : Material.GRASS_BLOCK;
            }
            if (type == TaskType.FIND_STRUCTURE) {
                String key = id.toLowerCase(Locale.ROOT);
                return key.contains("village") ? Material.BELL
                        : key.contains("fortress") ? Material.NETHER_BRICKS
                        : key.contains("bastion") ? Material.GILDED_BLACKSTONE
                        : key.contains("stronghold") ? Material.ENDER_EYE
                        : Material.FILLED_MAP;
            }
            return materials.stream().filter(Material::isItem).min(Comparator.comparing(Enum::name)).orElse(Material.PAPER);
        }
    }

    /** A task assigned to one player. */
    public static final class PlayerTask {
        public final TaskDef def;
        public int progress;
        public boolean done;

        private PlayerTask(TaskDef def) {
            this.def = def;
        }
    }

    private final SpeedrunImpostorPlugin plugin;
    private final List<TaskDef> pool = new ArrayList<>();
    private final List<TaskDef> special = new ArrayList<>();
    private final Set<String> specialDone = new LinkedHashSet<>();
    /** A structure the crew is pointed to when an objective is completed. */
    private record Hint(String name, List<Structure> structures) {
    }

    private static final String[] COMPASS = {"NORTH", "NORTH-EAST", "EAST", "SOUTH-EAST", "SOUTH", "SOUTH-WEST", "WEST", "NORTH-WEST"};
    /** Fortresses and bastions share one grid in the Nether: one of the two in every 27 x 27 chunks. */
    private static final int NETHER_REGION = 27 * 16;

    private final Map<String, Hint> specialHints = new HashMap<>();
    /** What everyone gets when a crew objective is completed, by the objective's id. */
    private final Map<String, List<Loot>> specialRewards = new HashMap<>();
    private final Set<Integer> awarded = new HashSet<>();
    private int jammedUntil = -1;

    public TaskManager(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
        loadDefinitions();
    }

    // ------------------------------------------------------------------ config

    public void loadDefinitions() {
        pool.clear();
        special.clear();
        for (Map<?, ?> raw : plugin.getConfig().getMapList("tasks.pool")) {
            TaskDef def = parse(raw);
            if (def != null) {
                pool.add(def);
            }
        }
        for (Map<?, ?> raw : plugin.getConfig().getMapList("tasks.special")) {
            TaskDef def = parse(raw);
            if (def != null && (def.type == TaskType.COLLECT || def.isPlace())) {
                special.add(def);
            } else if (def != null) {
                plugin.getLogger().warning("Special task '" + def.id + "': only COLLECT, FIND_STRUCTURE and ENTER are supported here.");
            }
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
            List<Structure> structures = structuresStartingWith(prefix);
            if (structures.isEmpty()) {
                plugin.getLogger().warning("tasks.special-hints." + def.id + ": no structure starts with '" + target + "'.");
            } else {
                specialHints.put(def.id, new Hint(prefix.replace('_', ' '), structures));
            }
        }
        for (Stage stage : Stage.values()) {
            int wanted = plugin.settings().tasksPerStage.getOrDefault(stage, 0);
            long available = pool.stream().filter(def -> def.stage == stage).count();
            if (wanted > available) {
                plugin.getLogger().warning("tasks.per-stage." + stage.configKey() + " is " + wanted + " but the pool only has "
                        + available + " " + stage.display + " task(s).");
            }
        }
    }

    private TaskDef parse(Map<?, ?> raw) {
        String id = String.valueOf(raw.get("id"));
        TaskType type;
        try {
            type = TaskType.valueOf(String.valueOf(raw.get("type")).toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            plugin.getLogger().warning("Task '" + id + "' has unknown type '" + raw.get("type") + "'; skipping.");
            return null;
        }
        int amount = raw.get("amount") instanceof Number number ? Math.max(1, number.intValue()) : 1;
        if (type == TaskType.FIND_STRUCTURE || type == TaskType.ENTER) {
            amount = 1;
        }
        Stage stage = Stage.OVERWORLD;
        if (raw.get("stage") != null) {
            try {
                stage = Stage.valueOf(String.valueOf(raw.get("stage")).trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                plugin.getLogger().warning("Task '" + id + "' has unknown stage '" + raw.get("stage") + "'; using overworld.");
            }
        }
        String name = raw.get("name") != null ? String.valueOf(raw.get("name")) : Text.pretty(id);
        TaskDef def = new TaskDef(id, type, name, amount, stage);
        if (raw.get("targets") instanceof List<?> targets) {
            for (Object target : targets) {
                addTarget(def, String.valueOf(target).trim());
            }
        }
        if (!def.hasTargets()) {
            plugin.getLogger().warning("Task '" + id + "' has no valid targets; skipping.");
            return null;
        }
        return def;
    }

    private void addTarget(TaskDef def, String target) {
        String lower = target.toLowerCase(Locale.ROOT);
        switch (def.type) {
            case KILL -> {
                if (lower.equals("@hostile")) {
                    def.hostile = true;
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
                def.structures.addAll(structuresStartingWith(lower));
                if (def.structures.isEmpty()) {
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
                    String first = def.type == TaskType.MINE ? Tag.REGISTRY_BLOCKS : Tag.REGISTRY_ITEMS;
                    String second = def.type == TaskType.MINE ? Tag.REGISTRY_ITEMS : Tag.REGISTRY_BLOCKS;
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

    /** Gives every participant (the impostor included) random personal tasks from each stage of the run. */
    void assignAll() {
        specialDone.clear();
        awarded.clear();
        jammedUntil = -1;
        Settings settings = plugin.settings();
        if (!settings.tasksEnabled || pool.isEmpty()) {
            return;
        }
        Map<Stage, List<TaskDef>> byStage = new EnumMap<>(Stage.class);
        for (TaskDef def : pool) {
            byStage.computeIfAbsent(def.stage, stage -> new ArrayList<>()).add(def);
        }
        for (PlayerData pd : plugin.game().participants()) {
            pd.tasks.clear();
            for (Stage stage : Stage.values()) {
                List<TaskDef> shuffled = new ArrayList<>(byStage.getOrDefault(stage, List.of()));
                Collections.shuffle(shuffled);
                int count = Math.min(shuffled.size(), settings.tasksPerStage.getOrDefault(stage, 0));
                for (int i = 0; i < count; i++) {
                    pd.tasks.add(new PlayerTask(shuffled.get(i)));
                }
            }
        }
    }

    /** Resource Crisis: no task progress is recorded until the given match second (-1 clears it). */
    void jam(int untilElapsed) {
        jammedUntil = untilElapsed;
    }

    public boolean jammed() {
        return plugin.game().elapsed() < jammedUntil;
    }

    /** {completed, total} for the crew meter. Unfinished tasks of players known to be dead do not count. */
    public int[] meter() {
        int done = 0;
        int total = 0;
        for (PlayerData pd : plugin.game().participants()) {
            if (pd.isImpostor()) {
                continue;
            }
            for (PlayerTask task : pd.tasks) {
                if (task.done) {
                    done++;
                    total++;
                } else if (!pd.tasksPruned) {
                    total++;
                }
            }
        }
        return new int[] {done, total};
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

    /**
     * Whether the objective completed as number {@code completion} (1 for the first) clears a
     * player. The clears are spread over the run and lean late: with four objectives and two
     * clears it is the second and the fourth one completed, whichever they are.
     */
    private boolean clearsAt(int completion) {
        int total = special.size();
        int clears = Math.min(plugin.settings().specialClears, total);
        return total > 0 && completion * clears / total > (completion - 1) * clears / total;
    }

    /** True when the next crew objective to be completed clears a player. */
    public boolean nextObjectiveClears() {
        return clearsAt(specialDone.size() + 1);
    }

    /** How many of the objectives still open will clear a player. */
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
        return !specialRewards.getOrDefault(def.id, List.of()).isEmpty();
    }

    // ------------------------------------------------------------------ progress

    /** Once per match second: inventory-based tasks, and tasks finished by reaching a place. */
    void tick() {
        if (!plugin.settings().tasksEnabled || jammed()) {
            return;
        }
        boolean checkStructures = plugin.game().elapsed() % 2 == 0;
        for (PlayerData pd : plugin.game().living()) {
            Player player = pd.player();
            if (player == null || player.isDead()) {
                continue;
            }
            for (PlayerTask task : pd.tasks) {
                if (task.done) {
                    continue;
                }
                if (task.def.type == TaskType.COLLECT) {
                    advance(pd, task, countItems(player, task.def));
                } else if (task.def.isPlace() && reached(player, task.def, checkStructures)) {
                    advance(pd, task, 1);
                }
            }
            if (pd.isImpostor()) {
                continue;
            }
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
    private boolean reached(Player player, TaskDef def, boolean checkStructures) {
        if (def.type == TaskType.ENTER) {
            return def.dimensions.contains(player.getWorld().getEnvironment());
        }
        return def.type == TaskType.FIND_STRUCTURE && checkStructures && insideStructure(player.getLocation(), def);
    }

    private boolean insideStructure(Location location, TaskDef def) {
        World world = location.getWorld();
        for (Structure structure : def.structures) {
            if (world.hasStructureAt(Position.block(location), structure)) {
                return true;
            }
        }
        return false;
    }

    private void progress(Player player, TaskType type, Material material, Entity entity, int amount) {
        if (!plugin.game().isRunning() || !plugin.settings().tasksEnabled || jammed()) {
            return;
        }
        PlayerData pd = plugin.game().get(player);
        if (pd == null || !pd.alive) {
            return;
        }
        for (PlayerTask task : pd.tasks) {
            if (task.done || task.def.type != type) {
                continue;
            }
            if (material != null ? task.def.matches(material) : task.def.matches(entity)) {
                advance(pd, task, task.progress + amount);
            }
        }
    }

    private void advance(PlayerData pd, PlayerTask task, int value) {
        task.progress = Math.min(task.def.amount, Math.max(task.progress, value));
        if (task.progress < task.def.amount) {
            return;
        }
        task.done = true;
        Player player = pd.player();
        if (player != null) {
            Component message = Text.prefixed("<green>Task complete: <white><task></white><fake>", "task", task.def.name,
                    "fake", pd.isImpostor() ? " (fake - no crew progress)" : "");
            // The impostor is rewarded like anyone else, so a reward never gives a player away.
            List<Loot> rewards = plugin.settings().taskRewards.getOrDefault(task.def.stage, List.of());
            if (!rewards.isEmpty()) {
                ItemStack reward = Loot.pick(rewards).roll();
                message = message.append(Text.mm(" <gray>Reward: <white><n> x ", "n", String.valueOf(reward.getAmount())))
                        .append(reward.effectiveName().color(NamedTextColor.WHITE));
                for (ItemStack left : player.getInventory().addItem(reward).values()) {
                    player.getWorld().dropItemNaturally(player.getLocation(), left);
                }
            }
            player.sendMessage(message);
            Sfx.TASK.play(plugin, player);
        }
        if (!pd.isImpostor()) {
            checkMilestones();
        }
    }

    private void completeSpecial(TaskDef def, PlayerData pd) {
        specialDone.add(def.id);
        plugin.game().broadcast(Text.prefixed("<gold>Crew objective complete: <white><task></white> <gray>(<name>)", "task", def.name, "name", pd.name));
        // Something small for everyone still playing, the impostor too, so it gives nobody away.
        List<Loot> rewards = specialRewards.getOrDefault(def.id, List.of());
        if (!rewards.isEmpty()) {
            ItemStack reward = Loot.pick(rewards).roll();
            plugin.game().broadcast(Text.prefixed("<gold>Reward: <gray>everyone gets <white><n> x ", "n", String.valueOf(reward.getAmount()))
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
            List<PlayerData> candidates = new ArrayList<>();
            for (PlayerData crew : plugin.game().livingCrew()) {
                if (!crew.exonerated) {
                    candidates.add(crew);
                }
            }
            if (candidates.isEmpty()) {
                plugin.game().broadcast(Text.prefixed("<gold>Intel: <gray>there is nobody left to clear."));
            } else {
                PlayerData cleared = candidates.get(ThreadLocalRandom.current().nextInt(candidates.size()));
                cleared.exonerated = true;
                plugin.game().broadcast(Text.prefixed("<gold>Intel: <white><name></white> is <green>NOT</green> the impostor.", "name", cleared.name));
            }
        }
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
        for (PlayerData pd : plugin.game().participants()) {
            Player player = pd.player();
            if (player == null) {
                continue;
            }
            String who = pd == finder ? "you" : finder.name;
            player.sendMessage(distance < 32
                    ? Text.prefixed("<gold>Hint: <gray>the nearest <white><what></white> is right next to <who>.", "what", hint.name(), "who", who)
                    : Text.prefixed("<gold>Hint: <gray>the nearest <white><what></white> is <white><direction></white> of <who><far>.",
                            "what", hint.name(), "direction", direction, "who", who, "far", far));
        }
    }

    /**
     * The nearest of these structures. The game's own search goes ring by ring and returns the
     * first one it meets in a ring, which is often not the nearest, so in the Nether each of the
     * nine regions around the player is asked for its structure and the nearest one is taken.
     */
    public Location nearest(Location from, List<Structure> structures) {
        World world = from.getWorld();
        boolean nether = world.getEnvironment() == World.Environment.NETHER;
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
            int radius = nether && attempt == 0 ? 0 : 24;
            for (Location origin : attempt == 0 ? origins : List.of(from)) {
                for (Structure structure : structures) {
                    StructureSearchResult result = world.locateNearestStructure(origin, structure, radius, false);
                    if (result == null) {
                        continue;
                    }
                    // The search reports the corner of the structure's first chunk.
                    Location found = result.getLocation().add(8, 0, 8);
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
        int[] meter = meter();
        if (meter[1] == 0 || !plugin.game().isActive()) {
            return;
        }
        int percent = meter[0] * 100 / meter[1];
        for (Map.Entry<Integer, String> entry : plugin.settings().milestones.headMap(percent, true).entrySet()) {
            if (awarded.add(entry.getKey())) {
                String clue = clue(entry.getValue());
                plugin.game().broadcast(Text.prefixed("<gold>Crew tasks reached <white><pct>%</white>! <yellow><clue>",
                        "pct", String.valueOf(entry.getKey()), "clue", clue));
                for (Player online : Bukkit.getOnlinePlayers()) {
                    Sfx.MILESTONE.play(plugin, online);
                }
            }
        }
    }

    private String clue(String reward) {
        List<PlayerData> impostors = plugin.game().livingImpostors();
        PlayerData impostor = impostors.isEmpty() ? null : impostors.get(ThreadLocalRandom.current().nextInt(impostors.size()));
        switch (reward) {
            case "sabotage-count":
                return "Sabotages triggered so far: " + plugin.sabotage().count() + ".";
            case "impostor-biome": {
                Player player = impostor != null ? impostor.player() : null;
                if (player == null) {
                    return "The impostor could not be tracked right now.";
                }
                Biome biome = player.getLocation().getBlock().getBiome();
                NamespacedKey key = RegistryAccess.registryAccess().getRegistry(RegistryKey.BIOME).getKey(biome);
                String dimension = switch (player.getWorld().getEnvironment()) {
                    case NETHER -> "the Nether";
                    case THE_END -> "the End";
                    default -> "the Overworld";
                };
                return "The impostor was just tracked to a " + (key != null ? Text.pretty(key.getKey()) : "unknown") + " biome in " + dimension + ".";
            }
            case "vague-clue":
                return impostor == null ? "There is no living impostor to investigate." : vagueClue(impostor);
            case "major-clue": {
                if (impostor == null) {
                    return "There is no living impostor to investigate.";
                }
                List<PlayerData> crew = plugin.game().livingCrew();
                Collections.shuffle(crew);
                crew.sort((a, b) -> Boolean.compare(a.exonerated, b.exonerated));
                List<String> suspects = new ArrayList<>();
                suspects.add(impostor.name);
                for (PlayerData pd : crew) {
                    if (suspects.size() >= plugin.settings().majorSuspects) {
                        break;
                    }
                    suspects.add(pd.name);
                }
                Collections.shuffle(suspects);
                return "The impostor is one of: " + String.join(", ", suspects) + ".";
            }
            default:
                plugin.getLogger().warning("Unknown milestone reward '" + reward + "'.");
                return "No intel was recovered.";
        }
    }

    /** A hint about the impostor's name, chosen so that it fits roughly half of the living players. */
    private String vagueClue(PlayerData impostor) {
        List<PlayerData> living = plugin.game().living();
        int ideal = Math.max(2, (living.size() + 1) / 2);
        String name = impostor.name.toLowerCase(Locale.ROOT);

        String best = null;
        int bestScore = Integer.MAX_VALUE;
        int sameLength = 0;
        for (PlayerData pd : living) {
            if (pd.name.length() == impostor.name.length()) {
                sameLength++;
            }
        }
        if (Math.abs(sameLength - ideal) < bestScore) {
            bestScore = Math.abs(sameLength - ideal);
            best = "The impostor's name is " + impostor.name.length() + " characters long.";
        }
        Set<Character> seen = new HashSet<>();
        for (char c : name.toCharArray()) {
            if (!Character.isLetterOrDigit(c) || !seen.add(c)) {
                continue;
            }
            int sharing = 0;
            for (PlayerData pd : living) {
                if (pd.name.toLowerCase(Locale.ROOT).indexOf(c) >= 0) {
                    sharing++;
                }
            }
            if (Math.abs(sharing - ideal) < bestScore) {
                bestScore = Math.abs(sharing - ideal);
                best = "The impostor's name contains '" + Character.toUpperCase(c) + "'.";
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ events

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        progress(event.getPlayer(), TaskType.MINE, event.getBlock().getType(), null, 1);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onFurnaceExtract(FurnaceExtractEvent event) {
        progress(event.getPlayer(), TaskType.SMELT, event.getItemType(), null, event.getItemAmount());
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
        progress(player, TaskType.CRAFT, result.getType(), null, result.getAmount() * crafts);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityDeath(EntityDeathEvent event) {
        Player killer = event.getEntity().getKiller();
        if (killer != null) {
            progress(killer, TaskType.KILL, null, event.getEntity(), 1);
        }
    }
}
