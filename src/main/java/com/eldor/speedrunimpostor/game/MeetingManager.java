package com.eldor.speedrunimpostor.game;

import com.eldor.speedrunimpostor.Settings;
import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.hud.Sfx;
import com.eldor.speedrunimpostor.gui.Icons;
import com.eldor.speedrunimpostor.gui.MenuLayouts;
import com.eldor.speedrunimpostor.game.BodyManager.Body;
import com.eldor.speedrunimpostor.game.GameManager.Cause;
import com.eldor.speedrunimpostor.util.SafeLocations;
import com.eldor.speedrunimpostor.util.Text;
import com.eldor.speedrunimpostor.util.Teleports;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Body reports, emergency meetings, the meeting room, the emergency button and voting. */
public final class MeetingManager {

    public enum Phase { DISCUSSION, VOTING, RESULTS }

    /** Vote target meaning "skip". */
    public static final UUID SKIP = new UUID(0L, 0L);

    /** A chat button that runs /ready for whoever clicks it. */
    private static final String READY_BUTTON = "<click:run_command:'/ready'><hover:show_text:'<gray>Say you are ready to vote'>"
            + "<green>[Skip to voting]</green></hover></click>";

    /** Inventory holder that marks the voting menu. */
    public static final class VoteMenu implements InventoryHolder {
        private Inventory inventory;
        private final Map<Integer, UUID> slots = new HashMap<>();

        @Override
        public Inventory getInventory() {
            return inventory;
        }

        public UUID targetAt(int slot) {
            return slots.get(slot);
        }
    }

    private final SpeedrunImpostorPlugin plugin;
    private final NamespacedKey stationKey;
    /** Stored on a seated player: where to put them back if the server dies before the meeting ends. */
    private final NamespacedKey returnKey;

    private boolean active;
    private Phase phase = Phase.DISCUSSION;
    private int secondsLeft;
    private int phaseLength = 1;
    private int lastMeetingEnd;
    private boolean frozeWorld;
    /** The flight of the player voted out, while it lasts. */
    private final Ejection ejection;
    private BossBar bar;
    private final Map<UUID, UUID> votes = new LinkedHashMap<>();
    /** Players who have asked to cut this meeting's discussion short. */
    private final Set<UUID> ready = new LinkedHashSet<>();

    /** Blocks replaced by the generated meeting platform, with what was there before. */
    private final Map<Block, BlockData> roomBlocks = new LinkedHashMap<>();
    private Location roomCenter;
    private Location stationLocation;
    /** The generated sky platform, when there is one: its world, centre column and floor height. */
    private World skyWorld;
    private int skyX;
    private int skyZ;
    private int skyFloor;
    private final List<UUID> stationEntities = new ArrayList<>();
    /** Eliminated players brought to this meeting, with where they were watching from. */
    private final Map<UUID, Location> spectatorReturns = new LinkedHashMap<>();
    /** What each seated player's potion effects had left when the meeting began. */
    private final Map<UUID, List<PotionEffect>> pausedEffects = new LinkedHashMap<>();

    public MeetingManager(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
        this.stationKey = new NamespacedKey(plugin, "station");
        this.returnKey = new NamespacedKey(plugin, "meeting_return");
        this.ejection = new Ejection(plugin);
    }

    public boolean active() {
        return active;
    }

    public boolean votingOpen() {
        return active && phase == Phase.VOTING;
    }

    public boolean hasVoted(UUID voter) {
        return votes.containsKey(voter);
    }

    public Phase phase() {
        return phase;
    }

    public int secondsLeft() {
        return secondsLeft;
    }

    /** Living participants cannot move, interact or take damage while a meeting is active. */
    public boolean isFrozen(Player player) {
        // The one voted out is on their way out of the room.
        return active && plugin.game().isLiving(player.getUniqueId()) && !ejection.flying(player);
    }

    /** Height of the sky platform's floor in this world, or a huge number when it has none. */
    public int roomFloor(World world) {
        return skyWorld != null && skyWorld == world ? skyFloor : Integer.MAX_VALUE;
    }

    /** True for a spot on (or above) the generated sky platform. */
    public boolean onRoom(Location location) {
        return skyWorld != null && location.getWorld() == skyWorld && location.getY() >= skyFloor
                && Math.abs(location.getBlockX() - skyX) <= 9 && Math.abs(location.getBlockZ() - skyZ) <= 9;
    }

    public boolean isStation(Entity entity) {
        return entity.getPersistentDataContainer().has(stationKey, PersistentDataType.BYTE);
    }

    // ------------------------------------------------------------------ match setup and teardown

    /** Prepares the meeting room and emergency button for a new match. */
    void setup() {
        releaseRoom();
        active = false;
        votes.clear();
        lastMeetingEnd = 0;
        Settings settings = plugin.settings();
        World main = plugin.worlds().overworld();
        skyWorld = null;
        // A configured button only counts if it is in the world this match is played in.
        if (settings.buttonLocation != null && settings.buttonLocation.getWorld() == main) {
            stationLocation = settings.buttonLocation.clone();
        } else {
            // The same spot players are sent to at the start, so the button is always in reach.
            stationLocation = plugin.worlds().spawnPoint(main);
        }
        if (settings.roomLocation != null) {
            roomCenter = settings.roomLocation.clone();
        } else {
            buildSkyRoom(main);
        }
        spawnStation();

        List<String> changed = new ArrayList<>();
        for (Map.Entry<Block, BlockData> entry : roomBlocks.entrySet()) {
            Block block = entry.getKey();
            changed.add(block.getWorld().getName() + ";" + block.getX() + ";" + block.getY() + ";" + block.getZ()
                    + ";" + entry.getValue().getAsString());
        }
        plugin.crashGuard().write(changed);
    }

    /**
     * Called when the match ends for any reason. keepRoom leaves the meeting room standing, for the
     * win scene: {@link #releaseRoom} takes it down afterwards.
     */
    void shutdown(boolean midMeeting, boolean keepRoom) {
        if (active || midMeeting) {
            finish(false);
        }
        if (frozeWorld) {
            Bukkit.getServerTickManager().setFrozen(false);
            frozeWorld = false;
        }
        if (!keepRoom) {
            releaseRoom();
        }
        if (stationLocation != null && stationLocation.getWorld() != null) {
            stationLocation.getChunk();
        }
        for (UUID id : stationEntities) {
            Entity entity = Bukkit.getEntity(id);
            if (entity != null) {
                entity.remove();
            }
        }
        stationEntities.clear();
    }

    /** Puts back what the sky room was built over. Nothing when it is not standing. */
    void releaseRoom() {
        if (roomBlocks.isEmpty()) {
            skyWorld = null;
            return;
        }
        World world = skyWorld;
        if (world != null && Bukkit.getWorld(world.getUID()) != null) {
            for (Map.Entry<Block, BlockData> entry : roomBlocks.entrySet()) {
                entry.getKey().setBlockData(entry.getValue(), false);
            }
        }
        roomBlocks.clear();
        skyWorld = null;
        if (!plugin.game().isActive()) {
            plugin.crashGuard().clear();
        }
    }

    /** The middle of the meeting room, while there is one in a loaded world; null otherwise. */
    Location stage() {
        if (roomCenter == null || roomCenter.getWorld() == null || Bukkit.getWorld(roomCenter.getWorld().getUID()) == null) {
            return null;
        }
        return roomCenter.clone();
    }

    /** A player taken away from where they were, put back there on their next join if a crash or a quit comes first. */
    void markAway(Player player, Location from) {
        rememberReturn(player, from);
    }

    void clearAway(Player player) {
        player.getPersistentDataContainer().remove(returnKey);
    }

    /** A lit platform high above world spawn, ringed with invisible walls. */
    private void buildSkyRoom(World world) {
        Location spawn = world.getSpawnLocation();
        int cx = spawn.getBlockX();
        int cz = spawn.getBlockZ();
        int floorY = world.getMaxHeight() - 12;
        for (int dx = -9; dx <= 9; dx++) {
            for (int dz = -9; dz <= 9; dz++) {
                double distance = Math.sqrt(dx * dx + dz * dz);
                if (distance <= 7.5) {
                    Material floor = (dx % 4 == 0 && dz % 4 == 0) ? Material.SEA_LANTERN
                            : distance > 6.5 ? Material.POLISHED_BLACKSTONE : Material.SMOOTH_QUARTZ;
                    replace(world.getBlockAt(cx + dx, floorY, cz + dz), floor);
                } else if (distance <= 8.7) {
                    for (int dy = 0; dy <= 3; dy++) {
                        replace(world.getBlockAt(cx + dx, floorY + dy, cz + dz), Material.BARRIER);
                    }
                }
            }
        }
        roomCenter = new Location(world, cx + 0.5, floorY + 1, cz + 0.5);
        skyWorld = world;
        skyX = cx;
        skyZ = cz;
        skyFloor = floorY;
    }

    private void replace(Block block, Material material) {
        roomBlocks.putIfAbsent(block, block.getBlockData());
        block.setType(material, false);
    }

    /** The emergency button: display entities only, so it cannot be mined or pushed away. */
    private void spawnStation() {
        World world = stationLocation.getWorld();
        Location base = new Location(world, stationLocation.getX(), stationLocation.getY(), stationLocation.getZ());

        BlockDisplay pedestal = world.spawn(base, BlockDisplay.class, entity -> {
            entity.setBlock(Material.POLISHED_BLACKSTONE.createBlockData());
            entity.setTransformation(new Transformation(new Vector3f(-0.3f, 0f, -0.3f), new AxisAngle4f(),
                    new Vector3f(0.6f, 0.9f, 0.6f), new AxisAngle4f()));
            markStation(entity);
        });
        BlockDisplay button = world.spawn(base, BlockDisplay.class, entity -> {
            entity.setBlock(Material.REDSTONE_BLOCK.createBlockData());
            entity.setTransformation(new Transformation(new Vector3f(-0.2f, 0.9f, -0.2f), new AxisAngle4f(),
                    new Vector3f(0.4f, 0.2f, 0.4f), new AxisAngle4f()));
            entity.setBrightness(new Display.Brightness(15, 15));
            markStation(entity);
        });
        TextDisplay label = world.spawn(base.clone().add(0, 1.5, 0), TextDisplay.class, entity -> {
            entity.text(Text.mm("<red><bold>EMERGENCY MEETING</bold></red><newline><gray>Right-click to call"));
            entity.setBillboard(Display.Billboard.CENTER);
            entity.setBackgroundColor(Color.fromARGB(120, 0, 0, 0));
            markStation(entity);
        });
        Interaction click = world.spawn(base, Interaction.class, entity -> {
            entity.setInteractionWidth(1.0f);
            entity.setInteractionHeight(1.3f);
            entity.setResponsive(true);
            markStation(entity);
        });
        stationEntities.add(pedestal.getUniqueId());
        stationEntities.add(button.getUniqueId());
        stationEntities.add(label.getUniqueId());
        stationEntities.add(click.getUniqueId());
    }

    private void markStation(Entity entity) {
        entity.setPersistent(true);
        plugin.tag(entity);
        entity.getPersistentDataContainer().set(stationKey, PersistentDataType.BYTE, (byte) 1);
    }

    // ------------------------------------------------------------------ calling meetings

    /** True when meetings can be called from the tablet or /meeting without standing at the button. */
    public boolean callableAnywhere() {
        return plugin.settings().meetingsPerPlayer > 0 || plugin.settings().callAnywhere;
    }

    /** Emergency meetings this player can still call: their own, or the crew's shared ones. */
    public int callsLeft(Player player) {
        if (plugin.settings().meetingsPerPlayer <= 0) {
            return plugin.game().emergencyLeft();
        }
        PlayerData pd = plugin.game().get(player);
        return pd == null ? 0 : pd.meetingsLeft;
    }

    /** Seconds until an emergency meeting may be called again. */
    public int emergencyCooldownLeft() {
        return Math.max(0, lastMeetingEnd + plugin.settings().emergencyCooldown - plugin.game().elapsed());
    }

    /**
     * Why this player cannot call an emergency meeting right now, as a MiniMessage line, or null
     * when they can. remote is false only when the physical button was used.
     */
    public String emergencyRefusal(Player caller, boolean remote) {
        GameManager game = plugin.game();
        Settings settings = plugin.settings();
        if (!game.isLiving(caller.getUniqueId())) {
            return "<red>Only living players in the match can call a meeting.";
        }
        if (!game.isRunning()) {
            return "<red>You cannot call a meeting right now.";
        }
        if (plugin.sabotage().blocksMeetings()) {
            return "<red>No emergency meetings during " + plugin.sabotage().active().display + ". Deal with it first.";
        }
        if (callsLeft(caller) <= 0) {
            return settings.meetingsPerPlayer > 0
                    ? "<red>You have already used your emergency meeting" + (settings.meetingsPerPlayer > 1 ? "s" : "") + " this match."
                    : "<red>There are no emergency meetings left this match.";
        }
        int wait = emergencyCooldownLeft();
        if (wait > 0) {
            return "<red>Emergency meetings are on cooldown for " + Text.time(wait) + ".";
        }
        if (remote && !callableAnywhere()) {
            boolean near = caller.getWorld() == stationLocation.getWorld()
                    && caller.getLocation().distance(stationLocation) <= settings.buttonRadius;
            if (!near) {
                return "<red>You must be at the emergency button (" + stationLocation.getBlockX() + ", "
                        + stationLocation.getBlockY() + ", " + stationLocation.getBlockZ() + ").";
            }
        }
        return null;
    }

    /** Calls an emergency meeting if the player may. remote is false only when the physical button was used. */
    public void callEmergency(Player caller, boolean remote) {
        String refusal = emergencyRefusal(caller, remote);
        if (refusal != null) {
            caller.sendMessage(Text.prefixed(refusal));
            return;
        }
        if (plugin.settings().meetingsPerPlayer > 0) {
            plugin.game().get(caller).meetingsLeft--;
        } else {
            plugin.game().useEmergencyMeeting();
        }
        begin(caller, null);
    }

    public void report(Player reporter, Body body) {
        GameManager game = plugin.game();
        if (!game.isLiving(reporter.getUniqueId()) || !game.isRunning()) {
            return;
        }
        plugin.tips().done(reporter, Tips.Tip.BODY);
        begin(reporter, body);
    }

    private void begin(Player caller, Body body) {
        GameManager game = plugin.game();
        Settings settings = plugin.settings();
        // Anyone counting down to a respawn comes back now, so they can be seated like everyone else.
        plugin.checkpoints().releaseAll();
        plugin.roles().beforeMeeting();
        game.setState(GameState.MEETING);
        active = true;
        plugin.seedVote().cancel("<gray>The vote for a new seed is over: a meeting was called.");
        votes.clear();
        ready.clear();
        spectatorReturns.clear();
        pausedEffects.clear();
        // Everyone is themselves at a meeting: disguises end before anyone is named or seated.
        plugin.disguises().restoreAll();
        plugin.sabotage().clearEffects();
        game.publishDeaths();
        plugin.bodies().clearAll();

        List<Player> seated = game.onlineLiving();
        for (int i = 0; i < seated.size(); i++) {
            Player player = seated.get(i);
            if (player.isDead()) {
                player.spigot().respawn();
            }
            game.get(player).returnLocation = player.getLocation();
            rememberReturn(player);
            calm(player);
            pauseEffects(player);
            Teleports.go(plugin, player, seat(i, seated.size()));
        }
        for (Player online : plugin.game().audience()) {
            bringSpectator(online);
        }
        if (settings.freezeWorld && !Bukkit.getServerTickManager().isFrozen()) {
            Bukkit.getServerTickManager().setFrozen(true);
            frozeWorld = true;
        }

        // One line for the whole of it: who called it, and who is out by now.
        List<String> dead = game.participants().stream().filter(pd -> !pd.alive).map(pd -> pd.name).sorted().toList();
        String out = dead.isEmpty() ? "" : " <gray>Out so far: <white>" + String.join(", ", dead) + "</white>.";
        if (body != null) {
            game.broadcastTitle(Text.mm("<red><bold>BODY REPORTED"),
                    Text.mm("<gray><reporter> found <victim>'s body", "reporter", caller.getName(), "victim", body.name), 4);
            game.broadcast(Text.prefixed("<red><reporter> reported <victim>'s body. <gray><victim> died <ago>." + out, "reporter", caller.getName(),
                    "victim", body.name, "ago", Text.roughAgo(game.elapsed() - body.diedAt)));
        } else {
            game.broadcastTitle(Text.mm("<yellow><bold>EMERGENCY MEETING"), Text.mm("<gray>Called by <name>", "name", caller.getName()), 4);
            game.broadcast(settings.meetingsPerPlayer > 0
                    ? Text.prefixed("<yellow><name> called an emergency meeting." + out, "name", caller.getName())
                    : Text.prefixed("<yellow><name> called an emergency meeting. <gray>(<left> left this match)" + out, "name", caller.getName(),
                            "left", String.valueOf(game.emergencyLeft())));
        }
        for (Player online : plugin.game().audience()) {
            (body != null ? Sfx.REPORT : Sfx.MEETING).play(plugin, online);
        }

        bar = BossBar.bossBar(Component.empty(), 1f, BossBar.Color.YELLOW, BossBar.Overlay.PROGRESS);
        for (Player online : plugin.game().audience()) {
            online.showBossBar(bar);
        }
        if (settings.discussionSeconds > 0) {
            setPhase(Phase.DISCUSSION, settings.discussionSeconds);
            // How long is left is on the bar at the top of the screen, and so is how many are ready.
            game.broadcast(Text.prefixed("<gray>Discuss! " + (skipNeeded() <= 0 ? "Voting opens when the timer at the top runs out."
                    : "Done talking? Click " + READY_BUTTON + "<gray>.")));
        } else {
            startVoting(false);
        }
        plugin.hud().update();
        // The poisoned fall in their seats, a moment after everyone has sat down.
        plugin.roles().poisons().meetingStarted();
    }

    /** A player who has just fallen at the meeting: their vote, and the votes for them, are gone. */
    void forgetVoter(UUID player) {
        votes.remove(player);
        votes.values().removeIf(player::equals);
        ready.remove(player);
    }

    private void calm(Player player) {
        player.closeInventory();
        player.leaveVehicle();
        player.setGliding(false);
        if (player.isSleeping()) {
            player.wakeup(false);
        }
        player.setFireTicks(0);
        player.setFallDistance(0f);
        player.setVelocity(new Vector(0, 0, 0));
    }

    /** Seats are spread evenly on a circle around the room centre, facing inwards. */
    private Location seat(int index, int total) {
        if (total <= 1) {
            return roomCenter.clone();
        }
        double radius = Math.max(2.0, Math.min(5.5, total * 0.45));
        double angle = 2 * Math.PI * index / total;
        Location seat = roomCenter.clone().add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius);
        if (!SafeLocations.canStand(seat.getBlock())) {
            Location near = SafeLocations.findNear(seat, 1, 3);
            if (near == null) {
                return roomCenter.clone();
            }
            seat = near;
        }
        Vector toCenter = roomCenter.toVector().subtract(seat.toVector()).setY(0);
        if (toCenter.lengthSquared() > 1.0e-4) {
            seat.setDirection(toCenter);
        }
        return seat;
    }

    /** A living player who (re)joins mid-meeting is brought straight into the room. */
    void seatLateJoiner(PlayerData pd, Player player) {
        if (!active) {
            return;
        }
        pd.returnLocation = player.getLocation();
        rememberReturn(player);
        calm(player);
        pauseEffects(player);
        Teleports.go(plugin, player, roomCenter.clone());
        if (phase == Phase.VOTING) {
            openVoteMenu(player);
        }
    }

    /**
     * A player leaving mid-meeting must not log back in inside the room. They are not moved now:
     * a teleport to another world while the server is taking the player out of theirs can hang
     * the server thread (it did, for half a minute, and everyone timed out). Where they go back
     * to is in their saved data instead, and {@link #rescueIfStranded} puts them there on join.
     */
    void handleQuit(PlayerData pd, Player player) {
        resumeEffects(player);
        if (pd.returnLocation != null) {
            rememberReturn(player, pd.returnLocation);
            pd.returnLocation = null;
        }
    }

    // ------------------------------------------------------------------ spectators and potion effects

    /**
     * Brings an eliminated player (or someone only watching) into the meeting room, so they can
     * follow the discussion. They are free to fly off again, and are put back when it ends.
     */
    public void bringSpectator(Player player) {
        if (!active || roomCenter == null || !plugin.settings().bringSpectators
                || player.getGameMode() != GameMode.SPECTATOR || !plugin.ghosts().isFlagged(player)
                || plugin.game().isLiving(player.getUniqueId()) || spectatorReturns.containsKey(player.getUniqueId())) {
            return;
        }
        spectatorReturns.put(player.getUniqueId(), player.getLocation());
        player.setSpectatorTarget(null);
        Location above = roomCenter.clone().add(0, 2.5, 0);
        above.setPitch(35f);
        Teleports.go(plugin, player, above);
        player.sendMessage(Text.prefixed("<gray>You were brought to the meeting. You go back to where you were when it ends."));
    }

    /** A spectator leaving mid-meeting goes back on their next join, like the living (see {@link #handleQuit}). */
    public void spectatorQuit(Player player) {
        Location back = spectatorReturns.remove(player.getUniqueId());
        if (back != null && back.getWorld() != null) {
            rememberReturn(player, back);
        }
    }

    private void returnSpectators() {
        for (Map.Entry<UUID, Location> entry : spectatorReturns.entrySet()) {
            Player player = Bukkit.getPlayer(entry.getKey());
            Location back = entry.getValue();
            if (player != null && player.getGameMode() == GameMode.SPECTATOR && back.getWorld() != null
                    && Bukkit.getWorld(back.getWorld().getUID()) != null) {
                player.setSpectatorTarget(null);
                Teleports.go(plugin, player, back);
            }
        }
        spectatorReturns.clear();
    }

    /** Players keep ticking while the world is frozen, so their potions would run down during the talk. */
    private void pauseEffects(Player player) {
        if (plugin.settings().pausePotions) {
            pausedEffects.put(player.getUniqueId(), new ArrayList<>(player.getActivePotionEffects()));
        }
    }

    /** Gives each effect back the time it had when the meeting began. */
    private void resumeEffects(Player player) {
        List<PotionEffect> effects = pausedEffects.remove(player.getUniqueId());
        if (effects == null) {
            return;
        }
        for (PotionEffect effect : effects) {
            // Adding the same effect with more time left only tops the time up; an expired one comes back.
            player.addPotionEffect(effect);
        }
    }

    /** A moment of blindness on the way back, so nobody can watch where the others go. */
    private void blind(PlayerData pd, Player player) {
        int seconds = plugin.settings().blindnessAfterMeeting;
        if (seconds > 0 && (plugin.settings().blindImpostors || !pd.isImpostor())) {
            player.addPotionEffect(new PotionEffect(org.bukkit.potion.PotionEffectType.BLINDNESS, seconds * 20, 0, false, false, true));
        }
    }

    private void rememberReturn(Player player) {
        rememberReturn(player, player.getLocation());
    }

    private void rememberReturn(Player player, Location at) {
        player.getPersistentDataContainer().set(returnKey, PersistentDataType.STRING, at.getWorld().getName() + ";" + at.getX() + ";"
                + at.getY() + ";" + at.getZ() + ";" + at.getYaw() + ";" + at.getPitch());
    }

    /**
     * A crash during a meeting can save a player while they stand in the meeting room, which no
     * longer exists after the restart. On their next join they are put back where they came from.
     */
    public void rescueIfStranded(Player player) {
        String stored = player.getPersistentDataContainer().get(returnKey, PersistentDataType.STRING);
        if (stored == null) {
            return;
        }
        player.getPersistentDataContainer().remove(returnKey);
        Location original = null;
        String[] parts = stored.split(";");
        World world = parts.length == 6 ? Bukkit.getWorld(parts[0]) : null;
        if (world != null) {
            try {
                original = new Location(world, Double.parseDouble(parts[1]), Double.parseDouble(parts[2]), Double.parseDouble(parts[3]),
                        Float.parseFloat(parts[4]), Float.parseFloat(parts[5]));
            } catch (NumberFormatException ignored) {
                // fall back below
            }
        }
        player.setFallDistance(0f);
        Teleports.go(plugin, player, resolve(player, original));
    }

    public void showBar(Player player) {
        if (active && bar != null) {
            player.showBossBar(bar);
        }
    }

    /** For somebody who stops watching the match while a meeting is on. */
    public void hideBar(Player player) {
        if (bar != null) {
            player.hideBossBar(bar);
        }
    }

    // ------------------------------------------------------------------ phases

    /** The discussion beeps once a second for this long before voting opens. */
    private static final int COUNTDOWN_SECONDS = 5;

    private void setPhase(Phase next, int seconds) {
        phase = next;
        secondsLeft = seconds;
        phaseLength = Math.max(1, seconds);
        updateBar();
    }

    private void updateBar() {
        if (bar == null) {
            return;
        }
        String label = switch (phase) {
            case DISCUSSION -> "<yellow><bold>DISCUSSION</bold> <white>";
            case VOTING -> "<red><bold>VOTING</bold> <white>";
            case RESULTS -> "<white><bold>RESULTS</bold> <gray>";
        };
        int needed = phase == Phase.DISCUSSION ? skipNeeded() : 0;
        // How many have voted is here and not in chat, where it was a line for every vote.
        String voted = phase == Phase.VOTING ? "  <gray>Voted <white>" + votes.size() + "/" + plugin.game().onlineLiving().size() : "";
        bar.name(Text.mm(label + Text.time(secondsLeft)
                + (needed > 0 ? "  <gray>Ready to vote <white>" + readyCount() + "/" + needed : "") + voted));
        bar.color(phase == Phase.VOTING ? BossBar.Color.RED : phase == Phase.DISCUSSION ? BossBar.Color.YELLOW : BossBar.Color.WHITE);
        bar.progress(Math.max(0f, Math.min(1f, secondsLeft / (float) phaseLength)));
    }

    /** Called once per second while the match is in the MEETING state. */
    void tick() {
        if (!active) {
            return;
        }
        secondsLeft--;
        updateBar();
        // Someone leaving can make the players who are ready enough.
        if (phase == Phase.DISCUSSION && secondsLeft > 0 && skipReached()) {
            cutDiscussion();
            return;
        }
        if (secondsLeft > 0) {
            if (phase == Phase.VOTING && secondsLeft <= 5) {
                for (Player player : plugin.game().onlineLiving()) {
                    player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 1f, 1f);
                }
            } else if (phase == Phase.DISCUSSION && secondsLeft <= COUNTDOWN_SECONDS) {
                // The talking is nearly over: the ghosts listening in hear it too.
                for (PlayerData pd : plugin.game().participants()) {
                    Player player = pd.player();
                    if (player != null) {
                        Sfx.COUNTDOWN.play(plugin, player);
                    }
                }
            }
            return;
        }
        switch (phase) {
            case DISCUSSION -> startVoting(false);
            case VOTING -> finishVoting();
            case RESULTS -> finish(true);
        }
    }

    /** Admin: jump to the next phase. */
    public boolean skipPhase() {
        if (!active) {
            return false;
        }
        secondsLeft = 1;
        return true;
    }

    // ------------------------------------------------------------------ skipping the discussion

    /** How many living players have to ask before the discussion is cut short; 0 when that is off. */
    public int skipNeeded() {
        int living = plugin.game().onlineLiving().size();
        return switch (plugin.settings().skipDiscussion) {
            case "all" -> living;
            case "majority" -> living == 0 ? 0 : living / 2 + 1;
            default -> 0;
        };
    }

    /** Of the players who asked, those who are still alive and online. */
    private int readyCount() {
        int count = 0;
        for (Player player : plugin.game().onlineLiving()) {
            if (ready.contains(player.getUniqueId())) {
                count++;
            }
        }
        return count;
    }

    private boolean skipReached() {
        int needed = skipNeeded();
        return needed > 0 && readyCount() >= needed;
    }

    /** True while this player could still ask to skip the discussion. */
    public boolean canSkipDiscussion(UUID id) {
        return active && phase == Phase.DISCUSSION && skipNeeded() > 0 && !ready.contains(id);
    }

    /** A living player says they are ready to vote. When enough have, voting opens at once. */
    public void readyToVote(Player player) {
        if (!active || phase != Phase.DISCUSSION) {
            player.sendMessage(Text.prefixed(votingOpen() ? "<gray>Voting is already open." : "<red>There is no discussion to skip right now."));
            return;
        }
        if (!plugin.game().isLiving(player.getUniqueId())) {
            player.sendMessage(Text.prefixed("<red>Only living players can skip the discussion."));
            return;
        }
        int needed = skipNeeded();
        if (needed <= 0) {
            player.sendMessage(Text.prefixed("<red>Skipping the discussion is turned off on this server."));
            return;
        }
        boolean added = ready.add(player.getUniqueId());
        int count = readyCount();
        if (count >= needed) {
            cutDiscussion();
            return;
        }
        // Like a vote, this is anonymous: the others see the count on the bar, not a name.
        player.sendMessage(Text.prefixed((added ? "<green>You are ready to vote. " : "<gray>You have already said you are ready. ")
                + "<gray>Voting opens early when <white><needed></white> players are (<white><count></white> so far).",
                "needed", String.valueOf(needed), "count", String.valueOf(count)));
        if (!added) {
            return;
        }
        Sfx.VOTE.play(plugin, player);
        if (count == 1) {
            // Only the first one is announced, so the others learn that they can.
            Component nudge = Text.prefixed("<gray>A player is ready to vote. " + READY_BUTTON);
            for (Player online : Bukkit.getOnlinePlayers()) {
                if (online != player && plugin.game().isLiving(online.getUniqueId())) {
                    online.sendMessage(nudge);
                }
            }
        }
        updateBar();
    }

    private void cutDiscussion() {
        startVoting(true);
    }

    /** early: enough players said they were ready, and the discussion was cut short. */
    private void startVoting(boolean early) {
        ready.clear();
        setPhase(Phase.VOTING, plugin.settings().votingSeconds);
        plugin.game().broadcast(Text.prefixed("<red>Voting is open! <gray>" + (early ? "Enough of you were ready. " : "")
                + "Pick a player in the menu. Your tablet opens it again."));
        for (Player player : plugin.game().onlineLiving()) {
            Sfx.VOTING.play(plugin, player);
            openVoteMenu(player);
        }
    }

    public void openVoteMenu(Player player) {
        GameManager game = plugin.game();
        if (!active || phase != Phase.VOTING) {
            player.sendMessage(Text.prefixed("<red>Voting is not open."));
            return;
        }
        if (!game.isLiving(player.getUniqueId())) {
            player.sendMessage(Text.prefixed("<red>Only living players can vote."));
            return;
        }
        if (votes.containsKey(player.getUniqueId())) {
            player.sendMessage(Text.prefixed("<gray>You have already voted."));
            return;
        }
        List<PlayerData> candidates = game.living();
        candidates.sort(Comparator.comparing(pd -> pd.name.toLowerCase()));
        if (plugin.pack().has(player) && candidates.size() <= MenuLayouts.VOTE_MAX) {
            openDrawnVoteMenu(player, candidates);
            return;
        }
        int size = Math.min(54, ((candidates.size() + 1 + 8) / 9) * 9);
        VoteMenu menu = new VoteMenu();
        menu.inventory = Bukkit.createInventory(menu, size, Text.mm("<dark_red>Vote - who is the impostor?"));
        int slot = 0;
        for (PlayerData pd : candidates) {
            if (slot >= size - 1) {
                break;
            }
            menu.inventory.setItem(slot, voteHead(pd));
            menu.slots.put(slot, pd.id);
            slot++;
        }
        ItemStack skip = new ItemStack(Material.BARRIER);
        ItemMeta skipMeta = skip.getItemMeta();
        skipMeta.customName(Text.mm("<white>Skip vote").decoration(TextDecoration.ITALIC, false));
        skipMeta.lore(List.of(Text.mm("<gray>Vote to eject nobody").decoration(TextDecoration.ITALIC, false)));
        skip.setItemMeta(skipMeta);
        menu.inventory.setItem(size - 1, skip);
        menu.slots.put(size - 1, SKIP);
        player.openInventory(menu.inventory);
    }

    private ItemStack voteHead(PlayerData pd) {
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        if (head.getItemMeta() instanceof SkullMeta meta) {
            // Only use a skin the server already holds; an incomplete profile would trigger a Mojang API lookup.
            Player candidate = pd.player();
            if (candidate != null && candidate.getPlayerProfile().hasTextures()) {
                meta.setPlayerProfile(candidate.getPlayerProfile());
            }
            meta.customName(Text.mm("<yellow><name>", "name", pd.name).decoration(TextDecoration.ITALIC, false));
            meta.lore(List.of(Text.mm("<gray>Click to vote for this player").decoration(TextDecoration.ITALIC, false)));
            head.setItemMeta(meta);
        }
        return head;
    }

    /** The ballot for players with the resource pack: name cards drawn on a custom screen. */
    private void openDrawnVoteMenu(Player player, List<PlayerData> candidates) {
        List<String> names = new ArrayList<>();
        for (PlayerData pd : candidates) {
            names.add(pd.name);
        }
        VoteMenu menu = new VoteMenu();
        menu.inventory = Bukkit.createInventory(menu, 54, Icons.title(MenuLayouts.vote(plugin.pack().font(), names)));
        boolean list = MenuLayouts.voteAsList(candidates.size());
        boolean thirds = MenuLayouts.voteInThirds(candidates.size());
        for (int i = 0; i < candidates.size(); i++) {
            if (thirds) {
                // Three slots are all the room a name has here, so the card shows no head.
                voteCard(menu, MenuLayouts.slot(MenuLayouts.thirdRow(i), MenuLayouts.thirdCol(i)), MenuLayouts.VOTE_THIRD_WIDTH,
                        voteHead(candidates.get(i)), candidates.get(i).id, false);
                continue;
            }
            int first = list ? MenuLayouts.slot(i, 0) : MenuLayouts.slot(MenuLayouts.voteRow(i), MenuLayouts.voteCol(i));
            voteCard(menu, first, list ? 9 : MenuLayouts.BUTTON_WIDTH, voteHead(candidates.get(i)), candidates.get(i).id);
        }
        ItemStack skip = Icons.custom(true, Icons.SKIP, Material.BARRIER, Icons.line("<white>Skip vote"),
                Icons.lines("<gray>Vote to eject nobody"));
        if (list || thirds) {
            voteCard(menu, MenuLayouts.slot(MenuLayouts.VOTE_SKIP_ROW, 0), 9, skip, SKIP);
        } else {
            voteCard(menu, MenuLayouts.slot(MenuLayouts.VOTE_SKIP_ROW, MenuLayouts.VOTE_SKIP_COL), 1, skip, SKIP);
        }
        player.openInventory(menu.inventory);
    }

    /** One clickable card: the icon, then invisible items so the rest of the card reacts too. */
    private void voteCard(VoteMenu menu, int first, int width, ItemStack icon, UUID target) {
        voteCard(menu, first, width, icon, target, true);
    }

    /** showIcon false leaves the first slot invisible as well; the icon then only lends its name and tooltip. */
    private void voteCard(VoteMenu menu, int first, int width, ItemStack icon, UUID target, boolean showIcon) {
        ItemStack filler = Icons.filler(true, icon.getItemMeta().customName(), icon.getItemMeta().lore());
        for (int i = 0; i < width; i++) {
            menu.inventory.setItem(first + i, i == 0 && showIcon ? icon : filler);
            menu.slots.put(first + i, target);
        }
    }

    /** Records one private, final vote. target may be {@link #SKIP}. */
    public void castVote(Player voter, UUID target) {
        GameManager game = plugin.game();
        if (!active || phase != Phase.VOTING) {
            voter.sendMessage(Text.prefixed("<red>Voting is not open."));
            return;
        }
        if (!game.isLiving(voter.getUniqueId())) {
            voter.sendMessage(Text.prefixed("<red>Only living players can vote."));
            return;
        }
        if (votes.containsKey(voter.getUniqueId())) {
            voter.sendMessage(Text.prefixed("<gray>You have already voted."));
            return;
        }
        String label;
        if (SKIP.equals(target)) {
            label = "to skip";
        } else {
            PlayerData chosen = game.get(target);
            if (chosen == null || !chosen.alive) {
                voter.sendMessage(Text.prefixed("<red>You can only vote for a living player in the match."));
                return;
            }
            label = "for " + chosen.name;
        }
        votes.put(voter.getUniqueId(), target);
        voter.sendMessage(Text.prefixed("<green>You voted <choice>.", "choice", label));
        Sfx.VOTE.play(plugin, voter);
        int voters = game.onlineLiving().size();
        updateBar();
        if (plugin.settings().endVotingEarly && votes.size() >= voters) {
            finishVoting();
        }
    }

    private void finishVoting() {
        GameManager game = plugin.game();
        Settings settings = plugin.settings();
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (online.getOpenInventory().getTopInventory().getHolder() instanceof VoteMenu) {
                online.closeInventory();
            }
        }

        Map<UUID, Integer> tally = new LinkedHashMap<>();
        int skips = 0;
        int cast = 0;
        for (Map.Entry<UUID, UUID> vote : votes.entrySet()) {
            if (!game.isLiving(vote.getKey())) {
                continue;
            }
            cast++;
            // The Mayor's vote weighs more, a skip by the Mayor too.
            PlayerData voter = game.get(vote.getKey());
            int weight = voter != null && voter.special == SpecialRole.MAYOR ? plugin.settings().mayorVotes : 1;
            if (SKIP.equals(vote.getValue())) {
                skips += weight;
            } else {
                tally.merge(vote.getValue(), weight, Integer::sum);
            }
        }
        int abstained = Math.max(0, game.living().size() - cast);

        // Eject only on a strict plurality: ties and a winning (or tying) skip eject nobody.
        UUID top = null;
        int topVotes = 0;
        boolean tie = false;
        for (Map.Entry<UUID, Integer> entry : tally.entrySet()) {
            if (entry.getValue() > topVotes) {
                top = entry.getKey();
                topVotes = entry.getValue();
                tie = false;
            } else if (entry.getValue() == topVotes) {
                tie = true;
            }
        }
        PlayerData ejected = (top != null && !tie && topVotes > skips) ? game.get(top) : null;

        List<String> parts = new ArrayList<>();
        tally.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue())
                .forEach(entry -> parts.add(game.get(entry.getKey()).name + " " + entry.getValue()));
        parts.add("Skip " + skips);
        game.broadcast(Text.prefixed("<white>Votes: <yellow><votes></yellow> <gray>(<n> did not vote)", "votes", String.join(", ", parts),
                "n", String.valueOf(abstained)));
        if (settings.showVotes) {
            for (Map.Entry<UUID, UUID> vote : votes.entrySet()) {
                PlayerData voter = game.get(vote.getKey());
                PlayerData target = SKIP.equals(vote.getValue()) ? null : game.get(vote.getValue());
                if (voter != null) {
                    game.broadcast(Text.mm("<gray>  <voter> -> <target>", "voter", voter.name, "target", target != null ? target.name : "Skip"));
                }
            }
        }

        if (ejected == null) {
            // A tie is two players level at the top with no more votes to skip than they have.
            String why = topVotes == 0 && skips == 0 ? "Nobody voted."
                    : tie && skips <= topVotes ? "The vote was tied." : "The vote was skipped.";
            game.broadcastTitle(Text.mm("<white>No one was ejected"), Text.mm("<gray><why>", "why", why), 5);
            game.broadcast(Text.prefixed("<white>No one was ejected. <gray><why>", "why", why));
            for (Player online : game.audience()) {
                Sfx.NO_EJECT.play(plugin, online);
            }
            setPhase(Phase.RESULTS, settings.resultsSeconds);
            return;
        }
        boolean wasImpostor = ejected.isImpostor();
        // Read before the elimination, which is not to be relied on to leave the role in place.
        String role = settings.revealSpecialRole && ejected.special != null ? " (" + ejected.special.display() + ")" : "";
        // Shown to everyone when they can see it: someone still standing in the room's world.
        Player flier = ejected.player();
        boolean flight = settings.ejectAnimation && flier != null && flier.isOnline() && !flier.isDead()
                && flier.getGameMode() != GameMode.SPECTATOR && roomCenter != null && flier.getWorld() == roomCenter.getWorld();
        for (Player online : game.audience()) {
            Sfx.EJECT.play(plugin, online);
        }
        if (plugin.roles().isJester(ejected)) {
            // The one player who wanted this. The match is theirs, whatever else was going on.
            Runnable jesterWins = () -> {
                if (!game.isActive()) {
                    return;
                }
                game.broadcastTitle(Text.mm("<red><name> was ejected", "name", ejected.name), Text.mm("<light_purple>They were the Jester!"), 5);
                game.broadcast(Text.prefixed("<red><name> was ejected. <light_purple>They were the Jester, and that is what they wanted.", "name", ejected.name));
                game.end(GameManager.Result.JESTER_WIN, ejected.name + " was the Jester, and was voted out.");
            };
            if (!flight) {
                jesterWins.run();
                return;
            }
            // The match is over either way: the world runs again, for the firework.
            if (frozeWorld) {
                Bukkit.getServerTickManager().setFrozen(false);
                frozeWorld = false;
            }
            setPhase(Phase.RESULTS, settings.resultsSeconds + Ejection.FIREWORK_TICKS / 20 + 1);
            ejection.firework(flier, jesterWins);
            return;
        }
        Runnable verdict = () -> {
            if (!game.isActive()) {
                return;
            }
            game.eliminate(ejected, Cause.EJECTED, ejected.returnLocation);
            String said = !settings.revealRole ? "Their role remains a mystery."
                    : wasImpostor ? "They were the Impostor" + role + "." : "They were not the Impostor" + role + ".";
            if (settings.revealRole && wasImpostor) {
                game.markImpostorsKnownGone();
            }
            game.broadcastTitle(Text.mm("<red><name> was ejected", "name", ejected.name),
                    Text.mm((settings.revealRole && wasImpostor ? "<green>" : "<gray>") + said), 5);
            game.broadcast(Text.prefixed("<red><name> was ejected. <white><verdict>", "name", ejected.name, "verdict", said));
            // With crew-wins-when-impostors-gone the match ends as this meeting closes, and says so itself.
            if (settings.revealRole && wasImpostor && game.livingImpostors().isEmpty() && !settings.crewWinsWhenImpostorsGone) {
                game.broadcast(Text.prefixed("<green>The impostor is gone, but the run is not over: you still have to kill the dragon in time."));
            }
        };
        if (flight) {
            setPhase(Phase.RESULTS, settings.resultsSeconds + Ejection.CANNON_TICKS / 20 + 1);
            ejection.cannon(flier, roomCenter, verdict);
        } else {
            verdict.run();
            setPhase(Phase.RESULTS, settings.resultsSeconds);
        }
    }

    /** Ends the meeting and returns everyone. resume is false when the whole match is ending. */
    private void finish(boolean resume) {
        GameManager game = plugin.game();
        if (ejection.running()) {
            // Cut short (an admin skipped, the match ended): the verdict comes now. For the Jester
            // that ends the match, and this meeting with it.
            ejection.complete();
            if (!active) {
                return;
            }
        }
        active = false;
        plugin.roles().poisons().meetingEnded();
        if (frozeWorld) {
            Bukkit.getServerTickManager().setFrozen(false);
            frozeWorld = false;
        }
        if (bar != null) {
            for (Player online : Bukkit.getOnlinePlayers()) {
                online.hideBossBar(bar);
                if (online.getOpenInventory().getTopInventory().getHolder() instanceof VoteMenu) {
                    online.closeInventory();
                }
            }
            bar = null;
        }
        long protectedUntil = System.currentTimeMillis() + plugin.settings().returnProtection * 1000L;
        List<PlayerData> toBlind = new ArrayList<>();
        for (PlayerData pd : game.participants()) {
            if (pd.returnLocation == null) {
                continue;
            }
            Player player = pd.player();
            if (player != null) {
                player.setFallDistance(0f);
                Teleports.go(plugin, player, resolve(player, pd.returnLocation));
                player.getPersistentDataContainer().remove(returnKey);
                player.setFallDistance(0f);
                if (pd.alive) {
                    pd.protectedUntil = protectedUntil;
                    resumeEffects(player);
                    if (resume) {
                        toBlind.add(pd);
                    }
                }
            }
            pd.returnLocation = null;
        }
        returnSpectators();
        pausedEffects.clear();
        votes.clear();
        ready.clear();
        if (resume) {
            lastMeetingEnd = game.elapsed();
            game.setState(GameState.RUNNING);
            plugin.kills().applyPostMeetingCooldown();
            game.broadcast(Text.prefixed("<green>The meeting is over. Back to the speedrun!"));
            plugin.tasks().checkMilestones();
            game.afterMeeting();
            // Only once the match goes on: a vote that won it (or the time running out) ends it
            // here, and the win scene is not watched blind.
            if (game.state() == GameState.RUNNING) {
                for (PlayerData pd : toBlind) {
                    Player player = pd.player();
                    if (player != null && pd.alive) {
                        blind(pd, player);
                    }
                }
            }
        }
    }

    /**
     * Where to put a player back: their old spot if it is still safe, otherwise the nearest safe
     * place around it, otherwise the ground in that column. Only when all of that fails (or the
     * spot is gone) do they go to the configured fallback or a spawn point, and the console says so.
     */
    private Location resolve(Player player, Location original) {
        Location safe = SafeLocations.resolveReturn(original);
        if (safe == null && original != null && original.getWorld() != null) {
            safe = SafeLocations.findNear(original, 16, 24);
            if (safe == null) {
                World world = original.getWorld();
                safe = SafeLocations.surface(world, original.getBlockX(), original.getBlockZ(), world.getMaxHeight() - 3);
                if (safe != null) {
                    safe.setYaw(original.getYaw());
                    safe.setPitch(original.getPitch());
                }
            }
        }
        if (safe != null) {
            return safe;
        }
        Location fallback = plugin.settings().fallbackLocation;
        Location to;
        if (original != null && original.getWorld() != null && original.getWorld() != plugin.worlds().overworld()) {
            // A Nether or End spot with nowhere safe near it: that dimension's spawn, not the Overworld's.
            to = plugin.worlds().spawnPoint(original.getWorld());
        } else {
            to = fallback != null && fallback.getWorld() == plugin.worlds().overworld() ? fallback.clone() : plugin.worlds().spawnPoint();
        }
        plugin.getLogger().warning("Meeting return: no safe place near " + player.getName() + "'s spot "
                + (original == null || original.getWorld() == null ? "(unknown)" : original.getWorld().getName() + " "
                + original.getBlockX() + " " + original.getBlockY() + " " + original.getBlockZ())
                + ", sent to " + to.getWorld().getName() + " " + to.getBlockX() + " " + to.getBlockY() + " " + to.getBlockZ() + ".");
        return to;
    }
}
