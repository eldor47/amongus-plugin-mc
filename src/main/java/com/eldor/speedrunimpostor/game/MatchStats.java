package com.eldor.speedrunimpostor.game;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.game.TaskManager.TaskDef;
import com.eldor.speedrunimpostor.game.TaskManager.TaskType;
import io.papermc.paper.event.player.PlayerTradeEvent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Barrel;
import org.bukkit.block.Chest;
import org.bukkit.block.Container;
import org.bukkit.block.DoubleChest;
import org.bukkit.block.ShulkerBox;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Piglin;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.entity.minecart.StorageMinecart;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * What every player has done this match, in numbers anyone can look up on the tablet: items
 * collected, mobs killed, chests opened, trades made, blocks travelled. The clues the crew
 * earns are about these numbers ("The impostor has grabbed 2 or more beds"), so a clue is
 * something to hold against the table, and an impostor who wants to blend in has to collect
 * and kill like everyone else.
 * <p>
 * "Collected" means taken from the world: picked up off the ground, taken out of a chest or a
 * furnace, crafted where the stat says so. What another player dropped, and what a player put
 * into a chest and took out again, does not count a second time.
 */
public final class MatchStats implements Listener {

    enum Kind {
        COLLECT, KILL, CHESTS, BARTER, TRADE, DISTANCE, DEATHS, TIME
    }

    /** One column of the table. */
    public static final class Stat {
        public final String id;
        /** The heading on the tablet: "Beds". */
        public final String name;
        final Kind kind;
        /** How a clue words it, with {n} for the number: "grabbed {n} beds". */
        final String clue;
        /** The same for "none at all", when "no" in place of the number would read badly. */
        final String clueNone;
        private final Material icon;
        /** COLLECT and KILL: the items or mobs that count. */
        final TaskDef targets;
        /** COLLECT: crafting one counts too. */
        final boolean crafted;
        /** TIME: where the time is spent. */
        final World.Environment dimension;
        final int index;

        private Stat(int index, String id, String name, Kind kind, String clue, String clueNone, Material icon, TaskDef targets,
                     boolean crafted, World.Environment dimension) {
            this.index = index;
            this.id = id;
            this.name = name;
            this.kind = kind;
            this.clue = clue;
            this.clueNone = clueNone;
            this.icon = icon;
            this.targets = targets;
            this.crafted = crafted;
            this.dimension = dimension;
        }

        public Material icon() {
            if (icon != null) {
                return icon;
            }
            return switch (kind) {
                case COLLECT, KILL -> targets.icon();
                case CHESTS -> Material.CHEST;
                case BARTER -> Material.GOLD_INGOT;
                case TRADE -> Material.EMERALD;
                case DISTANCE -> Material.LEATHER_BOOTS;
                case DEATHS -> Material.SKELETON_SKULL;
                case TIME -> dimension == World.Environment.NETHER ? Material.NETHERRACK
                        : dimension == World.Environment.THE_END ? Material.END_STONE : Material.CLOCK;
            };
        }
    }

    /** A clue and the numbers it was said about, for the log: they move on, the clue does not. */
    public record Clue(String sentence, String then) {
    }

    /** One player's number in one column. */
    public record Entry(PlayerData player, int value) {
    }

    /** A chest, furnace or villager a player has open: what they held going in, and what they picked up meanwhile. */
    private record Session(String key, int[] before, int[] picked) {
    }

    /** One thing that could be said about the impostor: a column, a side of a number, and who it fits. */
    private record Candidate(Stat stat, boolean atLeast, int number, Set<UUID> fits, Set<UUID> left) {
    }

    private final SpeedrunImpostorPlugin plugin;
    private final TaskManager tasks;
    /** On an item on the ground: it came out of a player's pockets, so picking it up collects nothing. */
    private final NamespacedKey handedKey;

    private final List<Stat> stats = new ArrayList<>();
    private boolean enabled;
    /** Living players who still fit every clue about an impostor: never fewer than this, while there are that many. */
    private int suspectsLeft;

    private final Map<UUID, int[]> values = new HashMap<>();
    private final Map<UUID, Double> walked = new HashMap<>();
    private final Map<UUID, Location> lastSpot = new HashMap<>();
    private final Map<UUID, Set<String>> opened = new HashMap<>();
    private final Map<UUID, Session> sessions = new HashMap<>();
    /** What players have put into each container, by column, so that taking it out again collects nothing. */
    private final Map<String, int[]> deposits = new HashMap<>();
    /** By impostor: the living players who fit every clue given about them. */
    private final Map<UUID, Set<UUID>> suspects = new HashMap<>();
    private int cluesGiven;
    private String lastClue;
    /** The columns clues have been about this match: a new clue is about another one while it can be. */
    private final Set<String> cluedColumns = new HashSet<>();
    private int deathTick = -1;
    private Location deathSpot;

    MatchStats(SpeedrunImpostorPlugin plugin, TaskManager tasks) {
        this.plugin = plugin;
        this.tasks = tasks;
        this.handedKey = new NamespacedKey(plugin, "handed");
    }

    // ------------------------------------------------------------------ config

    void load(YamlConfiguration file) {
        stats.clear();
        enabled = file.getBoolean("stats.enabled", true);
        suspectsLeft = Math.max(1, file.getInt("stats.suspects-left", 3));
        Set<String> ids = new HashSet<>();
        for (Map<?, ?> raw : file.getMapList("stats.list")) {
            String id = String.valueOf(raw.get("id"));
            Kind kind;
            try {
                kind = Kind.valueOf(String.valueOf(raw.get("type")).trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                plugin.getLogger().warning("tasks.yml stats: '" + id + "' has unknown type '" + raw.get("type")
                        + "' (use COLLECT, KILL, CHESTS, BARTER, TRADE, DISTANCE, DEATHS or TIME); skipped.");
                continue;
            }
            if (!ids.add(id)) {
                plugin.getLogger().warning("tasks.yml stats: there are two stats with the id '" + id + "'; the second one is skipped.");
                continue;
            }
            TaskDef targets = null;
            World.Environment dimension = null;
            if (kind == Kind.COLLECT || kind == Kind.KILL) {
                Map<String, Object> asTask = new LinkedHashMap<>();
                raw.forEach((key, value) -> asTask.put(String.valueOf(key), value));
                asTask.put("type", kind == Kind.COLLECT ? TaskType.COLLECT.name() : TaskType.KILL.name());
                asTask.remove("icon");
                targets = tasks.parse(asTask, "tasks.yml stats");
                if (targets == null) {
                    continue;
                }
            } else if (kind == Kind.TIME) {
                String where = raw.get("targets") instanceof List<?> list && !list.isEmpty()
                        ? String.valueOf(list.get(0)).trim().toLowerCase(Locale.ROOT) : "";
                dimension = switch (where) {
                    case "nether", "the_nether" -> World.Environment.NETHER;
                    case "end", "the_end" -> World.Environment.THE_END;
                    case "overworld" -> World.Environment.NORMAL;
                    default -> null;
                };
                if (dimension == null) {
                    plugin.getLogger().warning("tasks.yml stats: '" + id + "' needs targets: [overworld], [nether] or [end]; skipped.");
                    continue;
                }
            }
            String name = raw.get("name") != null ? String.valueOf(raw.get("name")) : id;
            String lower = name.toLowerCase(Locale.ROOT);
            String clue = raw.get("clue") != null ? String.valueOf(raw.get("clue")) : switch (kind) {
                case COLLECT -> "collected {n} " + lower;
                case KILL -> "killed {n} " + lower;
                case CHESTS -> "opened {n} chests";
                case BARTER -> "made {n} piglin trades";
                case TRADE -> "made {n} villager trades";
                case DISTANCE -> "travelled {n} blocks";
                case DEATHS -> "died {n} times";
                case TIME -> "spent {n} minutes there";
            };
            if (!clue.contains("{n}")) {
                plugin.getLogger().warning("tasks.yml stats: the clue of '" + id + "' has no {n} for the number; skipped.");
                continue;
            }
            Material icon = null;
            if (raw.get("icon") != null) {
                icon = Material.matchMaterial(String.valueOf(raw.get("icon")));
                if (icon == null || !icon.isItem()) {
                    plugin.getLogger().warning("tasks.yml stats: '" + id + "': unknown icon '" + raw.get("icon") + "'.");
                    icon = null;
                }
            }
            String none = raw.get("clue-none") != null ? String.valueOf(raw.get("clue-none")) : null;
            stats.add(new Stat(stats.size(), id, name, kind, clue, none, icon, targets, Boolean.TRUE.equals(raw.get("crafted")), dimension));
        }
        if (stats.isEmpty()) {
            enabled = false;
        }
    }

    public boolean enabled() {
        return enabled && plugin.settings().tasksEnabled;
    }

    public List<Stat> stats() {
        return Collections.unmodifiableList(stats);
    }

    // ------------------------------------------------------------------ the numbers

    /** A new match: everyone starts at nothing. */
    void reset() {
        values.clear();
        walked.clear();
        lastSpot.clear();
        opened.clear();
        sessions.clear();
        deposits.clear();
        suspects.clear();
        cluedColumns.clear();
        cluesGiven = 0;
        lastClue = null;
        deathTick = -1;
    }

    /** The number a player has in a column, as the tablet shows it. */
    public int value(UUID id, Stat stat) {
        int[] raw = values.get(id);
        return switch (stat.kind) {
            case DISTANCE -> (int) Math.floor(walked.getOrDefault(id, 0.0));
            case TIME -> raw == null ? 0 : raw[stat.index] / 60;
            default -> raw == null ? 0 : raw[stat.index];
        };
    }

    /** Everyone in the match and their number in this column, the highest first. */
    public List<Entry> column(Stat stat) {
        List<Entry> out = new ArrayList<>();
        for (PlayerData pd : plugin.game().participants()) {
            out.add(new Entry(pd, value(pd.id, stat)));
        }
        out.sort((a, b) -> b.value() != a.value() ? Integer.compare(b.value(), a.value()) : a.player().name.compareToIgnoreCase(b.player().name));
        return out;
    }

    /** /impostor stats: the whole table, a line for each column. */
    public void report(org.bukkit.command.CommandSender sender) {
        if (!plugin.game().isActive() || !enabled()) {
            sender.sendMessage(com.eldor.speedrunimpostor.util.Text.prefixed(enabled() ? "<gray>There is no match in progress."
                    : "<gray>Player stats are switched off (stats.enabled in tasks.yml)."));
            return;
        }
        for (Stat stat : stats) {
            List<String> numbers = new ArrayList<>();
            for (Entry entry : column(stat)) {
                numbers.add(entry.player().name + " " + entry.value());
            }
            sender.sendMessage(com.eldor.speedrunimpostor.util.Text.prefixed("<gray><stat>: <white><numbers>",
                    "stat", stat.name, "numbers", String.join(", ", numbers)));
        }
    }

    /** The counters of a living player in a match, or null for anyone else. */
    private int[] tracked(Player player) {
        if (!enabled() || !plugin.game().isActive()) {
            return null;
        }
        PlayerData pd = plugin.game().get(player);
        return pd == null || !pd.alive ? null : values.computeIfAbsent(pd.id, id -> new int[stats.size()]);
    }

    private void add(Player player, Kind kind, int amount) {
        int[] mine = tracked(player);
        if (mine == null) {
            return;
        }
        for (Stat stat : stats) {
            if (stat.kind == kind) {
                mine[stat.index] += amount;
            }
        }
    }

    /** Once a match second: time spent and ground covered. */
    void tick() {
        if (!enabled()) {
            return;
        }
        for (PlayerData pd : plugin.game().living()) {
            Player player = pd.player();
            if (player == null || player.isDead()) {
                lastSpot.remove(pd.id);
                continue;
            }
            int[] mine = values.computeIfAbsent(pd.id, id -> new int[stats.size()]);
            World.Environment where = player.getWorld().getEnvironment();
            for (Stat stat : stats) {
                if (stat.kind == Kind.TIME && stat.dimension == where) {
                    mine[stat.index]++;
                }
            }
            Location now = player.getLocation();
            Location before = lastSpot.put(pd.id, now);
            if (before != null && before.getWorld() == now.getWorld()) {
                double moved = before.distance(now);
                // Further than anyone gets in a second is a teleport: a meeting, a checkpoint, a portal.
                if (moved < 60) {
                    walked.merge(pd.id, moved, Double::sum);
                }
            }
        }
    }

    /** Marks an item on the ground as coming out of a player's pockets: picking it up collects nothing. */
    public void markHanded(Item item) {
        item.getPersistentDataContainer().set(handedKey, PersistentDataType.BYTE, (byte) 1);
    }

    private int[] held(Player player) {
        int[] out = new int[stats.size()];
        List<ItemStack> items = new ArrayList<>(java.util.Arrays.asList(player.getInventory().getContents()));
        items.add(player.getItemOnCursor());
        for (ItemStack item : items) {
            if (item == null || item.isEmpty()) {
                continue;
            }
            for (Stat stat : stats) {
                if (stat.kind == Kind.COLLECT && stat.targets.matches(item.getType())) {
                    out[stat.index] += item.getAmount();
                }
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ events

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        Item item = event.getItem();
        UUID thrower = item.getThrower();
        PlayerData from = thrower == null ? null : plugin.game().get(thrower);
        if (event.getEntity() instanceof Piglin) {
            // Gold thrown to a piglin is a trade, like gold put into its hand.
            Player giver = from == null ? null : from.player();
            if (giver != null && item.getItemStack().getType() == Material.GOLD_INGOT) {
                add(giver, Kind.BARTER, 1);
            }
            return;
        }
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        int[] mine = tracked(player);
        if (mine == null) {
            return;
        }
        int amount = item.getItemStack().getAmount() - event.getRemaining();
        boolean handed = from != null || item.getPersistentDataContainer().has(handedKey, PersistentDataType.BYTE);
        Session session = sessions.get(player.getUniqueId());
        Material type = item.getItemStack().getType();
        for (Stat stat : stats) {
            if (stat.kind != Kind.COLLECT || !stat.targets.matches(type)) {
                continue;
            }
            if (session != null) {
                // Whatever it is, it did not come out of the container that is open.
                session.picked()[stat.index] += amount;
            }
            if (!handed) {
                mine[stat.index] += amount;
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCraft(CraftItemEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        int[] mine = tracked(player);
        if (mine == null) {
            return;
        }
        ItemStack result = event.getRecipe().getResult();
        int crafts = 1;
        if (event.isShiftClick()) {
            int smallest = Integer.MAX_VALUE;
            for (ItemStack ingredient : event.getInventory().getMatrix()) {
                if (ingredient != null && !ingredient.isEmpty()) {
                    smallest = Math.min(smallest, ingredient.getAmount());
                }
            }
            crafts = smallest == Integer.MAX_VALUE ? 1 : smallest;
        }
        for (Stat stat : stats) {
            if (stat.kind == Kind.COLLECT && stat.crafted && stat.targets.matches(result.getType())) {
                mine[stat.index] += result.getAmount() * crafts;
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onKill(EntityDeathEvent event) {
        Player killer = event.getEntity().getKiller();
        int[] mine = killer == null || event.getEntity() instanceof Player ? null : tracked(killer);
        if (mine == null) {
            return;
        }
        for (Stat stat : stats) {
            if (stat.kind == Kind.KILL && stat.targets.matches(event.getEntity())) {
                mine[stat.index]++;
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        if (tracked(player) == null) {
            return;
        }
        add(player, Kind.DEATHS, 1);
        if (!event.getKeepInventory()) {
            // What falls out of them is theirs: whoever picks it up has collected nothing.
            deathTick = Bukkit.getCurrentTick();
            deathSpot = player.getLocation();
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onItemSpawn(ItemSpawnEvent event) {
        if (deathTick == Bukkit.getCurrentTick() && deathSpot != null && deathSpot.getWorld() == event.getLocation().getWorld()
                && deathSpot.distanceSquared(event.getLocation()) < 16) {
            markHanded(event.getEntity());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTrade(PlayerTradeEvent event) {
        if (event.getVillager() instanceof Villager || event.getVillager() instanceof org.bukkit.entity.WanderingTrader) {
            add(event.getPlayer(), Kind.TRADE, 1);
        }
    }

    /** Gold put into a piglin's hand. Counted a tick later, when the ingot is really gone. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onGiveGold(PlayerInteractEntityEvent event) {
        Player player = event.getPlayer();
        if (!(event.getRightClicked() instanceof Piglin) || tracked(player) == null
                || player.getInventory().getItem(event.getHand()).getType() != Material.GOLD_INGOT) {
            return;
        }
        int before = gold(player);
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline() && gold(player) < before) {
                add(player, Kind.BARTER, 1);
            }
        });
    }

    private static int gold(Player player) {
        int count = 0;
        for (ItemStack item : player.getInventory().getContents()) {
            if (item != null && item.getType() == Material.GOLD_INGOT) {
                count += item.getAmount();
            }
        }
        return count;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent event) {
        if (!(event.getPlayer() instanceof Player player) || tracked(player) == null) {
            return;
        }
        Inventory inventory = event.getInventory();
        InventoryHolder holder = inventory.getHolder(false);
        boolean entity = holder instanceof Entity && !(holder instanceof Player);
        if (!(holder instanceof Container) && !(holder instanceof DoubleChest) && !entity) {
            return;
        }
        Location at = inventory.getLocation();
        String key = entity ? "e:" + ((Entity) holder).getUniqueId()
                : at == null || at.getWorld() == null ? "?"
                : at.getWorld().getName() + ":" + at.getBlockX() + "," + at.getBlockY() + "," + at.getBlockZ();
        sessions.put(player.getUniqueId(), new Session(key, held(player), new int[stats.size()]));
        boolean chest = holder instanceof Chest || holder instanceof DoubleChest || holder instanceof Barrel || holder instanceof ShulkerBox
                || holder instanceof StorageMinecart || holder instanceof org.bukkit.entity.ChestBoat;
        if (chest && opened.computeIfAbsent(player.getUniqueId(), id -> new HashSet<>()).add(key)) {
            add(player, Kind.CHESTS, 1);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onClose(InventoryCloseEvent event) {
        Session session = sessions.remove(event.getPlayer().getUniqueId());
        if (session == null || !(event.getPlayer() instanceof Player player)) {
            return;
        }
        int[] mine = tracked(player);
        if (mine == null) {
            return;
        }
        int[] now = held(player);
        int[] stored = deposits.computeIfAbsent(session.key(), key -> new int[stats.size()]);
        for (Stat stat : stats) {
            if (stat.kind != Kind.COLLECT) {
                continue;
            }
            int change = now[stat.index] - session.before()[stat.index] - session.picked()[stat.index];
            if (change < 0) {
                stored[stat.index] -= change;
            } else if (change > 0) {
                // What players put in comes out first, and collects nothing.
                int back = Math.min(change, stored[stat.index]);
                stored[stat.index] -= back;
                mine[stat.index] += change - back;
            }
        }
    }

    // ------------------------------------------------------------------ clues

    /**
     * Something true about a living impostor's numbers that at least a few living players fit:
     * "The impostor has grabbed 2 or more beds." Each clue leaves fewer players who fit all of
     * them, a step at a time over the {@code planned} clues of a match and never below
     * suspects-left, so the clues give the crew a short list and not a name.
     */
    Clue clue(int planned) {
        List<PlayerData> impostors = plugin.game().livingImpostors();
        // Everyone the crew takes to be alive: leaving out a player whose body nobody has found would give the kill away.
        List<PlayerData> living = new ArrayList<>();
        for (PlayerData pd : plugin.game().participants()) {
            if (pd.alive || !pd.deathPublic) {
                living.add(pd);
            }
        }
        if (!enabled() || impostors.isEmpty()) {
            return new Clue("The impostor's numbers could not be read right now.", null);
        }
        if (living.size() <= suspectsLeft) {
            return new Clue("Too few players are left for the numbers to tell them apart.", null);
        }
        PlayerData subject = impostors.get(ThreadLocalRandom.current().nextInt(impostors.size()));
        Set<UUID> alive = new HashSet<>();
        living.forEach(pd -> alive.add(pd.id));
        Set<UUID> still = new HashSet<>(suspects.getOrDefault(subject.id, alive));
        still.retainAll(alive);
        if (still.isEmpty()) {
            still.addAll(alive);
        }
        cluesGiven++;
        int clues = Math.max(planned, cluesGiven);
        int n = alive.size();
        // From everyone down to suspects-left, in even steps over the clues of the match.
        int room = Math.max(suspectsLeft, n - ((n - suspectsLeft) * cluesGiven + clues - 1) / clues);
        int atLeast = Math.min(room, still.size());

        Map<Stat, List<Candidate>> narrowing = new LinkedHashMap<>();
        Map<Stat, List<Candidate>> others = new LinkedHashMap<>();
        for (Stat stat : stats) {
            int own = value(subject.id, stat);
            TreeSet<Integer> numbers = new TreeSet<>();
            living.forEach(pd -> numbers.add(value(pd.id, stat)));
            for (int number : numbers) {
                for (boolean more : new boolean[] {true, false}) {
                    if (more ? (number <= 0 || number > own) : number < own) {
                        continue;
                    }
                    Set<UUID> fits = new HashSet<>();
                    for (PlayerData pd : living) {
                        int theirs = value(pd.id, stat);
                        if (more ? theirs >= number : theirs <= number) {
                            fits.add(pd.id);
                        }
                    }
                    Set<UUID> left = new HashSet<>(still);
                    left.retainAll(fits);
                    // Said of everyone, it says nothing.
                    if (fits.size() == n || left.size() < atLeast) {
                        continue;
                    }
                    (left.size() < still.size() ? narrowing : others).computeIfAbsent(stat, key -> new ArrayList<>())
                            .add(new Candidate(stat, more, number, fits, left));
                }
            }
        }
        Map<Stat, List<Candidate>> from = !narrowing.isEmpty() ? narrowing : others;
        if (from.isEmpty()) {
            return new Clue("No number sets the impostor apart from the others right now.", null);
        }
        // A column no clue has been about yet, while there is one; failing that, not the same one twice running.
        List<Stat> columns = new ArrayList<>(from.keySet());
        List<Stat> unused = new ArrayList<>(columns);
        unused.removeIf(stat -> cluedColumns.contains(stat.id));
        if (!unused.isEmpty()) {
            columns = unused;
        } else if (columns.size() > 1) {
            columns.removeIf(stat -> stat.id.equals(lastClue));
        }
        Stat stat = columns.get(ThreadLocalRandom.current().nextInt(columns.size()));
        List<Candidate> choices = from.get(stat);
        // Any of them, not the tightest: with the tightest, the impostor would always be the player right on the number.
        Candidate said = choices.get(ThreadLocalRandom.current().nextInt(choices.size()));
        suspects.put(subject.id, said.left());
        lastClue = stat.id;
        cluedColumns.add(stat.id);

        String wording = !said.atLeast() && said.number() == 0
                ? (stat.clueNone != null ? stat.clueNone : stat.clue.replace("{n}", "no"))
                : stat.clue.replace("{n}", said.number() + (said.atLeast() ? " or more" : " or fewer"));
        String who = plugin.game().impostors().size() > 1 ? "One of the impostors" : "The impostor";
        List<String> then = new ArrayList<>();
        for (Entry entry : column(stat)) {
            if (alive.contains(entry.player().id)) {
                then.add(entry.player().name + " " + entry.value());
            }
        }
        return new Clue(who + " has " + wording + ".", stat.name + " then: " + String.join(", ", then) + ".");
    }
}
