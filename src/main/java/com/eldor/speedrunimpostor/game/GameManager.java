package com.eldor.speedrunimpostor.game;

import com.eldor.speedrunimpostor.Settings;
import com.eldor.speedrunimpostor.hud.Sfx;
import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.util.Text;
import com.eldor.speedrunimpostor.util.Teleports;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.advancement.Advancement;
import org.bukkit.advancement.AdvancementProgress;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.scheduler.BukkitTask;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/** Owns the match lifecycle: start, timer, eliminations, win conditions and teardown. */
public final class GameManager {

    public enum Result { CREW_WIN, IMPOSTOR_WIN, JESTER_WIN, DRAW, ABORTED }

    public enum Cause { KILLED, EJECTED, DISCONNECTED, SABOTAGED }

    private final SpeedrunImpostorPlugin plugin;
    private final Map<UUID, PlayerData> participants = new ConcurrentHashMap<>();
    /** Impostors picked by an admin for the next match. */
    private final Set<UUID> preassigned = new LinkedHashSet<>();
    /** Remembers who has been the impostor, so that the role goes round. */
    private final ImpostorPicker picker = new ImpostorPicker();

    private volatile GameState state = GameState.IDLE;
    /** Inside atOnce: the match is judged when all of the eliminations are done, not after each. */
    private int winHeld;
    private String matchId = "";
    private int elapsed;
    private int countdown;
    private int emergencyLeft;
    /** Too few players for the "last crewmate" rule to make sense (solo / duo testing). */
    private boolean testMode;
    /** Set once an impostor's role has been revealed by an ejection and none remain. */
    private boolean impostorsKnownGone;
    /**
     * True once anyone in this match has been killed, poisoned, ejected or taken by a sabotage.
     * From then on the seed cannot be changed: a new world would bring the dead back.
     */
    private boolean bloodshed;
    private BukkitTask ticker;
    /** Seconds in a row with no participant online; the match is on hold while this counts. */
    private int emptySeconds;
    private String lastResult = "No match has been played yet.";
    /** When everyone is brought back to the lobby after a match (lobby.game-room), in milliseconds; 0 when that is not planned. */
    private long returnAt;
    private BukkitTask returnTask;
    /** True while /impostor reset ends a match: it brings everyone back itself. */
    private boolean resetting;

    public GameManager(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
    }

    // ------------------------------------------------------------------ queries

    public GameState state() {
        return state;
    }

    void setState(GameState state) {
        this.state = state;
    }

    /** A match exists (countdown, play or meeting). */
    public boolean isActive() {
        return state != GameState.IDLE;
    }

    public boolean isRunning() {
        return state == GameState.RUNNING;
    }

    public boolean inMeeting() {
        return state == GameState.MEETING;
    }

    public String matchId() {
        return matchId;
    }

    public int elapsed() {
        return elapsed;
    }

    public int remaining() {
        return Math.max(0, plugin.settings().durationSeconds - elapsed);
    }

    public int countdown() {
        return countdown;
    }

    public boolean testMode() {
        return testMode;
    }

    public ImpostorPicker picker() {
        return picker;
    }

    /** True once someone in this match has died or been voted out (a disconnect does not count). */
    public boolean bloodshed() {
        return bloodshed;
    }

    /** Someone has been hurt for good: no new seed from now on, and a vote that is running ends. */
    void markBloodshed() {
        if (!bloodshed) {
            bloodshed = true;
            plugin.seedVote().cancel("<gray>The vote for a new seed is over: someone has been eliminated, and a new world would bring them back.");
        }
    }

    public boolean impostorsKnownGone() {
        return impostorsKnownGone;
    }

    public String lastResult() {
        return lastResult;
    }

    public int emergencyLeft() {
        return emergencyLeft;
    }

    void useEmergencyMeeting() {
        emergencyLeft = Math.max(0, emergencyLeft - 1);
    }

    public PlayerData get(UUID id) {
        return participants.get(id);
    }

    public PlayerData get(Player player) {
        return participants.get(player.getUniqueId());
    }

    public Collection<PlayerData> participants() {
        return participants.values();
    }

    /** True for a participant who is still alive in the current match. */
    public boolean isLiving(UUID id) {
        PlayerData pd = participants.get(id);
        return pd != null && pd.alive && isActive();
    }

    public List<PlayerData> living() {
        return participants.values().stream().filter(pd -> pd.alive).collect(Collectors.toList());
    }

    public List<PlayerData> livingCrew() {
        return participants.values().stream().filter(pd -> pd.alive && !pd.isImpostor()).collect(Collectors.toList());
    }

    public List<PlayerData> livingImpostors() {
        return participants.values().stream().filter(pd -> pd.alive && pd.isImpostor()).collect(Collectors.toList());
    }

    public List<PlayerData> impostors() {
        return participants.values().stream().filter(PlayerData::isImpostor).collect(Collectors.toList());
    }

    /** Living participants who are online right now. */
    public List<Player> onlineLiving() {
        List<Player> out = new ArrayList<>();
        for (PlayerData pd : participants.values()) {
            Player player = pd.player();
            if (pd.alive && player != null) {
                out.add(player);
            }
        }
        return out;
    }

    /** Deaths everyone is allowed to know about (see hud.alive-count). */
    public int publicDeadCount() {
        return (int) participants.values().stream().filter(pd -> pd.deathPublic).count();
    }

    /**
     * Whether the match is this player's business. Without the game room it is everyone's, as
     * it always was. With it (lobby.game-room) only some of the server plays: the match concerns
     * those who play in it, died in it or watch it, and the rest are in the lobby, where they
     * hear and see nothing of it. Before a match it concerns whoever stands in the room.
     */
    public boolean concerns(Player player) {
        if (!plugin.room().inUse()) {
            return true;
        }
        if (participants.containsKey(player.getUniqueId()) || plugin.ghosts().isFlagged(player) || plugin.worlds().isMatchWorld(player.getWorld())) {
            return true;
        }
        return !isActive() && !plugin.worlds().hasWorlds() && plugin.room().contains(player);
    }

    /** Everyone online whom the match concerns: who is told what happens in it. */
    public List<Player> audience() {
        List<Player> out = new ArrayList<>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (concerns(player)) {
                out.add(player);
            }
        }
        return out;
    }

    public void broadcast(Component message) {
        for (Player player : audience()) {
            player.sendMessage(message);
        }
        Bukkit.getConsoleSender().sendMessage(message);
    }

    public void broadcastTitle(Component title, Component subtitle, int staySeconds) {
        Title shown = Title.title(title, subtitle,
                Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(staySeconds), Duration.ofMillis(700)));
        for (Player player : audience()) {
            player.showTitle(shown);
        }
    }

    // ------------------------------------------------------------------ start

    /** True from /impostor start until the lobby map's datapacks are off and the match goes on to its world. */
    private boolean starting;
    /** True while a match is being ended to start again on a new seed. */
    private boolean reseeding;
    /** The impostors of the match that was ended for a new seed, for the one that follows it; null otherwise. */
    private Set<UUID> keptImpostors;
    /** Who plays in the match that follows a vote for a new seed: the players of the one it ended, wherever they stand. */
    private Set<UUID> keptPlayers;
    private long keptUntil;

    /** True from the start of a match until its world is being made. */
    public boolean starting() {
        return starting;
    }

    /** Seconds until everyone is brought back to the lobby after a match, or 0 when that is not planned. */
    public int returnLeft() {
        return returnAt == 0 ? 0 : (int) Math.max(1, (returnAt - System.currentTimeMillis() + 999) / 1000);
    }

    private void cancelReturn() {
        if (returnTask != null) {
            returnTask.cancel();
            returnTask = null;
        }
        returnAt = 0;
    }

    /** With the game room nobody waits for an admin: the match world is cleared away by itself. */
    private void planReturn(int seconds) {
        cancelReturn();
        if (!plugin.isEnabled()) {
            return;
        }
        returnAt = System.currentTimeMillis() + seconds * 1000L;
        returnTask = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            returnTask = null;
            returnAt = 0;
            if (!isActive() && !starting && !plugin.worlds().preparing()) {
                reset(Bukkit.getConsoleSender());
            }
        }, seconds * 20L);
    }

    /**
     * The vote for a new seed has passed: the match ends without a word about who was what, and
     * starts again at once in a new world, with the same roles.
     */
    public void reseed() {
        if (!isActive() || !plugin.settings().freshWorld) {
            return;
        }
        Set<UUID> impostors = new LinkedHashSet<>();
        Map<UUID, SpecialRole> specials = new java.util.HashMap<>();
        for (PlayerData pd : participants.values()) {
            if (pd.role == Role.IMPOSTOR) {
                impostors.add(pd.id);
            }
            if (pd.special != null) {
                specials.put(pd.id, pd.special);
            }
        }
        keptPlayers = new java.util.HashSet<>(participants.keySet());
        reseeding = true;
        try {
            end(Result.ABORTED, "A new seed was voted for.");
        } finally {
            reseeding = false;
        }
        keptImpostors = impostors;
        // Only for the match that follows at once: roles are never carried into one started later.
        keptUntil = System.currentTimeMillis() + 5 * 60_000L;
        plugin.roles().keep(specials);
        start(Bukkit.getConsoleSender(), true);
        if (!starting && !plugin.worlds().preparing() && !isActive()) {
            keptImpostors = null;
            keptPlayers = null;
            plugin.roles().keep(null);
        }
    }

    public void start(CommandSender sender, boolean force) {
        if (isActive()) {
            sender.sendMessage(Text.prefixed("<red>A match is already in progress. Use /impostor stop first."));
            return;
        }
        if (plugin.worlds().preparing()) {
            sender.sendMessage(Text.prefixed("<red>The world for the next match is already being generated."));
            return;
        }
        if (starting) {
            sender.sendMessage(Text.prefixed("<red>The match is already being started."));
            return;
        }
        // A win scene still playing from the last match is over now.
        plugin.winScene().stop();
        // A change made in the settings menu a moment ago is applied before the match reads them.
        plugin.settingsMenu().flush();
        // The preset chosen in the game room is laid over the settings; it comes off when the match is over.
        plugin.room().applyPreset();
        if (candidates(sender, force) == null) {
            return;
        }
        cancelReturn();
        // The lobby map's datapacks go off first, and the world is made once the server is done with that.
        starting = true;
        plugin.datapacks().off(() -> {
            starting = false;
            if (isActive() || plugin.worlds().preparing()) {
                return;
            }
            if (plugin.settings().freshWorld) {
                plugin.worlds().prepare(sender, () -> launch(sender, force));
            } else {
                launch(sender, force);
            }
        });
    }

    /** Everyone who would play, or null (after telling the sender why) if a match cannot start. */
    private List<Player> candidates(CommandSender sender, boolean force) {
        if (keptPlayers != null && System.currentTimeMillis() > keptUntil) {
            keptPlayers = null;
        }
        // With the game room (lobby.game-room) it is whoever stands in it; the rest stay in the lobby.
        boolean room = keptPlayers == null && plugin.room().inUse();
        List<Player> candidates = new ArrayList<>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (keptPlayers != null) {
                if (keptPlayers.contains(player.getUniqueId())) {
                    candidates.add(player);
                }
                continue;
            }
            // Creative too: whoever builds in the lobby plays like everyone else. Only spectator mode is for watching.
            boolean plays = player.getGameMode() != GameMode.SPECTATOR || plugin.ghosts().isFlagged(player);
            if (plays && (!room || plugin.room().contains(player))) {
                candidates.add(player);
            }
        }
        if (candidates.isEmpty()) {
            sender.sendMessage(Text.prefixed(room ? "<red>Nobody is in the game room. <gray>Whoever stands in it when the match starts plays."
                    : "<red>No players to start with. Players in spectator mode count as observers."));
            return null;
        }
        int min = plugin.settings().minPlayers;
        if (candidates.size() < min && !force) {
            sender.sendMessage(Text.prefixed("<red>Need at least <min> players (have <have><where>). Use <white>/impostor start force</white> to test anyway.",
                    "min", String.valueOf(min), "have", String.valueOf(candidates.size()), "where", room ? " in the game room" : ""));
            return null;
        }
        return candidates;
    }

    /** Starts the match in the world it is played in, which exists by now. */
    private void launch(CommandSender sender, boolean force) {
        if (isActive()) {
            return;
        }
        Settings settings = plugin.settings();
        List<Player> candidates = candidates(sender, force);
        keptPlayers = null;
        if (candidates == null) {
            return;
        }

        matchId = Long.toString(System.currentTimeMillis(), 36);
        plugin.disguises().reset();
        plugin.compass().reset();
        participants.clear();
        plugin.tips().reset();
        bloodshed = false;
        for (Player player : candidates) {
            PlayerData pd = new PlayerData(player);
            pd.meetingsLeft = settings.meetingsPerPlayer;
            participants.put(player.getUniqueId(), pd);
        }
        testMode = candidates.size() < 3;
        impostorsKnownGone = false;
        elapsed = 0;
        emptySeconds = 0;
        emergencyLeft = settings.emergencyMeetings;
        plugin.roles().reset();
        if (keptImpostors != null && System.currentTimeMillis() > keptUntil) {
            keptImpostors = null;
            plugin.roles().keep(null);
        }
        assignRoles();
        plugin.roles().assign();

        World main = plugin.worlds().overworld();
        if (settings.resetTime) {
            main.setTime(0);
            main.setStorm(false);
            main.setThundering(false);
        }
        Location spawn = plugin.worlds().spawnPoint(main);
        int border = settings.freshWorld ? plugin.worlds().applyBorder() : 0;
        plugin.worlds().startFauna();
        // Before they go: where each of them stands in the game room, a copy of them stays.
        plugin.room().matchStarting(candidates);
        for (Player player : candidates) {
            preparePlayer(player, spawn);
        }

        plugin.bodies().reset();
        plugin.checkpoints().reset();
        plugin.sabotage().reset();
        plugin.barter().reset();
        plugin.tasks().assignAll();
        plugin.meetings().setup();
        plugin.hud().attachAll();
        if (settings.hideTabList) {
            for (Player player : candidates) {
                hideFromTab(player);
            }
        }

        state = GameState.STARTING;
        countdown = settings.startCountdown;
        ticker = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
        broadcast(Text.prefixed("<yellow>A match is starting with <white><count></white> <players><test>.",
                "count", String.valueOf(candidates.size()), "players", candidates.size() == 1 ? "player" : "players", "test", testMode ? " (test mode: too few players for the last-crewmate rule)" : ""));
        String mode = plugin.room().modeLine();
        if (mode != null) {
            broadcast(Text.prefixed(mode));
        }
        // The seed type, where nobody can miss it, while the match counts down.
        String[] seedType = plugin.worlds().hasWorlds() ? plugin.customGen().startTitle(plugin.worlds().overworld()) : null;
        if (seedType != null) {
            broadcastTitle(Text.mm(seedType[0]), Text.mm(seedType[1]), Math.max(4, Math.min(8, countdown)));
        }
        if (border > 0) {
            broadcast(Text.prefixed("<yellow>This match has a world border: <white><size></white> blocks across.<opens>",
                    "size", String.valueOf(border), "opens", plugin.worlds().borderNote()));
        }
        if (countdown <= 0) {
            begin();
        }
        plugin.hud().update();
    }

    private void assignRoles() {
        if (keptImpostors != null) {
            // The match after a vote for a new seed: whoever was the impostor is the impostor, and it is
            // not counted as another turn.
            Set<UUID> kept = keptImpostors;
            keptImpostors = null;
            boolean any = false;
            for (UUID id : kept) {
                PlayerData pd = participants.get(id);
                if (pd != null) {
                    pd.role = Role.IMPOSTOR;
                    any = true;
                }
            }
            if (any) {
                preassigned.clear();
                return;
            }
            // None of them is here any more: a match needs an impostor, so the roles are drawn after all.
            plugin.roles().keep(null);
        }
        Map<UUID, String> players = new java.util.LinkedHashMap<>();
        participants.forEach((id, pd) -> players.put(id, pd.name));
        int impostorCount = plugin.settings().impostorsFor(participants.size());
        int wanted = Math.min(impostorCount, Math.max(0, players.size() - 1));
        // Someone an admin gave a crew role for this match is kept out of the pick, while that leaves enough players.
        for (UUID id : plugin.roles().forcedCrew()) {
            if (players.size() > wanted && !preassigned.contains(id)) {
                players.remove(id);
            }
        }
        List<UUID> forced = new ArrayList<>();
        for (UUID id : preassigned) {
            if (participants.containsKey(id) && forced.size() < impostorCount) {
                forced.add(id);
            }
        }
        // A test with one or two players says nothing about whose turn it is, so it is not counted.
        List<UUID> chosen = picker.choose(players, forced, wanted, plugin.settings().impostorRepeatWeight, !testMode);
        for (UUID id : chosen) {
            participants.get(id).role = Role.IMPOSTOR;
        }
        preassigned.clear();
    }

    /** Takes back every advancement, so each run earns and announces them from the start. */
    private void resetAdvancements(Player player) {
        for (Iterator<Advancement> all = Bukkit.advancementIterator(); all.hasNext(); ) {
            AdvancementProgress progress = player.getAdvancementProgress(all.next());
            for (String criterion : new ArrayList<>(progress.getAwardedCriteria())) {
                progress.revokeCriteria(criterion);
            }
        }
    }

    private void preparePlayer(Player player, Location spawn) {
        plugin.lobbyRules().entered(player);
        // Ghosts from the last match are floating in spectator mode, so they always go back to spawn.
        boolean wasGhost = plugin.ghosts().isFlagged(player);
        plugin.ghosts().clearFlag(player);
        if (player.isDead()) {
            player.spigot().respawn();
        }
        player.leaveVehicle();
        player.setGameMode(GameMode.SURVIVAL);
        // Everyone in a match can be hurt, whatever an earlier match or another plugin left behind.
        player.setInvulnerable(false);
        if (plugin.settings().resetAdvancements) {
            resetAdvancements(player);
        }
        if (plugin.settings().preparePlayers) {
            player.getInventory().clear();
            player.setItemOnCursor(null);
            // Nothing carries over from an earlier match: no stash and no bed to respawn at.
            player.getEnderChest().clear();
            player.setRespawnLocation(null);
            AttributeInstance maxHealth = player.getAttribute(Attribute.MAX_HEALTH);
            player.setHealth(maxHealth != null ? maxHealth.getValue() : 20.0);
            player.setFoodLevel(20);
            player.setSaturation(5f);
            player.setExhaustion(0f);
            player.setLevel(0);
            player.setExp(0f);
            player.setTotalExperience(0);
            player.setFireTicks(0);
            for (PotionEffect effect : player.getActivePotionEffects()) {
                player.removePotionEffect(effect.getType());
            }
        }
        player.setFallDistance(0f);
        if (plugin.settings().teleportToSpawn || wasGhost || player.getWorld() != spawn.getWorld()) {
            Teleports.go(plugin, player, spawn);
        }
    }

    /** Countdown finished: reveal roles and start the clock. */
    private void begin() {
        state = GameState.RUNNING;
        elapsed = 0;
        for (PlayerData pd : participants.values()) {
            pd.killReadyAt = plugin.settings().killGrace;
            Player player = pd.player();
            if (player != null) {
                showRole(player, pd, true);
            }
        }
        String seedType = plugin.worlds().hasWorlds() ? plugin.customGen().startLine(plugin.worlds().overworld()) : null;
        broadcast(Text.prefixed("<green>The speedrun has begun! Defeat the Ender Dragon within <white><time></white>."
                + (seedType != null ? " <reset>" + seedType : ""), "time", Text.time(plugin.settings().durationSeconds)));
        plugin.faces().refreshAll();
        plugin.roles().matchBegan();
        plugin.tablet().syncAll();
        plugin.compass().syncAll();
    }

    /**
     * The second card at the start, for a player with a special role: the role's own name, big,
     * and the one line that says what to do with it. It follows the side's card, so nobody
     * reads "CREWMATE" and misses that they are the Sheriff. The role stays on the HUD strip.
     */
    private void roleCard(Player player, PlayerData pd, String color) {
        if (pd.special == null) {
            return;
        }
        SpecialRole role = pd.special;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            PlayerData now = get(player);
            if (!player.isOnline() || now == null || now.special != role || !isActive()) {
                return;
            }
            player.showTitle(Title.title(Text.mm(color + "<bold>" + role.display().toUpperCase(java.util.Locale.ROOT)),
                    Text.mm("<white>" + role.hint()),
                    Title.Times.times(Duration.ofMillis(250), Duration.ofSeconds(5), Duration.ofMillis(800))));
            player.playSound(player.getLocation(), org.bukkit.Sound.BLOCK_NOTE_BLOCK_CHIME, 0.7f, 1.2f);
        }, 100L);
    }

    /**
     * What a player is told in chat when the match begins: who they are and the one thing to do
     * first, in a line or two. The cards on the screen say the rest, and everything there is to
     * know is behind "My role" on the tablet (or /role), which is {@link #showRole} without a title.
     * It used to be eight lines at once, under the card, and new players read none of them.
     */
    private void briefRole(Player player, PlayerData pd) {
        Settings settings = plugin.settings();
        String more = " <dark_gray>More: <gray>My role<dark_gray> on your tablet.";
        if (pd.isImpostor()) {
            List<String> partners = impostors().stream().filter(o -> o != pd).map(o -> o.name).toList();
            player.sendMessage(Text.mm("<red><bold>You are the IMPOSTOR.</bold></red> <gray>Kill: <white>"
                    + (settings.killHotkey ? "sneak + F" : "/eliminate") + "</white> beside a crewmate. Sabotage: your <white>tablet</white>."
                    + (partners.isEmpty() ? "" : " With you: <red>" + String.join(", ", partners) + "</red>.") + more));
        } else if (pd.special == SpecialRole.JESTER) {
            player.sendMessage(Text.mm("<light_purple><bold>You are the JESTER.</bold></light_purple> <gray>Get voted out and you win alone. "
                    + "To everyone else you are a crewmate." + more));
        } else {
            player.sendMessage(Text.mm("<aqua><bold>You are a CREWMATE.</bold></aqua> <gray>Right-click your <white>tablet</white> for your tasks." + more));
        }
        if (pd.special != null && pd.special != SpecialRole.JESTER) {
            player.sendMessage(Text.mm("<gold><bold>" + pd.special.display() + ":</bold></gold> <gray>" + pd.special.hint()));
        }
    }

    /** Privately tells a participant their role: briefly with the title, in full without it. */
    public void showRole(Player player, PlayerData pd, boolean withTitle) {
        Settings settings = plugin.settings();
        if (pd.isImpostor()) {
            if (withTitle) {
                player.showTitle(Title.title(Text.mm("<red><bold>IMPOSTOR"), Text.mm((pd.special != null ? "<gold>" + pd.special.display() + "</gold> <dark_gray>- " : "") + "<gray>" + (pd.special != null ? "Don't get caught." : "Stop the speedrun. Don't get caught.")),
                        Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(4), Duration.ofMillis(700))));
                roleCard(player, pd, "<red>");
                Sfx.ROLE_IMPOSTOR.play(plugin, player);
                briefRole(player, pd);
                return;
            }
            player.sendMessage(Text.mm("<red><bold>You are the IMPOSTOR.</bold></red> <gray>Only you can see this."));
            player.sendMessage(Text.mm("<gray> - Kill: <white>" + (settings.killHotkey ? "sneak + swap-hands (F)</white> or <white>" : "")
                    + "/eliminate</white> within <white><range></white> blocks (cooldown <white><cd></white>, first kill after <white><grace></white>).",
                    "range", trimmed(settings.killRange), "cd", Text.time(settings.killCooldown), "grace", Text.time(settings.killGrace)));
            player.sendMessage(Text.mm("<gray> - Sabotage: <white>/sabotage</white> (abilities unlock as the match goes on)."));
            player.sendMessage(Text.mm("<gray> - You win if time runs out or the crew is whittled down. Your tablet (or <white>/tasks</white>) shows fake tasks to blend in."));
            List<String> partners = impostors().stream().filter(o -> o != pd).map(o -> o.name).toList();
            if (!partners.isEmpty()) {
                player.sendMessage(Text.mm("<gray> - Fellow impostors: <red><names>", "names", String.join(", ", partners)));
            }
        } else if (pd.special == SpecialRole.JESTER) {
            if (withTitle) {
                player.showTitle(Title.title(Text.mm("<light_purple><bold>JESTER"), Text.mm("<gray>Get yourself voted out."),
                        Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(4), Duration.ofMillis(700))));
                Sfx.ROLE_CREW.play(plugin, player);
                briefRole(player, pd);
                return;
            }
            player.sendMessage(Text.mm("<light_purple><bold>You are the JESTER.</bold></light_purple> <gray>Only you can see this. You are on nobody's side."));
            player.sendMessage(Text.mm("<gray> - To everyone else you are a crewmate, with a crewmate's tasks. The impostors can kill you."));
        } else {
            if (withTitle) {
                player.showTitle(Title.title(Text.mm("<aqua><bold>CREWMATE"), Text.mm((pd.special != null ? "<gold>" + pd.special.display() + "</gold> <dark_gray>- " : "") + "<gray>" + (pd.special != null ? "Find the impostor." : "Beat the dragon. Find the impostor.")),
                        Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(4), Duration.ofMillis(700))));
                roleCard(player, pd, "<gold>");
                Sfx.ROLE_CREW.play(plugin, player);
                briefRole(player, pd);
                return;
            }
            player.sendMessage(Text.mm("<aqua><bold>You are a CREWMATE.</bold></aqua> <gray>Someone among you is the impostor."));
            player.sendMessage(Text.mm("<gray> - Kill the Ender Dragon before the timer runs out. Right-click your tablet (or use <white>/tasks</white>) to see your tasks."));
            player.sendMessage(Text.mm("<gray> - Found a body? Right-click it or use <white>/report</white>."));
        }
        plugin.roles().describe(player, pd);
        if (settings.meetingsPerPlayer > 0) {
            player.sendMessage(Text.mm("<gray> - Emergency meeting: the <white>bell</white> on your tablet or <white>/meeting</white>, from anywhere. You can call <white><n></white> this match.",
                    "n", String.valueOf(settings.meetingsPerPlayer)));
        } else {
            player.sendMessage(Text.mm(plugin.meetings().callableAnywhere()
                    ? "<gray> - Emergency meetings: the <white>bell</white> on your tablet or <white>/meeting</white>."
                    : "<gray> - Emergency meetings: <white>/meeting</white> at the button."));
        }
        if (!withTitle) {
            // Asked for in the middle of a match: what everyone was told at the start comes with it.
            plugin.roles().tellMatch(player, false);
        }
    }

    private static String trimmed(double value) {
        return value == Math.floor(value) ? String.valueOf((int) value) : String.valueOf(value);
    }

    // ------------------------------------------------------------------ clock

    private void tick() {
        // A network blip or a frozen server can drop everybody at once. The match waits for them
        // instead of ending: the clock, cooldowns and any meeting stand still until someone is back.
        if (participants.values().stream().noneMatch(PlayerData::online)) {
            emptySeconds++;
            if (emptySeconds == 1) {
                plugin.getLogger().info("Every player in the match is offline. The match is on hold for up to "
                        + Text.time(plugin.settings().abandonSeconds) + ".");
            }
            if (emptySeconds >= plugin.settings().abandonSeconds) {
                end(Result.ABORTED, "All players disconnected.");
            }
            return;
        }
        if (emptySeconds > 0) {
            // Everyone still away gets the full grace period again, counted from now.
            long now = System.currentTimeMillis();
            for (PlayerData pd : participants.values()) {
                if (pd.disconnectedAt > 0 && !pd.online()) {
                    pd.disconnectedAt = now;
                }
            }
            broadcast(Text.prefixed("<yellow>The match was on hold for <white><time></white> while everyone was offline. It continues now.",
                    "time", Text.time(emptySeconds)));
            emptySeconds = 0;
        }
        switch (state) {
            case STARTING -> {
                countdown--;
                if (countdown <= 0) {
                    begin();
                } else if (countdown <= 5 || countdown % 5 == 0) {
                    broadcastTitle(Text.mm("<yellow><n>", "n", String.valueOf(countdown)), Text.mm("<gray>Roles are about to be assigned"), 1);
                }
            }
            case RUNNING -> {
                elapsed++;
                plugin.sabotage().tick();
                plugin.tasks().tick();
                plugin.roles().tick();
                plugin.tips().tick();
                checkDisconnects();
                if (state == GameState.RUNNING && elapsed >= plugin.settings().durationSeconds) {
                    timeUp();
                }
            }
            case MEETING -> {
                if (!plugin.settings().pauseTimer) {
                    elapsed++;
                }
                checkDisconnects();
                if (state == GameState.MEETING) {
                    plugin.meetings().tick();
                }
            }
            default -> {
            }
        }
        if (isActive()) {
            plugin.hud().update();
            // Hands a tablet back to anyone who lost theirs, e.g. after respawning.
            plugin.tablet().syncAll();
            plugin.compass().syncAll();
        }
    }

    private void timeUp() {
        if (!livingImpostors().isEmpty()) {
            end(Result.IMPOSTOR_WIN, "Time ran out before the dragon was defeated.");
        } else {
            end(Result.DRAW, "Time ran out. The impostor was already gone, but the crew failed the speedrun.");
        }
    }

    /** Called after a meeting hands control back to normal play. */
    void afterMeeting() {
        checkWin();
        if (state == GameState.RUNNING && elapsed >= plugin.settings().durationSeconds) {
            timeUp();
        }
    }

    private void checkDisconnects() {
        long cutoff = System.currentTimeMillis() - plugin.settings().disconnectGrace * 1000L;
        for (PlayerData pd : new ArrayList<>(participants.values())) {
            if (pd.alive && pd.disconnectedAt > 0 && pd.disconnectedAt < cutoff && !pd.online()) {
                broadcast(Text.prefixed("<gray><name> disconnected for too long and was removed from the match.", "name", pd.name));
                eliminate(pd, Cause.DISCONNECTED, null);
                if (!isActive()) {
                    return;
                }
            }
        }
    }

    // ------------------------------------------------------------------ eliminations and wins

    /** Removes a player from the living. dropAt is where their items fall (null = where they stand). */
    public void eliminate(PlayerData pd, Cause cause, Location dropAt) {
        if (!pd.alive) {
            return;
        }
        pd.alive = false;
        if (cause != Cause.DISCONNECTED) {
            markBloodshed();
        }
        // Before they are made a ghost: what their role gave them is not theirs any more.
        plugin.roles().onEliminated(pd);
        // A kill is nobody's business until the body is found or a meeting shows who is missing.
        if (cause != Cause.KILLED || plugin.settings().aliveCount.equals("instant")) {
            pd.deathPublic = true;
        }
        Player player = pd.player();
        if (player != null) {
            // A ghost is always themselves, whatever they looked like when they went.
            plugin.disguises().restore(player);
            // What a sabotage is holding for them (a helmet, the item a potato pushed aside) drops with the rest.
            plugin.sabotage().games().release(player);
            plugin.ghosts().makeGhost(player, dropAt != null ? dropAt : player.getLocation(), cause);
            listEveryoneFor(player);
        } else {
            pd.pendingGhost = true;
        }
        plugin.tasks().ghosts().begin(pd);
        plugin.sabotage().impostorDied(pd);
        if (cause != Cause.EJECTED && state == GameState.RUNNING && winHeld == 0) {
            checkWin();
        }
    }

    /**
     * Eliminations that happen together (a Sheriff's misfire takes the Sheriff and the crewmate):
     * the match is judged once, after all of them, so it cannot end between the two.
     */
    public void atOnce(Runnable eliminations) {
        winHeld++;
        try {
            eliminations.run();
        } finally {
            winHeld--;
        }
        if (winHeld == 0 && state == GameState.RUNNING) {
            checkWin();
        }
    }

    /** A living crewmate has come across this victim's body, so the count everyone sees drops. */
    void bodyFound(UUID victim) {
        PlayerData pd = participants.get(victim);
        if (pd != null && !pd.alive && !pd.deathPublic) {
            pd.deathPublic = true;
            plugin.hud().update();
        }
    }

    /** Marks every death as public knowledge (meetings reveal who is missing). */
    void publishDeaths() {
        for (PlayerData pd : participants.values()) {
            if (!pd.alive) {
                pd.deathPublic = true;
                pd.tasksPruned = true;
            }
        }
    }

    /** A crewmate has taken the impostors' place: the impostor is no longer known to be gone. */
    void traitorTurned() {
        impostorsKnownGone = false;
    }

    void markImpostorsKnownGone() {
        if (livingImpostors().isEmpty()) {
            impostorsKnownGone = true;
        }
    }

    public void checkWin() {
        if (state != GameState.RUNNING && state != GameState.MEETING) {
            return;
        }
        int crew = livingCrew().size();
        int imps = livingImpostors().size();
        if (crew == 0 && imps == 0) {
            end(Result.DRAW, "Nobody is left alive.");
        } else if (imps == 0 && plugin.roles().turnTraitor()) {
            // One of the crew has turned, and the match goes on.
            return;
        } else if (imps == 0 && plugin.settings().crewWinsWhenImpostorsGone && !impostors().isEmpty()) {
            // Voted out, or gone for good after a disconnect. A match that never had an impostor goes on.
            end(Result.CREW_WIN, impostors().size() == 1 ? "The impostor is out of the match." : "Every impostor is out of the match.");
        } else if (testMode) {
            return;
        } else if (crew == 0) {
            end(Result.IMPOSTOR_WIN, "Every crewmate has been eliminated.");
        } else if (imps > 0 && crew <= imps) {
            end(Result.IMPOSTOR_WIN, crew == 1 ? "Only one crewmate remains." : "The crew no longer outnumbers the impostors.");
        }
    }

    /** A confirmed dragon death always wins for the crew, even on the final tick of the timer. */
    public void onDragonKilled() {
        if (state == GameState.RUNNING || state == GameState.MEETING) {
            end(Result.CREW_WIN, "The Ender Dragon has been defeated!");
        }
    }

    public void stop(String reason) {
        end(Result.ABORTED, reason);
    }

    public void end(Result result, String reason) {
        if (!isActive()) {
            return;
        }
        GameState previous = state;
        state = GameState.IDLE;
        plugin.worlds().stopFauna();
        // What an admin changed in the settings menu during the match takes effect now.
        plugin.settingsMenu().matchOver();
        if (ticker != null) {
            ticker.cancel();
            ticker = null;
        }

        // A win is shown in the meeting room, which then stays up until the scene is over.
        boolean scene = !reseeding && !resetting && plugin.isEnabled() && plugin.settings().winSceneSeconds > 0
                && (result == Result.CREW_WIN || result == Result.IMPOSTOR_WIN);
        plugin.meetings().shutdown(previous == GameState.MEETING, scene);
        Location stage = scene ? plugin.meetings().stage() : null;
        List<Player> winners = new ArrayList<>();
        List<Player> standing = new ArrayList<>();
        List<Player> watchers = new ArrayList<>();
        if (stage != null) {
            for (Player player : Bukkit.getOnlinePlayers()) {
                PlayerData pd = participants.get(player.getUniqueId());
                if (pd == null && !plugin.worlds().isMatchWorld(player.getWorld())) {
                    continue;
                }
                if (pd != null && pd.alive && player.getGameMode() != GameMode.SPECTATOR) {
                    boolean won = result == Result.CREW_WIN ? !pd.isImpostor() && pd.special != SpecialRole.JESTER : pd.isImpostor();
                    (won ? winners : standing).add(player);
                } else if (player.getGameMode() == GameMode.SPECTATOR) {
                    watchers.add(player);
                }
            }
            if (winners.isEmpty()) {
                stage = null;
            }
        }
        if (scene && stage == null) {
            plugin.meetings().releaseRoom();
        }
        plugin.checkpoints().reset();
        plugin.tasks().matchOver();
        plugin.seedVote().matchOver();
        plugin.sabotage().clearEffects();
        // A site left in a mess is cleared, and its mobs taken away.
        plugin.sabotage().crises().reset();
        plugin.disguises().reset();
        plugin.compass().reset();
        plugin.bodies().clearAll();
        List<String> roleLines = plugin.roles().summary();
        plugin.roles().reset();
        plugin.hud().detachAll();
        plugin.tablet().syncAll();
        plugin.compass().syncAll();
        restoreTab();

        if (reseeding) {
            // The same players go on with the same roles: nothing is told about who was what.
            broadcastTitle(Text.mm("<gold><bold>NEW SEED"), Text.mm("<gray>The vote passed. Everyone keeps their role."), 5);
            broadcast(Text.prefixed("<gold>The vote passed: the match starts again in a new world. <gray>Everyone keeps their role."));
        } else {
            String headline = switch (result) {
                case CREW_WIN -> "<green><bold>CREW WINS";
                case IMPOSTOR_WIN -> "<red><bold>IMPOSTOR WINS";
                case JESTER_WIN -> "<light_purple><bold>JESTER WINS";
                case DRAW -> "<yellow><bold>NOBODY WINS";
                case ABORTED -> "<gray><bold>MATCH STOPPED";
            };
            broadcastTitle(Text.mm(headline), Text.mm("<gray><reason>", "reason", reason), 6);
            broadcast(Text.mm("<dark_gray><strikethrough>                                        "));
            broadcast(Text.mm(headline + "</bold> <gray>- <reason>", "reason", reason));
            List<PlayerData> imps = impostors();
            if (imps.isEmpty()) {
                broadcast(Text.mm("<gray>There was no impostor this match."));
            } else {
                for (PlayerData imp : imps) {
                    broadcast(Text.mm("<gray>The impostor was <red><name></red> (<role><kills><status>).", "name", imp.name,
                            "role", plugin.roles().label(imp),
                            "kills", imp.kills + (imp.kills == 1 ? " kill" : " kills"), "status", imp.alive ? "" : ", eliminated"));
                }
            }
            for (String line : roleLines) {
                broadcast(Text.mm(line));
            }
            int[] meter = plugin.tasks().meter();
            broadcast(Text.mm("<gray>Match time: <white><time></white>  Crew tasks: <white><done>/<total></white>  Sabotages: <white><sab></white>",
                    "time", Text.time(elapsed), "done", String.valueOf(meter[0]), "total", String.valueOf(meter[1]),
                    "sab", String.valueOf(plugin.sabotage().count())));
            broadcast(Text.mm("<dark_gray><strikethrough>                                        "));
            boolean anyGhost = false;
            for (Player player : audience()) {
                // Each player hears whether their own side won; onlookers hear the crew's result.
                PlayerData mine = get(player);
                boolean won = mine != null && mine.special == SpecialRole.JESTER ? result == Result.JESTER_WIN
                        : mine != null && mine.isImpostor() ? result == Result.IMPOSTOR_WIN : result == Result.CREW_WIN;
                (won ? Sfx.VICTORY : Sfx.DEFEAT).play(plugin, player);
                anyGhost |= plugin.ghosts().isFlagged(player);
            }
            if (stage != null) {
                plugin.winScene().play(stage, result == Result.CREW_WIN, plugin.settings().winSceneSeconds, winners, standing, watchers);
            }
            int back = plugin.room().inUse() && plugin.isEnabled() && !resetting ? plugin.room().returnSeconds() : 0;
            if (back > 0 && plugin.winScene().playing()) {
                // Not before the scene is over.
                back = Math.max(back, plugin.settings().winSceneSeconds + 2);
            }
            if (back > 0) {
                broadcast(Text.prefixed("<gray>Everyone is back in the lobby in <white><n></white> seconds.", "n", String.valueOf(back)));
                planReturn(back);
            } else if (anyGhost && !resetting) {
                broadcast(Text.prefixed("<gray>Eliminated players stay in spectator mode until an admin runs <white>/impostor reset</white>."));
            }
        }

        lastResult = result + " - " + reason + " (after " + Text.time(elapsed) + ")";
        participants.clear();
        if (!plugin.winScene().playing()) {
            plugin.crashGuard().clear();
        }
    }

    /** Stops any match and puts every eliminated player back into survival at world spawn. */
    public void reset(CommandSender sender) {
        plugin.winScene().stop();
        if (isActive()) {
            resetting = true;
            try {
                end(Result.ABORTED, "The match was reset by an admin.");
            } finally {
                resetting = false;
            }
        }
        if (plugin.worlds().preparing()) {
            sender.sendMessage(Text.prefixed("<red>A match world is being generated. Try again in a few seconds."));
            return;
        }
        cancelReturn();
        preassigned.clear();
        keptImpostors = null;
        keptPlayers = null;
        plugin.roles().keep(null);
        int restored = 0;
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (plugin.ghosts().isFlagged(player)) {
                plugin.ghosts().restore(player);
                restored++;
            }
        }
        boolean hadWorld = plugin.worlds().hasWorlds();
        plugin.worlds().discardCurrent();
        // Ghosts are back on the locator bar, and a pack with a new face goes out now.
        plugin.faces().matchOver();
        sender.sendMessage(Text.prefixed("<green>Reset complete. Restored <white><n></white> spectating player(s).<world>",
                "n", String.valueOf(restored), "world", hadWorld ? " Everyone is back in the lobby and the match world was deleted." : ""));
    }

    // ------------------------------------------------------------------ admin role assignment

    public void assign(CommandSender sender, Player target, Role role) {
        if (!isActive()) {
            if (role == Role.IMPOSTOR) {
                preassigned.add(target.getUniqueId());
            } else {
                preassigned.remove(target.getUniqueId());
            }
            sender.sendMessage(Text.prefixed("<green><name> will be <role> in the next match.", "name", target.getName(),
                    "role", role == Role.IMPOSTOR ? "an impostor" : "chosen randomly like everyone else"));
            return;
        }
        PlayerData pd = get(target);
        if (pd == null) {
            sender.sendMessage(Text.prefixed("<red><name> is not part of this match.", "name", target.getName()));
            return;
        }
        if (pd.role == role) {
            sender.sendMessage(Text.prefixed("<gray>That player already has that role."));
            return;
        }
        pd.role = role;
        if (role == Role.IMPOSTOR) {
            pd.killReadyAt = Math.max(plugin.settings().killGrace, elapsed + 30);
        }
        if (state != GameState.STARTING) {
            target.sendMessage(Text.prefixed("<yellow>An admin has changed your role."));
            showRole(target, pd, true);
        }
        sender.sendMessage(Text.prefixed("<green>Role updated. The change was not announced to other players."));
        plugin.hud().update();
    }

    // ------------------------------------------------------------------ connections

    public void handleJoin(Player player) {
        plugin.meetings().rescueIfStranded(player);
        if (!isActive()) {
            if (plugin.ghosts().isFlagged(player)) {
                plugin.ghosts().restore(player);
            }
            return;
        }
        PlayerData pd = get(player);
        if (pd == null && plugin.room().inUse() && !plugin.worlds().isMatchWorld(player.getWorld())) {
            // With the game room, whoever arrives while a match is on is in the lobby and stays there.
            if (plugin.ghosts().isFlagged(player)) {
                plugin.ghosts().restore(player);
            }
            return;
        }
        plugin.hud().attach(player);
        plugin.meetings().showBar(player);
        if (pd == null) {
            if (!player.hasPermission("speedrunimpostor.admin")) {
                plugin.ghosts().makeObserver(player);
                // The match is in its own world; someone arriving in the lobby would see nothing.
                if (plugin.worlds().hasWorlds() && !plugin.worlds().isMatchWorld(player.getWorld())) {
                    Teleports.go(plugin, player, plugin.worlds().spawnPoint());
                }
                plugin.meetings().bringSpectator(player);
            }
            return;
        }
        pd.disconnectedAt = -1;
        if (plugin.settings().hideTabList) {
            hideFromTab(player);
        }
        for (PlayerData other : participants.values()) {
            Player ghost = other.player();
            if (!other.alive && ghost != null && ghost != player && ghost.canSee(player) && !ghost.isListed(player)) {
                ghost.listPlayer(player);
            }
        }
        if (!pd.alive) {
            if (pd.pendingGhost) {
                pd.pendingGhost = false;
                plugin.sabotage().games().release(player);
                plugin.ghosts().makeGhost(player, player.getLocation(), Cause.DISCONNECTED);
            } else if (player.getGameMode() != GameMode.SPECTATOR) {
                player.setGameMode(GameMode.SPECTATOR);
            }
            listEveryoneFor(player);
            plugin.meetings().bringSpectator(player);
        } else if (state == GameState.MEETING) {
            plugin.meetings().seatLateJoiner(pd, player);
        }
    }

    public void handleQuit(Player player) {
        PlayerData pd = get(player);
        if (pd == null || !isActive()) {
            return;
        }
        pd.disconnectedAt = System.currentTimeMillis();
        if (state == GameState.MEETING && pd.alive) {
            plugin.meetings().handleQuit(pd, player);
        }
    }

    // ------------------------------------------------------------------ tab list

    /** Hides participants from each other's tab list so spectator styling cannot reveal who has died. */
    private void hideFromTab(Player player) {
        for (PlayerData other : participants.values()) {
            Player otherPlayer = other.player();
            if (otherPlayer != null && otherPlayer != player) {
                player.unlistPlayer(otherPlayer);
                otherPlayer.unlistPlayer(player);
            }
        }
    }

    /**
     * An eliminated player may see everyone in their player list again. The spectator menu
     * (number keys) teleports to the players in that list, and a ghost has nothing left to learn from it.
     */
    private void listEveryoneFor(Player ghost) {
        for (PlayerData other : participants.values()) {
            Player otherPlayer = other.player();
            if (otherPlayer != null && otherPlayer != ghost && ghost.canSee(otherPlayer) && !ghost.isListed(otherPlayer)) {
                ghost.listPlayer(otherPlayer);
            }
        }
    }

    private void restoreTab() {
        for (Player a : Bukkit.getOnlinePlayers()) {
            for (Player b : Bukkit.getOnlinePlayers()) {
                if (a != b && a.canSee(b) && !a.isListed(b)) {
                    a.listPlayer(b);
                }
            }
        }
    }
}
