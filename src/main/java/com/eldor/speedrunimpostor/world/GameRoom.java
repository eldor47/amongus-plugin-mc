package com.eldor.speedrunimpostor.world;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.game.GameManager;
import com.eldor.speedrunimpostor.game.PlayerData;
import com.eldor.speedrunimpostor.hooks.WorldEditHook;
import com.eldor.speedrunimpostor.hooks.WorldGuardHook;
import com.eldor.speedrunimpostor.util.Teleports;
import com.eldor.speedrunimpostor.util.Text;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.persistence.PersistentDataType;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The game room (lobby.game-room): a part of the lobby that says who plays. Whoever stands in it
 * when a match starts is in the match, and everyone else stays in the lobby and is left alone:
 * no match chat, no titles, no sounds, their hats and their courses as ever.
 *
 * <p>The room is a WorldGuard region or a box (a WorldEdit selection, or two corners). The
 * players in it start the match themselves, with a button and a countdown, and a line of text
 * that floats in the lobby says how many are in it and what is going on. When the match is
 * over everyone is brought back to the lobby without an admin.
 *
 * <p>While the match is on, a copy of each of its players stands where that player stood in the
 * room, so the lobby sees who is away playing. A click on a copy takes a player of the lobby
 * into the match as a spectator, beside the one they clicked, and /lobby brings them back.
 */
public final class GameRoom implements Listener {

    private static final String PATH = "lobby.game-room.";

    private final SpeedrunImpostorPlugin plugin;
    /** On the floating text, so that one left behind is known for what it is. */
    private final NamespacedKey displayKey;

    private boolean enabled;
    private String worldName = "";
    private String region = "";
    /** The box, as min x, y, z and max x, y, z; null when there is none. */
    private int[] box;
    private int[] button;
    private double[] displayAt;
    private int countdownSeconds;
    private String message;
    private int returnSeconds;
    private boolean hideFromMeetings;
    private boolean standIns;
    private boolean spectate;
    /** The block that opens the screen of presets. */
    private int[] lectern;
    private boolean presetsByPlayers;
    private String presetId = "";
    private final Map<String, Preset> presets = new LinkedHashMap<>();

    /**
     * A kind of match (lobby.game-room.presets): its name, a line about it, and the settings of
     * config.yml it changes while the match is on. changes says the main ones in words, for the
     * screen.
     */
    public record Preset(String id, String name, String about, Material icon, Map<String, Object> settings, List<String> changes) {
    }
    /** Where the copies sit, each as x, y, z and the way it faces: the cushions of the lobby. */
    private List<double[]> seats = new ArrayList<>();
    private double seatOffset;

    /** Seconds until the match is started, or -1 when no countdown is on. */
    private int count = -1;
    private UUID starter;
    private TextDisplay display;
    private String shown = "";
    /** Who has whom hidden while a meeting is on: a player of the match, and the players of the lobby. */
    private final Map<UUID, Set<UUID>> hidden = new HashMap<>();
    /** Who stood in the room a second ago, to say a word when they step out. */
    private Set<UUID> before = new HashSet<>();
    private boolean warnedRegion;
    /** Where each player of the match stood in the room when it took them. Kept for the match that follows a vote for a new seed. */
    private Map<UUID, Location> stood = new HashMap<>();
    /** The copies that stand in the room while the match is on: the entity, and whose copy it is. */
    private final Map<UUID, UUID> copies = new HashMap<>();
    /** Where in the lobby somebody stood who went to watch the match. */
    private final Map<UUID, Location> watchers = new HashMap<>();

    public GameRoom(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
        this.displayKey = new NamespacedKey(plugin, "game_room_display");
        load();
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
    }

    // ------------------------------------------------------------------ settings

    public void load() {
        FileConfiguration c = plugin.getConfig();
        enabled = c.getBoolean(PATH + "enabled", false);
        worldName = c.getString(PATH + "world", "");
        region = c.getString(PATH + "region", "").trim();
        List<Integer> from = c.getIntegerList(PATH + "from");
        List<Integer> to = c.getIntegerList(PATH + "to");
        box = from.size() == 3 && to.size() == 3 ? new int[] {
                Math.min(from.get(0), to.get(0)), Math.min(from.get(1), to.get(1)), Math.min(from.get(2), to.get(2)),
                Math.max(from.get(0), to.get(0)), Math.max(from.get(1), to.get(1)), Math.max(from.get(2), to.get(2))} : null;
        List<Integer> at = c.getIntegerList(PATH + "button");
        button = at.size() == 3 ? new int[] {at.get(0), at.get(1), at.get(2)} : null;
        List<Double> text = c.getDoubleList(PATH + "display");
        displayAt = text.size() == 3 ? new double[] {text.get(0), text.get(1), text.get(2)} : null;
        countdownSeconds = Math.max(3, c.getInt(PATH + "countdown-seconds", 15));
        message = c.getString(PATH + "message", "<yellow><player></yellow> <gray>is starting a match in <white><seconds></white> seconds. "
                + "<white>Step into the game room to play.");
        returnSeconds = Math.max(0, c.getInt(PATH + "return-seconds", 30));
        hideFromMeetings = c.getBoolean(PATH + "hide-from-meetings", true);
        standIns = c.getBoolean(PATH + "stand-ins", true);
        spectate = c.getBoolean(PATH + "spectate", true);
        List<Integer> desk = c.getIntegerList(PATH + "lectern");
        lectern = desk.size() == 3 ? new int[] {desk.get(0), desk.get(1), desk.get(2)} : null;
        presetsByPlayers = c.getBoolean(PATH + "presets-by-players", true);
        presetId = c.getString(PATH + "preset", "");
        loadPresets(c);
        seats = new ArrayList<>();
        List<?> listed = c.getList(PATH + "seats");
        for (Object entry : listed == null ? List.of() : listed) {
            if (entry instanceof List<?> numbers && numbers.size() >= 3 && numbers.stream().allMatch(Number.class::isInstance)) {
                double[] seat = new double[4];
                for (int i = 0; i < 4 && i < numbers.size(); i++) {
                    seat[i] = ((Number) numbers.get(i)).doubleValue();
                }
                seats.add(seat);
            }
        }
        seatOffset = c.getDouble(PATH + "seat-offset", 0.0);
        warnedRegion = false;
        // It may stand somewhere else now, or nowhere.
        removeDisplay();
    }

    /** The presets of the server's config.yml, or, where it has none, the ones the plugin ships. */
    private void loadPresets(FileConfiguration c) {
        presets.clear();
        ConfigurationSection all = c.isSet(PATH + "presets") ? c.getConfigurationSection(PATH + "presets")
                : c.getDefaults() == null ? null : c.getDefaults().getConfigurationSection(PATH + "presets");
        if (all == null) {
            return;
        }
        for (String id : all.getKeys(false)) {
            ConfigurationSection one = all.getConfigurationSection(id);
            if (one == null) {
                continue;
            }
            Map<String, Object> settings = new LinkedHashMap<>();
            ConfigurationSection changed = one.getConfigurationSection("settings");
            if (changed != null) {
                for (Map.Entry<String, Object> entry : changed.getValues(true).entrySet()) {
                    if (entry.getValue() instanceof ConfigurationSection) {
                        continue;
                    }
                    String path = entry.getKey();
                    if (path.startsWith("lobby.") || (c.getDefaults() != null && !c.getDefaults().contains(path))) {
                        plugin.getLogger().warning("Game room: the preset '" + id + "' sets " + path + ", which is "
                                + (path.startsWith("lobby.") ? "part of the lobby and not of a match" : "not a setting of config.yml") + ". It is left out.");
                        continue;
                    }
                    settings.put(path, entry.getValue());
                }
            }
            Material icon = Material.matchMaterial(one.getString("icon", "PAPER"));
            presets.put(id.toLowerCase(Locale.ROOT), new Preset(id.toLowerCase(Locale.ROOT), one.getString("name", Text.pretty(id)), one.getString("about", ""),
                    icon != null && icon.isItem() ? icon : Material.PAPER, settings, inWords(settings)));
        }
    }

    /** The settings a player would ask about, each as a line for the screen. */
    private static List<String> inWords(Map<String, Object> settings) {
        List<String> lines = new ArrayList<>();
        Object value = settings.get("roles.enabled");
        if (value != null) {
            lines.add("<dark_gray>- <gray>Special roles: <white>" + (Boolean.TRUE.equals(value) ? "on" : "off"));
        }
        value = settings.get("roles.crew-roles-per-match");
        if (value != null) {
            lines.add("<dark_gray>- <gray>Crew roles in a match: <white>" + value);
        }
        value = settings.get("match.impostors-by-players");
        if (value != null) {
            List<String> steps = new ArrayList<>();
            com.eldor.speedrunimpostor.Settings.steps(String.valueOf(value)).forEach((players, count) -> steps.add(count + " from " + players + " players"));
            lines.add("<dark_gray>- <gray>Impostors: <white>" + (steps.isEmpty() ? "as the server has it" : String.join(", ", steps)));
        }
        value = settings.get("kill.cooldown-seconds");
        if (value != null) {
            lines.add("<dark_gray>- <gray>Between two kills: <white>" + value + " s");
        }
        value = settings.get("sabotage.cooldown-seconds");
        if (value != null) {
            lines.add("<dark_gray>- <gray>Between two sabotages: <white>" + value + " s");
        }
        value = settings.get("match.duration-seconds");
        if (value instanceof Number seconds) {
            lines.add("<dark_gray>- <gray>The match lasts: <white>" + seconds.intValue() / 60 + " min");
        }
        return lines;
    }

    public List<Preset> presets() {
        return new ArrayList<>(presets.values());
    }

    /** The preset the next match is played with: the one chosen, or the first when that one is gone. Null with no presets. */
    public Preset preset() {
        Preset chosen = presets.get(presetId == null ? "" : presetId.toLowerCase(Locale.ROOT));
        return chosen != null ? chosen : presets.isEmpty() ? null : presets.values().iterator().next();
    }

    /**
     * Called as a match is started: what the chosen preset changes is laid over the settings,
     * and the settings are read again. It comes off when the match is over (see {@link #tick}).
     */
    public void applyPreset() {
        Preset chosen = inUse() ? preset() : null;
        Map<String, Object> wanted = chosen == null ? Map.of() : chosen.settings();
        if (!wanted.equals(plugin.overlay())) {
            plugin.overlay(wanted);
            plugin.reload();
        }
    }

    /** What everyone in a match is told about its kind as it starts, or null where there is nothing to choose. */
    public String modeLine() {
        Preset chosen = inUse() && presets.size() > 1 ? preset() : null;
        return chosen == null ? null : "<gray>This match is <white>" + chosen.name() + "</white>" + (chosen.about().isBlank() ? "." : ": " + chosen.about());
    }

    /** Why this player cannot change the next match right now, or null when they can. */
    public String presetLock(Player player) {
        GameManager game = plugin.game();
        boolean admin = player.hasPermission("speedrunimpostor.admin");
        if (game.isActive() || game.starting() || plugin.worlds().preparing()) {
            return "It can be changed when the match is over.";
        }
        if (count >= 0) {
            return "The match is about to start.";
        }
        if (!presetsByPlayers && !admin) {
            return "Only an admin chooses this.";
        }
        if (!admin && !contains(player)) {
            return "Step into the game room to change it.";
        }
        return null;
    }

    /** The lectern: this player chooses what the next match is. */
    public void choose(Player player, String id) {
        String lock = presetLock(player);
        Preset wanted = presets.get(id.toLowerCase(Locale.ROOT));
        if (lock != null || wanted == null) {
            player.sendMessage(Text.prefixed("<gray>" + (lock != null ? lock : "There is no such preset.")));
            return;
        }
        save("preset", wanted.id());
        load();
        tell(player, "<yellow>" + player.getName() + "</yellow> <gray>set the next match to <white>" + wanted.name() + "</white>"
                + (wanted.about().isBlank() ? "." : ": " + wanted.about()));
    }

    /** Whether the Jester is switched on in config.yml (roles.jester.enabled). */
    public boolean jesterOn() {
        return plugin.getConfig().getBoolean("roles.jester.enabled", true);
    }

    /** Why the Jester's switch does nothing with the preset that is chosen, or null when it does. */
    public String jesterFixed() {
        Preset chosen = preset();
        Object roles = chosen == null ? null : chosen.settings().get("roles.enabled");
        if (Boolean.FALSE.equals(roles) || (roles == null && !plugin.getConfig().getBoolean("roles.enabled", true))) {
            return "This kind of match has no special roles.";
        }
        if (chosen != null && chosen.settings().containsKey("roles.jester.enabled")) {
            return "This kind of match decides it: " + (Boolean.TRUE.equals(chosen.settings().get("roles.jester.enabled")) ? "on." : "off.");
        }
        return null;
    }

    /** The lectern: the Jester on or off, for every match from the next one on. */
    public void toggleJester(Player player) {
        String lock = presetLock(player);
        if (lock != null) {
            player.sendMessage(Text.prefixed("<gray>" + lock));
            return;
        }
        boolean on = !jesterOn();
        plugin.roles().toggle(Bukkit.getConsoleSender(), "jester", on);
        tell(player, "<yellow>" + player.getName() + "</yellow> <gray>switched the <light_purple>Jester</light_purple> <white>" + (on ? "on" : "off") + "</white>.");
    }

    /** To everyone in the room, and to this player wherever they stand. */
    private void tell(Player player, String line) {
        Component told = Text.prefixed(line);
        List<Player> in = players();
        if (!in.contains(player)) {
            in.add(player);
        }
        for (Player each : in) {
            each.sendMessage(told);
        }
    }

    private void save(String key, Object value) {
        // What is on disk first, so that a change made in the settings menu is not written over.
        plugin.reloadConfig();
        plugin.getConfig().set(PATH + key, value);
        plugin.saveConfig();
    }

    private World world() {
        World named = worldName == null || worldName.isBlank() ? null : Bukkit.getWorld(worldName);
        return named != null ? named : plugin.worlds().lobby();
    }

    private static boolean worldGuard() {
        return Bukkit.getPluginManager().isPluginEnabled("WorldGuard");
    }

    private static boolean worldEdit() {
        return Bukkit.getPluginManager().isPluginEnabled("WorldEdit") || Bukkit.getPluginManager().isPluginEnabled("FastAsyncWorldEdit");
    }

    /** True when the room is switched on and there is a room: from then on it says who plays. */
    public boolean inUse() {
        return enabled && (region.isEmpty() ? box != null : worldGuard());
    }

    public int returnSeconds() {
        return returnSeconds;
    }

    // ------------------------------------------------------------------ who is in it

    /** True for a player who stands in the room. */
    public boolean contains(Player player) {
        if (!inUse()) {
            return false;
        }
        World world = world();
        if (world == null || player.getWorld() != world) {
            return false;
        }
        Location at = player.getLocation();
        if (!region.isEmpty()) {
            Boolean in = WorldGuardHook.inside(world, region, at.getBlockX(), at.getBlockY(), at.getBlockZ());
            if (in == null && !warnedRegion) {
                warnedRegion = true;
                plugin.getLogger().warning("Game room: WorldGuard has no region called '" + region + "' in " + world.getName()
                        + ". Nobody is in the room until there is one (/impostor gameroom region <name>).");
            }
            return in != null && in;
        }
        return at.getBlockX() >= box[0] && at.getBlockX() <= box[3] && at.getBlockY() >= box[1] && at.getBlockY() <= box[4]
                && at.getBlockZ() >= box[2] && at.getBlockZ() <= box[5];
    }

    /** Everyone who would play if the match started now: in the room, and not only watching. */
    public List<Player> players() {
        List<Player> in = new ArrayList<>();
        if (!inUse()) {
            return in;
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.getGameMode() != GameMode.SPECTATOR && !player.isDead() && contains(player)) {
                in.add(player);
            }
        }
        return in;
    }

    private int needed() {
        return plugin.settings().minPlayers;
    }

    // ------------------------------------------------------------------ the button and the countdown

    @EventHandler(priority = EventPriority.LOWEST)
    public void onUse(PlayerInteractEvent event) {
        Block block = event.getClickedBlock();
        if (!inUse() || block == null || event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND || block.getWorld() != world()) {
            return;
        }
        boolean starts = is(block, button);
        if (!starts && !is(block, lectern)) {
            return;
        }
        // Nothing else comes of the click: a lectern is not opened, and a plugin that guards the
        // lobby (WorldGuard) does not tell the player they may not use the block.
        event.setCancelled(true);
        if (starts) {
            event.getPlayer().playSound(block.getLocation().add(0.5, 0.5, 0.5), Sound.BLOCK_STONE_BUTTON_CLICK_ON, 0.6f, 1.0f);
            press(event.getPlayer());
        } else {
            com.eldor.speedrunimpostor.gui.PresetMenu.open(plugin, event.getPlayer());
        }
    }

    private static boolean is(Block block, int[] at) {
        return at != null && block.getX() == at[0] && block.getY() == at[1] && block.getZ() == at[2];
    }

    /** What the button does: starts the countdown, or says why not. Pressed again by whoever started it, it calls the start off. */
    public void press(Player player) {
        GameManager game = plugin.game();
        if (game.isActive()) {
            player.sendMessage(Text.prefixed("<gray>A match is on. The next one can be started when it is over."));
            return;
        }
        if (game.starting() || plugin.worlds().preparing()) {
            player.sendMessage(Text.prefixed("<gray>The world for the match is being made."));
            return;
        }
        if (plugin.worlds().hasWorlds()) {
            int left = game.returnLeft();
            player.sendMessage(Text.prefixed(left > 0 ? "<gray>The last match is being cleared away. Try again in <white>" + left + "</white> seconds."
                    : "<gray>The last match has not been cleared away yet: an admin has to run <white>/impostor reset</white>."));
            return;
        }
        if (count >= 0) {
            if (player.getUniqueId().equals(starter) || player.hasPermission("speedrunimpostor.admin")) {
                callOff("<yellow>" + player.getName() + "</yellow> <gray>called the start off.");
            } else {
                player.sendMessage(Text.prefixed("<gray>The match starts in <white>" + count + "</white> seconds."));
            }
            return;
        }
        if (player.getGameMode() == GameMode.SPECTATOR || !contains(player)) {
            player.sendMessage(Text.prefixed("<gray>Step into the game room first: whoever is in it plays."));
            return;
        }
        List<Player> in = players();
        if (in.size() < needed()) {
            player.sendMessage(Text.prefixed("<gray>A match needs <white>" + needed() + "</white> players in the game room. There " + (in.size() == 1 ? "is" : "are")
                    + " <white>" + in.size() + "</white>."));
            return;
        }
        count = countdownSeconds;
        starter = player.getUniqueId();
        if (message != null && !message.isBlank()) {
            Component line = Text.prefixed(message, "player", player.getName(), "seconds", String.valueOf(count),
                    "count", String.valueOf(in.size()), "needed", String.valueOf(needed()), "mode", preset() == null ? "" : preset().name());
            for (Player online : Bukkit.getOnlinePlayers()) {
                online.sendMessage(line);
            }
        }
        cue(in);
    }

    private void callOff(String why) {
        count = -1;
        starter = null;
        Component line = Text.prefixed(why);
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (online.getWorld() == world()) {
                online.sendMessage(line);
            }
        }
    }

    /** The number on the screen of everyone in the room, at the start and for the last seconds. */
    private void cue(List<Player> in) {
        if (count != countdownSeconds && count != 10 && count > 5) {
            return;
        }
        Title title = Title.title(Text.mm("<yellow>" + count), Text.mm("<gray>The match is about to start"),
                Title.Times.times(Duration.ZERO, Duration.ofMillis(1100), Duration.ofMillis(200)));
        for (Player player : in) {
            player.showTitle(title);
            player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 0.8f, count <= 3 ? 1.4f : 1.0f);
        }
    }

    // ------------------------------------------------------------------ the copies of those who play

    /**
     * Called as a match takes its players, before they are moved: a copy of each stays where
     * they stand in the room, with their skin, their name and what they wear. The match that
     * follows a vote for a new seed has its players in the match world already, and their
     * copies stand where they stood before.
     */
    public void matchStarting(List<Player> players) {
        removeCopies();
        Map<UUID, Location> now = new HashMap<>();
        if (inUse()) {
            World world = world();
            Component line = Text.mm(spectate ? "<gray>In the match. <aqua>Click to watch" : "<gray>In the match");
            int seat = 0;
            for (Player player : players) {
                Location at = contains(player) ? player.getLocation() : stood.get(player.getUniqueId());
                if (at != null && at.getWorld() != null) {
                    at = at.clone();
                    at.setPitch(0f);
                    now.put(player.getUniqueId(), at);
                }
                if (!standIns) {
                    continue;
                }
                Mannequin copy = null;
                if (seat < seats.size() && world != null) {
                    // On a cushion: a rider sits, so the copy rides something nobody sees.
                    double[] on = seats.get(seat++);
                    Location chair = new Location(world, on[0], on[1] + seatOffset, on[2], (float) on[3], 0f);
                    copy = plugin.bodies().spawnDecoy(player, chair, line);
                    ItemDisplay under = world.spawn(chair, ItemDisplay.class, entity -> {
                        entity.setPersistent(true);
                        plugin.tag(entity);
                    });
                    under.addPassenger(copy);
                } else if (at != null && at.getWorld() != null) {
                    // More players than cushions, or no cushions: where they stood.
                    copy = plugin.bodies().spawnDecoy(player, at, line);
                }
                if (copy != null) {
                    copies.put(copy.getUniqueId(), player.getUniqueId());
                }
            }
        }
        stood = now;
    }

    private void removeCopies() {
        for (UUID id : copies.keySet()) {
            Entity copy = Bukkit.getEntity(id);
            if (copy != null) {
                Entity under = copy.getVehicle();
                copy.remove();
                if (under != null) {
                    under.remove();
                }
            }
            // One in a chunk that is not loaded goes when it loads: it belongs to a match that is over.
        }
        copies.clear();
    }

    /** The players of the match have no use for their own copies: a meeting may bring them into the room. */
    private void hideCopies() {
        if (copies.isEmpty()) {
            return;
        }
        for (PlayerData pd : plugin.game().participants()) {
            Player player = pd.player();
            if (player == null) {
                continue;
            }
            for (UUID id : copies.keySet()) {
                Entity copy = Bukkit.getEntity(id);
                if (copy != null && player.canSee(copy)) {
                    player.hideEntity(plugin, copy);
                }
            }
        }
    }

    /** First of all listeners, and cancelled: a plugin that guards the lobby then has nothing to refuse. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onClickCopy(PlayerInteractEntityEvent event) {
        UUID whose = copies.get(event.getRightClicked().getUniqueId());
        if (whose != null) {
            event.setCancelled(true);
            if (event.getHand() == EquipmentSlot.HAND) {
                watch(event.getPlayer(), whose);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onHitCopy(PrePlayerAttackEntityEvent event) {
        UUID whose = copies.get(event.getAttacked().getUniqueId());
        if (whose != null) {
            event.setCancelled(true);
            watch(event.getPlayer(), whose);
        }
    }

    /**
     * A player of the lobby goes to watch the match: a spectator of it from now on, beside the
     * player whose copy they clicked. They hear the match as a ghost does and cannot talk to
     * the living; /lobby takes them back to where they stood.
     */
    public void watch(Player player, UUID target) {
        GameManager game = plugin.game();
        if (!spectate || !inUse() || !game.isActive() || game.get(player) != null
                || plugin.ghosts().isFlagged(player) || player.getGameMode() == GameMode.SPECTATOR) {
            return;
        }
        PlayerData pd = game.get(target);
        Player to = pd != null && pd.alive ? pd.player() : null;
        boolean other = to == null;
        if (other) {
            List<Player> living = game.onlineLiving();
            if (living.isEmpty()) {
                player.sendMessage(Text.prefixed("<gray>There is nobody to watch right now."));
                return;
            }
            to = living.get(0);
        }
        watchers.put(player.getUniqueId(), player.getLocation());
        plugin.lobbyRules().rememberMode(player);
        player.closeInventory();
        player.leaveVehicle();
        plugin.ghosts().makeObserver(player);
        Teleports.go(plugin, player, to.getLocation());
        plugin.hud().attach(player);
        plugin.meetings().showBar(player);
        plugin.meetings().bringSpectator(player);
        player.sendMessage(Text.prefixed((other ? "<gray><name> is not playing any more. " : "") + "<gray>You are watching <white><with></white>. "
                + "<white>/lobby</white> takes you back.", "name", pd != null ? pd.name : "That player", "with", plugin.disguises().realName(to)));
    }

    /** /lobby: back to the lobby for somebody who watches a match, or who is still in one that is over. */
    public void leave(Player player) {
        GameManager game = plugin.game();
        if (game.isActive() && game.get(player) != null) {
            player.sendMessage(Text.prefixed("<gray>You are part of this match: you stay until it is over."));
            return;
        }
        if (!plugin.ghosts().isFlagged(player)) {
            player.sendMessage(Text.prefixed("<gray>You are not watching a match."));
            return;
        }
        Location back = watchers.remove(player.getUniqueId());
        plugin.hud().forget(player);
        player.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
        plugin.meetings().hideBar(player);
        plugin.ghosts().restore(player);
        if (back != null && back.getWorld() != null && Bukkit.getWorld(back.getWorld().getUID()) != null) {
            Teleports.go(plugin, player, back);
        }
        player.sendMessage(Text.prefixed("<green>You are back in the lobby."));
    }

    // ------------------------------------------------------------------ every second

    private void tick() {
        if (!plugin.overlay().isEmpty() && !plugin.game().isActive() && !plugin.game().starting() && !plugin.worlds().preparing()) {
            // The match is over, or never came to be: the settings are config.yml's again.
            plugin.overlay(Map.of());
            plugin.reload();
        }
        if (!inUse()) {
            count = -1;
            removeDisplay();
            removeCopies();
            unhide();
            before.clear();
            return;
        }
        if (plugin.game().isActive()) {
            hideCopies();
        } else {
            removeCopies();
            watchers.clear();
        }
        GameManager game = plugin.game();
        List<Player> in = players();
        boolean busy = game.isActive() || game.starting() || plugin.worlds().preparing();
        if (count >= 0) {
            if (busy) {
                // An admin started it in the meantime.
                count = -1;
            } else if (in.size() < needed()) {
                callOff("<gray>The start is called off: a match needs <white>" + needed() + "</white> players in the game room.");
            } else if (--count <= 0) {
                count = -1;
                Player by = starter == null ? null : Bukkit.getPlayer(starter);
                starter = null;
                game.start(by != null ? by : Bukkit.getConsoleSender(), false);
            } else {
                cue(in);
            }
        }
        String state = state(in.size());
        show(game.isActive() && spectate && !copies.isEmpty() ? state + "\n<aqua>Click a player to watch" : state);
        Set<UUID> now = new HashSet<>();
        Component bar = Text.mm(state.replace("\n", " <dark_gray>|</dark_gray> "));
        for (Player player : in) {
            now.add(player.getUniqueId());
            if (!game.isActive() || game.get(player) == null) {
                player.sendActionBar(bar);
            }
        }
        for (UUID id : before) {
            Player gone = now.contains(id) ? null : Bukkit.getPlayer(id);
            if (gone != null && (!game.isActive() || game.get(gone) == null)) {
                gone.sendActionBar(Text.mm("<gray>You left the game room: you are not in the next match."));
            }
        }
        before = now;
        meetings();
    }

    /** What the floating text and the line over the hotbar say: a heading, and what is going on. */
    private String state(int in) {
        GameManager game = plugin.game();
        String players = "<white>" + in + "</white> <gray>" + (in == 1 ? "player" : "players") + " inside";
        if (game.isActive()) {
            return "<red><bold>MATCH IN PROGRESS</bold>\n<gray>" + Text.time(game.elapsed()) + " played, <white>" + game.participants().size()
                    + "</white> players\n<dark_gray>Next match: " + players;
        }
        if (game.starting() || plugin.worlds().preparing()) {
            return "<yellow><bold>GAME ROOM</bold>\n<yellow>The world is being made...";
        }
        if (plugin.worlds().hasWorlds()) {
            int left = game.returnLeft();
            return "<gold><bold>GAME ROOM</bold>\n<gray>The match is over" + (left > 0 ? ": everyone is back in <white>" + left + "</white> s" : "");
        }
        // What kind of match it will be, where there is a choice.
        String mode = presets.size() > 1 && preset() != null ? "\n<gray>Next match: <white>" + preset().name() + "</white>" : "";
        if (count >= 0) {
            return "<green><bold>GAME ROOM</bold>\n<yellow>Starting in <white>" + count + "</white>\n" + players + mode;
        }
        String how = in < needed() ? "<gray>A match needs <white>" + needed() + "</white>"
                : button != null ? "<green>Press the button to start" : "<green>Ready: an admin starts it";
        return "<gold><bold>GAME ROOM</bold>\n" + players + "\n" + how + mode;
    }

    // ------------------------------------------------------------------ the floating text

    private void show(String state) {
        World world = world();
        if (displayAt == null || world == null) {
            removeDisplay();
            return;
        }
        if (display != null && !display.isValid()) {
            display = null;
            shown = "";
        }
        if (display == null) {
            if (!world.isChunkLoaded((int) Math.floor(displayAt[0]) >> 4, (int) Math.floor(displayAt[2]) >> 4)) {
                return;
            }
            display = world.spawn(new Location(world, displayAt[0], displayAt[1], displayAt[2]), TextDisplay.class, text -> {
                text.setPersistent(false);
                text.getPersistentDataContainer().set(displayKey, PersistentDataType.BYTE, (byte) 1);
                text.setBillboard(Display.Billboard.CENTER);
                text.setAlignment(TextDisplay.TextAlignment.CENTER);
                text.setShadowed(true);
                text.setSeeThrough(false);
                text.setLineWidth(240);
                text.setViewRange(1.5f);
            });
        }
        if (!state.equals(shown)) {
            shown = state;
            display.text(Text.mm(state.replace("\n", "<newline>")));
        }
    }

    private void removeDisplay() {
        if (display != null) {
            display.remove();
            display = null;
        }
        shown = "";
    }

    /** Called when the plugin is switched off: the floating text goes with it. */
    public void disable() {
        removeDisplay();
        removeCopies();
        unhide();
    }

    // ------------------------------------------------------------------ meetings

    /**
     * A meeting may be held in the lobby's own meeting room, where the players of the lobby
     * walk about. For as long as it lasts the living of the match do not see them, so nobody
     * stands on the table or in the way; the lobby can watch.
     */
    private void meetings() {
        GameManager game = plugin.game();
        if (!hideFromMeetings || !game.inMeeting()) {
            unhide();
            return;
        }
        for (Player viewer : game.onlineLiving()) {
            for (Player other : Bukkit.getOnlinePlayers()) {
                if (other != viewer && !game.concerns(other) && viewer.canSee(other)) {
                    viewer.hidePlayer(plugin, other);
                    hidden.computeIfAbsent(viewer.getUniqueId(), id -> new HashSet<>()).add(other.getUniqueId());
                }
            }
        }
    }

    private void unhide() {
        if (hidden.isEmpty()) {
            return;
        }
        for (Map.Entry<UUID, Set<UUID>> entry : hidden.entrySet()) {
            Player viewer = Bukkit.getPlayer(entry.getKey());
            if (viewer == null) {
                continue;
            }
            for (UUID id : entry.getValue()) {
                Player other = Bukkit.getPlayer(id);
                if (other != null) {
                    viewer.showPlayer(plugin, other);
                }
            }
        }
        hidden.clear();
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        before.remove(id);
        watchers.remove(id);
        if (id.equals(starter) && count >= 0) {
            callOff("<gray>The start is called off: <yellow>" + event.getPlayer().getName() + "</yellow> left.");
        }
    }

    // ------------------------------------------------------------------ /impostor gameroom

    public static final List<String> ACTIONS = List.of("info", "on", "off", "box", "pos1", "pos2", "region", "button", "display", "seat", "lectern", "preset", "clear");

    public List<String> presetNames() {
        return new ArrayList<>(presets.keySet());
    }

    public List<String> regionNames(CommandSender sender) {
        if (!worldGuard()) {
            return List.of();
        }
        return WorldGuardHook.names(sender instanceof Player player ? player.getWorld() : world());
    }

    public void command(CommandSender sender, String[] args, String label) {
        String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "info";
        if (action.equals("info") || !ACTIONS.contains(action)) {
            info(sender, label);
            return;
        }
        if (plugin.game().isActive()) {
            sender.sendMessage(Text.prefixed("<red>Stop the match before changing the game room."));
            return;
        }
        if (action.equals("on") || action.equals("off")) {
            save("enabled", action.equals("on"));
            plugin.reload();
            sender.sendMessage(Text.prefixed(!enabled ? "<green>The game room is off: a match takes everyone, as before."
                    : inUse() ? "<green>The game room is on: whoever stands in it when a match starts plays, and the rest stay in the lobby."
                    : "<yellow>The game room is on, but there is no room yet. <gray>Make one with <white>/" + label + " gameroom box</white> or <white>region <name></white>."));
            return;
        }
        if (action.equals("clear")) {
            String what = args.length > 2 ? args[2].toLowerCase(Locale.ROOT) : "";
            switch (what) {
                case "button" -> save("button", List.of());
                case "display" -> save("display", List.of());
                case "seats" -> save("seats", List.of());
                case "lectern" -> save("lectern", List.of());
                case "room" -> {
                    save("region", "");
                    save("from", List.of());
                    save("to", List.of());
                }
                default -> {
                    sender.sendMessage(Text.prefixed("<red>Usage: /" + label + " gameroom clear <room|button|display|seats|lectern>"));
                    return;
                }
            }
            plugin.reload();
            sender.sendMessage(Text.prefixed("<green>Cleared: the " + what + " of the game room."));
            return;
        }
        if (action.equals("preset")) {
            Preset wanted = args.length > 2 ? presets.get(args[2].toLowerCase(Locale.ROOT)) : null;
            if (wanted == null) {
                sender.sendMessage(Text.prefixed("<yellow>The next match is <white>" + (preset() == null ? "as config.yml has it (no presets)" : preset().name())
                        + "</white>. <gray>/" + label + " gameroom preset <" + String.join("|", presets.keySet()) + "> sets it."));
                return;
            }
            save("preset", wanted.id());
            plugin.reload();
            sender.sendMessage(Text.prefixed("<green>The next match is <white>" + wanted.name() + "</white>" + (wanted.about().isBlank() ? "." : ": " + wanted.about())));
            return;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Text.prefixed("<red>Run this in the game, where the room is."));
            return;
        }
        switch (action) {
            case "region" -> {
                if (args.length < 3) {
                    sender.sendMessage(Text.prefixed("<red>Usage: /" + label + " gameroom region <name of a WorldGuard region in this world>"));
                    return;
                }
                if (!worldGuard()) {
                    sender.sendMessage(Text.prefixed("<red>WorldGuard is not on this server. <gray>Use <white>/" + label + " gameroom box</white> or <white>pos1</white> and <white>pos2</white>."));
                    return;
                }
                if (WorldGuardHook.inside(player.getWorld(), args[2], 0, 0, 0) == null) {
                    sender.sendMessage(Text.prefixed("<red>WorldGuard has no region called <white><name></white> in this world. <gray>It has: <all>.",
                            "name", args[2], "all", String.join(", ", WorldGuardHook.names(player.getWorld()))));
                    return;
                }
                save("world", player.getWorld().getName());
                save("region", args[2]);
                done(sender, label, "the WorldGuard region <white>" + args[2] + "</white>");
            }
            case "box" -> {
                if (!worldEdit()) {
                    sender.sendMessage(Text.prefixed("<red>WorldEdit is not on this server. <gray>Stand in two opposite corners and use <white>/" + label
                            + " gameroom pos1</white> and <white>pos2</white>."));
                    return;
                }
                int[] selected = WorldEditHook.selection(player);
                if (selected == null) {
                    sender.sendMessage(Text.prefixed("<red>Select the room with WorldEdit first <gray>(the wand, or //pos1 and //pos2)<red>, in this world."));
                    return;
                }
                save("world", player.getWorld().getName());
                save("region", "");
                save("from", List.of(selected[0], selected[1], selected[2]));
                save("to", List.of(selected[3], selected[4], selected[5]));
                done(sender, label, "your WorldEdit selection, " + (selected[3] - selected[0] + 1) + " x " + (selected[4] - selected[1] + 1) + " x "
                        + (selected[5] - selected[2] + 1) + " blocks");
            }
            case "pos1", "pos2" -> {
                Location at = player.getLocation();
                save("world", player.getWorld().getName());
                save("region", "");
                save(action.equals("pos1") ? "from" : "to", List.of(at.getBlockX(), at.getBlockY(), at.getBlockZ()));
                plugin.reload();
                sender.sendMessage(Text.prefixed(box != null ? "<green>Saved. The game room is the box between the two corners."
                        : "<green>Saved this corner. <gray>Now stand in the opposite one, at the other height, and use <white>/" + label + " gameroom "
                        + (action.equals("pos1") ? "pos2" : "pos1") + "</white>."));
                if (box != null && !enabled) {
                    sender.sendMessage(Text.mm("<gray>Switch it on with <white>/" + label + " gameroom on</white>."));
                }
            }
            case "button" -> {
                Block target = player.getTargetBlockExact(6);
                if (target == null) {
                    sender.sendMessage(Text.prefixed("<red>Look at the block that should start the match, from close by."));
                    return;
                }
                save("world", player.getWorld().getName());
                save("button", List.of(target.getX(), target.getY(), target.getZ()));
                plugin.reload();
                sender.sendMessage(Text.prefixed("<green>A right-click on that " + target.getType().name().toLowerCase(Locale.ROOT).replace('_', ' ')
                        + " starts the countdown, for a player who stands in the game room."));
            }
            case "lectern" -> {
                Block target = player.getTargetBlockExact(6);
                if (target == null) {
                    sender.sendMessage(Text.prefixed("<red>Look at the block that should open the choice of presets, from close by."));
                    return;
                }
                save("world", player.getWorld().getName());
                save("lectern", List.of(target.getX(), target.getY(), target.getZ()));
                plugin.reload();
                sender.sendMessage(Text.prefixed("<green>A right-click on that " + target.getType().name().toLowerCase(Locale.ROOT).replace('_', ' ')
                        + " opens the choice of what the next match is: " + String.join(", ", presets.values().stream().map(Preset::name).toList()) + ", and the Jester."));
            }
            case "seat" -> {
                // The middle of the block they stand on, at the height of their feet, facing as they face (to the nearest eighth of a turn).
                Location at = player.getLocation();
                List<List<Double>> all = new ArrayList<>();
                for (double[] seat : seats) {
                    all.add(List.of(seat[0], seat[1], seat[2], seat[3]));
                }
                all.add(List.of(at.getBlockX() + 0.5, Math.round(at.getY() * 100) / 100.0, at.getBlockZ() + 0.5, (double) (Math.round(at.getYaw() / 45f) * 45)));
                save("world", player.getWorld().getName());
                save("seats", all);
                plugin.reload();
                sender.sendMessage(Text.prefixed("<green>Seat " + seats.size() + " is here: while a match is on, a copy of one of its players sits on this spot, facing as you do now."));
                sender.sendMessage(Text.mm("<gray>With more players than seats the rest stand where they stood. <white>/" + label + " gameroom clear seats</white> takes them all away."));
            }
            case "display" -> {
                Location at = player.getEyeLocation().add(0, 0.6, 0);
                save("world", player.getWorld().getName());
                save("display", List.of(Math.round(at.getX() * 100) / 100.0, Math.round(at.getY() * 100) / 100.0, Math.round(at.getZ() * 100) / 100.0));
                plugin.reload();
                sender.sendMessage(Text.prefixed("<green>The text that says how many are in the game room floats here."));
            }
            default -> info(sender, label);
        }
    }

    private void done(CommandSender sender, String label, String what) {
        plugin.reload();
        sender.sendMessage(Text.prefixed("<green>The game room is " + what + "."));
        if (!enabled) {
            sender.sendMessage(Text.mm("<gray>Switch it on with <white>/" + label + " gameroom on</white>."));
        }
    }

    private void info(CommandSender sender, String label) {
        World world = world();
        String where = !region.isEmpty() ? "the WorldGuard region <white>" + region + "</white>" + (worldGuard() ? "" : " <red>(WorldGuard is not on the server)")
                : box != null ? "the box <white>" + box[0] + " " + box[1] + " " + box[2] + "</white> to <white>" + box[3] + " " + box[4] + " " + box[5] + "</white>"
                : "<red>not made yet";
        sender.sendMessage(Text.prefixed("<yellow>Game room: " + (enabled ? "<green>on" : "<gray>off") + "<yellow>. <gray>It is " + where
                + (world != null && (box != null || !region.isEmpty()) ? " <gray>in <white>" + world.getName() : "") + "<gray>."));
        if (inUse()) {
            List<String> names = new ArrayList<>();
            players().forEach(player -> names.add(player.getName()));
            sender.sendMessage(Text.mm("<gray>In it now: <white>" + (names.isEmpty() ? "nobody" : String.join(", ", names)) + "</white>. A match needs <white>"
                    + needed() + "</white>."));
        }
        sender.sendMessage(Text.mm("<gray>Button: <white>" + (button == null ? "none (only /" + label + " start starts a match)" : button[0] + " " + button[1] + " " + button[2])
                + "</white>  Text: <white>" + (displayAt == null ? "none" : "set") + "</white>  Countdown: <white>" + countdownSeconds
                + " s</white>  Back in the lobby: <white>" + (returnSeconds > 0 ? returnSeconds + " s after a match" : "only with /" + label + " reset") + "</white>"));
        sender.sendMessage(Text.mm("<yellow>/" + label + " gameroom box <dark_gray>- <gray>the room is your WorldEdit selection"));
        sender.sendMessage(Text.mm("<yellow>/" + label + " gameroom region <name> <dark_gray>- <gray>the room is a WorldGuard region"));
        sender.sendMessage(Text.mm("<yellow>/" + label + " gameroom pos1 | pos2 <dark_gray>- <gray>the room is the box between two corners you stand in"));
        sender.sendMessage(Text.mm("<yellow>/" + label + " gameroom button <dark_gray>- <gray>the block you look at starts the countdown"));
        sender.sendMessage(Text.mm("<yellow>/" + label + " gameroom display <dark_gray>- <gray>the text with the number of players floats where you stand"));
        sender.sendMessage(Text.mm("<yellow>/" + label + " gameroom on | off <dark_gray>- <gray>off: a match takes everyone, as before"));
        sender.sendMessage(Text.mm("<yellow>/" + label + " gameroom seat <dark_gray>- <gray>stand on a cushion: a copy of a player who is in the match sits there (" + seats.size() + " now)"));
        sender.sendMessage(Text.mm("<yellow>/" + label + " gameroom lectern <dark_gray>- <gray>the block you look at opens the choice of presets ("
                + (lectern == null ? "none yet" : lectern[0] + " " + lectern[1] + " " + lectern[2]) + ")"));
        sender.sendMessage(Text.mm("<yellow>/" + label + " gameroom preset <name> <dark_gray>- <gray>what the next match is (now: "
                + (preset() == null ? "no presets" : preset().name()) + ")"));
        sender.sendMessage(Text.mm("<yellow>/" + label + " gameroom clear <room|button|display|seats|lectern>"));
    }
}
