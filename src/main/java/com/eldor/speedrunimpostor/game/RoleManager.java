package com.eldor.speedrunimpostor.game;

import com.eldor.speedrunimpostor.Settings;
import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.game.BodyManager.Body;
import com.eldor.speedrunimpostor.game.GameManager.Cause;
import com.eldor.speedrunimpostor.gui.ClickMenu;
import com.eldor.speedrunimpostor.gui.Icons;
import com.eldor.speedrunimpostor.hud.Sfx;
import com.eldor.speedrunimpostor.util.Teleports;
import com.eldor.speedrunimpostor.util.Text;
import io.papermc.paper.event.entity.EntityLoadCrossbowEvent;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.CrossbowMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

/**
 * The special roles: who gets which at the start of a match, what an admin has asked for, and
 * everything the roles can do that is not an ordinary kill. KillManager asks here for the
 * Sheriff's shot, the Underdog's cooldown and whether a Protector stops a kill; MeetingManager
 * for the Jester; the tablet for the button of a role that has something to press.
 */
public final class RoleManager implements Listener {
    /** How often the Tracker's arrow and the Wraith's leash are looked at, in ticks. */
    private static final long FAST_PERIOD = 5L;
    private static final String ARROWS = "↑↗→↘↓↙←↖";

    /** A Wraith out of their body. */
    private static final class Walk {
        Location origin;
        UUID decoy;
        int endsAt;
    }

    /** What a Tracker is following. */
    private static final class Track {
        UUID target;
        String name;
        /** Where the target was when last looked for. */
        Location seen;
        int sampledAt;
        int switchReadyAt;
        BossBar bar;
    }

    /** What a Protector is keeping alive. */
    private static final class Shield {
        UUID target;
        String name;
        /** Match second at which it wears off, if no kill has used it up by then. */
        int endsAt;
    }

    /** The screen of heads a Tracker or a Protector picks a player from. */
    private static final class PickMenu implements ClickMenu {
        private Inventory inventory;
        private final Map<Integer, Runnable> actions = new HashMap<>();

        @Override
        public Inventory getInventory() {
            return inventory;
        }

        @Override
        public Runnable actionAt(int slot) {
            return actions.get(slot);
        }
    }

    /**
     * The tablet's button for a role that has something to press. The lines are MiniMessage;
     * ready says whether a click would do something right now.
     */
    public record AbilityButton(Material icon, String name, List<String> lore, boolean ready) {
    }

    private final SpeedrunImpostorPlugin plugin;
    private final NamespacedKey crossbowKey;
    private final NamespacedKey boltKey;
    private final NamespacedKey sizeKey;
    /** Asked for by an admin, for the next match. */
    private final Map<UUID, SpecialRole> forcedRoles = new LinkedHashMap<>();
    /** The roles of a match that was ended for a new seed, for the one that follows it; null otherwise. */
    private Map<UUID, SpecialRole> kept;

    /** The next match deals these roles and no others; null takes that back. */
    void keep(Map<UUID, SpecialRole> roles) {
        kept = roles;
    }
    private final Map<UUID, Walk> walks = new HashMap<>();
    private final Map<UUID, Track> tracks = new HashMap<>();
    /** Each Protector's protection, while one is up. */
    private final Map<UUID, Shield> shields = new HashMap<>();
    /** Crewmates each Sniper bolt has killed. */
    private final Map<UUID, Integer> boltKills = new HashMap<>();
    /** Snipers who have been told in chat how the crossbow works, and those who have fired it, in this match. */
    private final Set<UUID> sniperTold = new HashSet<>();
    private final Set<UUID> sniperFired = new HashSet<>();
    private final Poisons poisons;
    private boolean traitorUsed;
    private BukkitTask fast;

    public RoleManager(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
        this.crossbowKey = new NamespacedKey(plugin, "sniper_crossbow");
        this.boltKey = new NamespacedKey(plugin, "sniper_bolt");
        this.sizeKey = new NamespacedKey(plugin, "size");
        this.poisons = new Poisons(plugin);
    }

    /** The Poisoner's kills that have not taken yet. */
    public Poisons poisons() {
        return poisons;
    }

    private Settings settings() {
        return plugin.settings();
    }

    public boolean enabled(SpecialRole role) {
        return settings().rolesEnabled && settings().roleOn.getOrDefault(role, true);
    }

    public boolean isJester(PlayerData pd) {
        return pd != null && pd.special == SpecialRole.JESTER;
    }

    /** True while the line above the hotbar belongs to a role (a Wraith's countdown). */
    public boolean busy(Player player) {
        return walks.containsKey(player.getUniqueId());
    }

    // ------------------------------------------------------------------ the start and the end of a match

    /** Players an admin gave a crew role for the next match: they are not to be picked as impostors. */
    Set<UUID> forcedCrew() {
        Set<UUID> out = new HashSet<>();
        forcedRoles.forEach((id, role) -> {
            if (role.side() == Role.CREWMATE) {
                out.add(id);
            }
        });
        return out;
    }

    /** Deals the roles. The sides have been chosen by now. */
    void assign() {
        GameManager game = plugin.game();
        Settings settings = settings();
        List<PlayerData> all = new ArrayList<>(game.participants());
        Collections.shuffle(all);
        Set<SpecialRole> used = EnumSet.noneOf(SpecialRole.class);
        if (kept != null) {
            Map<UUID, SpecialRole> same = kept;
            kept = null;
            for (PlayerData pd : all) {
                pd.special = same.get(pd.id);
                pd.abilityReadyAt = 0;
                pd.abilityUses = 0;
            }
            forcedRoles.clear();
            return;
        }
        // What an admin asked for comes first, and does not care what is switched off.
        for (PlayerData pd : all) {
            pd.special = null;
            pd.abilityReadyAt = 0;
            pd.abilityUses = 0;
            SpecialRole forced = forcedRoles.get(pd.id);
            if (forced != null && forced != SpecialRole.TRAITOR && forced.side() == pd.role) {
                pd.special = forced;
                used.add(forced);
            }
        }
        forcedRoles.clear();
        if (!settings.rolesEnabled) {
            return;
        }
        ThreadLocalRandom random = ThreadLocalRandom.current();

        List<SpecialRole> evil = new ArrayList<>();
        for (SpecialRole role : List.of(SpecialRole.JANITOR, SpecialRole.SNIPER, SpecialRole.WRAITH, SpecialRole.UNDERDOG, SpecialRole.MORPHLING, SpecialRole.POISONER)) {
            // An Underdog with no partner to outlive would have a role that does nothing.
            if (enabled(role) && !(role == SpecialRole.UNDERDOG && game.impostors().size() < 2)) {
                evil.add(role);
            }
        }
        for (PlayerData pd : all) {
            if (!pd.isImpostor() || pd.special != null || evil.isEmpty() || random.nextInt(100) >= settings.impostorRoleChance) {
                continue;
            }
            List<SpecialRole> fresh = new ArrayList<>(evil);
            fresh.removeAll(used);
            List<SpecialRole> from = fresh.isEmpty() ? evil : fresh;
            pd.special = from.get(random.nextInt(from.size()));
            used.add(pd.special);
        }

        List<PlayerData> crew = new ArrayList<>();
        for (PlayerData pd : all) {
            if (!pd.isImpostor() && pd.special == null) {
                crew.add(pd);
            }
        }
        // The Protector first: every match has one, and it is one of the crew roles the match is given.
        int others = settings.crewRolesPerMatch;
        if (enabled(SpecialRole.PROTECTOR) && !used.contains(SpecialRole.PROTECTOR) && !crew.isEmpty()) {
            crew.remove(0).special = SpecialRole.PROTECTOR;
            others--;
        }
        List<SpecialRole> good = new ArrayList<>();
        for (SpecialRole role : List.of(SpecialRole.SHERIFF, SpecialRole.TRACKER, SpecialRole.MAYOR, SpecialRole.ENGINEER, SpecialRole.SEER)) {
            if (enabled(role) && !used.contains(role)) {
                good.add(role);
            }
        }
        Collections.shuffle(good);
        for (int i = 0; i < Math.min(others, good.size()) && !crew.isEmpty(); i++) {
            crew.remove(0).special = good.get(i);
        }
        if (enabled(SpecialRole.JESTER) && !used.contains(SpecialRole.JESTER) && all.size() >= settings.jesterMinPlayers && !crew.isEmpty()) {
            crew.remove(0).special = SpecialRole.JESTER;
        }
    }

    /** How many impostors the match began with, and the roles that were dealt, for {@link #matchSummary()}. */
    private int startImpostors;
    private List<String> startRoles = List.of();

    /** The countdown is over. Everyone hears how many impostors there are and which roles are about, never who has them. */
    void matchBegan() {
        if (fast == null) {
            fast = Bukkit.getScheduler().runTaskTimer(plugin, this::fastTick, FAST_PERIOD, FAST_PERIOD);
        }
        // Kept as they are now: /roles repeats this line, and must not give away what happens later
        // (an impostor voted out, a crewmate turning Traitor).
        startImpostors = plugin.game().impostors().size();
        List<String> names = new ArrayList<>();
        if (settings().rolesAnnounce) {
            for (SpecialRole role : SpecialRole.values()) {
                for (PlayerData pd : plugin.game().participants()) {
                    if (pd.special == role) {
                        names.add(role.display());
                        break;
                    }
                }
            }
        }
        startRoles = names;
        String summary = matchSummary();
        if (summary != null) {
            // "My role" on the tablet shows it again, with the player's own role (/roles and /role too).
            plugin.game().broadcast(Text.prefixed(summary));
        }
    }

    /**
     * What everyone was told when the match began, as MiniMessage: how many impostors there are
     * and which roles are about, never who has them. Null when neither is told.
     */
    public String matchSummary() {
        boolean count = settings().announceImpostors && startImpostors > 0;
        if (!count && startRoles.isEmpty()) {
            return null;
        }
        String impostors = "<gold>This match has <red>" + startImpostors + (startImpostors == 1 ? " impostor" : " impostors") + "</red>.";
        String roles = "<gold>Roles in this match: <white>" + String.join(", ", startRoles) + "</white>.";
        return count && !startRoles.isEmpty() ? impostors + " " + roles : count ? impostors : roles;
    }

    /** /roles, and the end of /role. */
    public void tellMatch(Player player, boolean asked) {
        String summary = plugin.game().isActive() ? matchSummary() : null;
        if (summary != null) {
            player.sendMessage(Text.prefixed(summary));
        } else if (asked) {
            player.sendMessage(Text.prefixed(plugin.game().isActive() ? "<gray>Nothing was announced about this match." : "<gray>No match is running."));
        }
    }

    /** Puts everything back: at the start of a match and when one ends. */
    void reset() {
        startImpostors = 0;
        startRoles = List.of();
        sniperTold.clear();
        sniperFired.clear();
        poisons.reset();
        for (UUID id : new ArrayList<>(walks.keySet())) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) {
                endWalk(player, null);
            }
        }
        walks.clear();
        for (Map.Entry<UUID, Track> entry : tracks.entrySet()) {
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player != null && entry.getValue().bar != null) {
                player.hideBossBar(entry.getValue().bar);
            }
        }
        tracks.clear();
        shields.clear();
        boltKills.clear();
        traitorUsed = false;
        for (Player player : Bukkit.getOnlinePlayers()) {
            strip(player);
            unsize(player);
        }
        if (fast != null) {
            fast.cancel();
            fast = null;
        }
    }

    /** What the player is told about their role, after the lines every crewmate or impostor gets. */
    void describe(Player player, PlayerData pd) {
        if (pd.special != null) {
            player.sendMessage(Text.mm("<gold><bold>You are the " + pd.special.display() + ".</bold></gold> <gray>" + pd.special.description()));
            if (pd.special == SpecialRole.UNDERDOG) {
                player.sendMessage(Text.mm("<gray> - Then it is <white><time></white> instead of <white><usual></white>.",
                        "time", Text.time(settings().underdogCooldown), "usual", Text.time(settings().killCooldown)));
            }
            if (pd.special == SpecialRole.PROTECTOR) {
                player.sendMessage(Text.mm("<gray> - It lasts <white><time></white>, and you can cast it every <white><wait></white>. Everyone is told a guardian angel has acted, never who it is or whom it protects.",
                        "time", Text.time(settings().protectorSeconds), "wait", Text.time(settings().protectorCooldown)));
                player.sendMessage(Text.mm(settings().protectorAlive ? "<gray> - If you are eliminated you keep it: <white>/ability</white> lists the players to protect."
                        : "<gray> - It only works once you are out of the match: <white>/ability</white> then lists the players to protect."));
            }
            if (pd.special == SpecialRole.POISONER) {
                player.sendMessage(Text.mm("<gray> - They fall <white><time></white> after your kill, wherever they are by then. For the last <white><warn></white> they hear their heart and know they are poisoned, never by whom. "
                        + "A meeting called before then: they fall in their seat as it opens.",
                        "time", Text.time(settings().poisonDelay), "warn", Text.time(settings().poisonWarning)));
            }
            if (pd.special == SpecialRole.MAYOR && settings().mayorVotes != 2) {
                player.sendMessage(Text.mm("<gray> - On this server it counts <white><n></white> times.", "n", String.valueOf(settings().mayorVotes)));
            }
            if (pd.special == SpecialRole.ENGINEER) {
                player.sendMessage(Text.mm("<gray> - <white><n></white> " + (settings().engineerUses == 1 ? "fix" : "fixes") + " this match, <white><wait></white> apart. Everyone is told an engineer fixed it, never who.",
                        "n", String.valueOf(settings().engineerUses), "wait", Text.time(settings().engineerCooldown)));
            }
            if (pd.special == SpecialRole.SEER) {
                player.sendMessage(Text.mm("<gray> - <white><n></white> " + (settings().seerUses == 1 ? "look" : "looks") + " this match. The player must be within <white><range></white> blocks and in sight. A Traitor shows as an impostor, a Jester as not one.",
                        "n", String.valueOf(settings().seerUses), "range", String.valueOf((int) Math.round(settings().killRange))));
                if (settings().seerSenseRange > 0) {
                    player.sendMessage(Text.mm("<gray> - Always on: when someone is killed within <white><range></white> blocks of you, you feel which way it was. Never who.",
                            "range", String.valueOf(settings().seerSenseRange)));
                }
            }
            if (pd.special == SpecialRole.MORPHLING && plugin.game().elapsed() < settings().morphUnlock) {
                player.sendMessage(Text.mm("<gray> - It unlocks <white><time></white> into the match.", "time", Text.time(settings().morphUnlock)));
            }
            if (hasButton(pd) || pd.special == SpecialRole.MORPHLING) {
                player.sendMessage(Text.mm("<gray> - Sneak + right-click with the tablet in your hand presses the button without opening it."));
            }
        }
    }

    private boolean hasButton(PlayerData pd) {
        return pd.special == SpecialRole.JANITOR || pd.special == SpecialRole.WRAITH
                || pd.special == SpecialRole.TRACKER || pd.special == SpecialRole.PROTECTOR
                || pd.special == SpecialRole.ENGINEER || pd.special == SpecialRole.SEER;
    }

    /** "Janitor, " for the line that names the impostors when a match ends; "" without a role. */
    String label(PlayerData pd) {
        return pd.special == null ? "" : pd.special.display() + ", ";
    }

    /** Who had the roles that are not the impostors', for the end of the match. */
    List<String> summary() {
        List<String> lines = new ArrayList<>();
        for (PlayerData pd : plugin.game().participants()) {
            if (pd.special != null && !pd.isImpostor()) {
                lines.add("<gray>The " + pd.special.display() + " was <aqua>" + pd.name + "</aqua>.");
            }
        }
        return lines;
    }

    // ------------------------------------------------------------------ ticking

    /** Once per match second while the run is on. */
    void tick() {
        GameManager game = plugin.game();
        poisons.tick();
        if (!game.isRunning()) {
            return;
        }
        for (PlayerData pd : game.participants()) {
            Player player = pd.player();
            if (player == null) {
                continue;
            }
            if (pd.alive && pd.isImpostor() && pd.special == SpecialRole.SNIPER && player.getGameMode() != GameMode.SPECTATOR && !player.isDead()) {
                syncCrossbow(player, pd);
            } else {
                strip(player);
            }
            Track track = tracks.get(pd.id);
            if (track != null && track.target != null && game.elapsed() - track.sampledAt >= settings().trackerUpdate) {
                sample(track);
            }
        }
        for (UUID id : new ArrayList<>(walks.keySet())) {
            Player player = Bukkit.getPlayer(id);
            Walk walk = walks.get(id);
            if (player != null && walk != null && game.elapsed() >= walk.endsAt) {
                endWalk(player, "<gray>You are back in your body.");
            }
        }
        for (Iterator<Map.Entry<UUID, Shield>> it = shields.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Shield> entry = it.next();
            Shield shield = entry.getValue();
            if (game.elapsed() >= shield.endsAt) {
                it.remove();
                Player protector = Bukkit.getPlayer(entry.getKey());
                if (protector != null) {
                    protector.sendActionBar(Text.mm("<gray>Your protection of <white><name></white> has worn off.", "name", shield.name));
                }
            }
        }
        // An eliminated Protector has no tablet to look at: they are told when they can cast again.
        for (PlayerData pd : game.participants()) {
            Player player = pd.player();
            if (!pd.alive && pd.special == SpecialRole.PROTECTOR && player != null && pd.abilityReadyAt > 0 && game.elapsed() == pd.abilityReadyAt) {
                player.sendActionBar(Text.mm("<aqua>Your protection is ready: <white>/ability"));
                player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 0.5f, 1.2f);
            }
        }
    }

    private void fastTick() {
        GameManager game = plugin.game();
        if (!game.isRunning()) {
            return;
        }
        for (UUID id : new ArrayList<>(walks.keySet())) {
            Player player = Bukkit.getPlayer(id);
            Walk walk = walks.get(id);
            if (player == null || walk == null) {
                continue;
            }
            if (player.getWorld() != walk.origin.getWorld() || player.getLocation().distance(walk.origin) > settings().wraithRange) {
                endWalk(player, "<red>You strayed too far from your body.");
            } else {
                player.sendActionBar(Text.mm("<dark_purple>Unseen: <white><time></white> <gray>left, <white><far></white> of <white><max></white> blocks from your body",
                        "time", Text.time(Math.max(0, walk.endsAt - game.elapsed())),
                        "far", String.valueOf(Math.round(player.getLocation().distance(walk.origin))), "max", String.valueOf((int) settings().wraithRange)));
            }
        }
        for (Map.Entry<UUID, Track> entry : tracks.entrySet()) {
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player != null && entry.getValue().bar != null) {
                entry.getValue().bar.name(trackLine(player, entry.getValue()));
            }
        }
    }

    // ------------------------------------------------------------------ what the other managers ask

    /** The wait after this impostor's kill. */
    int killCooldown(PlayerData pd) {
        return lastStanding(pd) ? settings().underdogCooldown : settings().killCooldown;
    }

    private boolean lastStanding(PlayerData pd) {
        GameManager game = plugin.game();
        return pd.special == SpecialRole.UNDERDOG && pd.alive && game.livingImpostors().size() == 1 && game.impostors().size() > 1;
    }

    /** A kill has just been made by this player, however it was done. */
    void afterKill(Player killer) {
        if (walks.containsKey(killer.getUniqueId())) {
            endWalk(killer, "<gray>You are back in your body.");
        }
        // A Janitor who right-clicks the body the ordinary way reports their own kill. Said at the
        // moment it matters, because the line from the start of the match is long forgotten by then.
        PlayerData pd = plugin.game().get(killer);
        if (pd != null && pd.alive && pd.special == SpecialRole.JANITOR) {
            int wait = pd.abilityReadyAt - plugin.game().elapsed();
            killer.sendMessage(Text.prefixed("<gold>Janitor: <white>sneak + right-click</white> <gray>the body to make it disappear"
                    + (wait > 0 ? " <gray>(ready in <white>" + Text.time(wait) + "</white>)" : "")
                    + "<gray>. <red>A right-click without sneaking reports it."));
            killer.showTitle(Title.title(Component.empty(), Text.mm(wait > 0 ? "<gold>Clean-up ready in <white>" + Text.time(wait)
                    : "<gold>Sneak + right-click <gray>the body to clean it up"),
                    Title.Times.times(Duration.ofMillis(200), Duration.ofSeconds(4), Duration.ofMillis(600))));
        }
    }

    /** A meeting is about to seat everyone: nobody is out of their body for that. */
    void beforeMeeting() {
        for (UUID id : new ArrayList<>(walks.keySet())) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) {
                endWalk(player, null);
            }
        }
    }

    /** This player has just left the living, and is about to be made a ghost. */
    void onEliminated(PlayerData pd) {
        poisons.forget(pd.id);
        Player player = pd.player();
        if (player != null) {
            endWalk(player, null);
            strip(player);
            clearTrack(pd.id, player);
        }
        // A protection on this player has nobody left to keep. The Protector's own stays: they go on as a ghost.
        shields.values().removeIf(shield -> shield.target.equals(pd.id));
        if (pd.special == SpecialRole.PROTECTOR && !pd.isImpostor() && player != null) {
            player.sendMessage(Text.prefixed("<aqua>You are out of the match, but still the Protector. <white>/ability</white> <gray>lists the players you can protect; "
                    + "while you are watching one of them, it protects that player."));
        }
        if (pd.isImpostor()) {
            for (PlayerData other : plugin.game().livingImpostors()) {
                Player last = other.player();
                if (lastStanding(other) && last != null) {
                    other.killReadyAt = Math.min(other.killReadyAt, plugin.game().elapsed() + settings().underdogCooldown);
                    last.sendMessage(Text.prefixed("<gold>You are the last impostor. <gray>Your kill cooldown is now <white><time></white>.",
                            "time", Text.time(settings().underdogCooldown)));
                }
            }
        }
    }

    /** The Sheriff fired at this player, who was in reach and in sight. */
    void sheriffShot(Player sheriff, PlayerData pd, Player target) {
        GameManager game = plugin.game();
        PlayerData shot = game.get(target);
        pd.killReadyAt = game.elapsed() + settings().sheriffCooldown;
        boolean guilty = shot.isImpostor() || shot.special == SpecialRole.JESTER;
        if (settings().killLogAttempts) {
            plugin.getLogger().info("Sheriff " + plugin.disguises().realName(sheriff) + " shot " + shot.name + ": " + (guilty ? "hit" : "a crewmate, so both die"));
        }
        // A protection stops the shot on anyone. It saves the crewmate of a misfire, not the Sheriff.
        boolean saved = blocked(sheriff, shot);
        if (guilty && saved) {
            plugin.kills().answered(sheriff);
            sheriff.sendActionBar(Text.mm("<red><name> is protected. <gray>Your shot did nothing. Next in <time>.", "name", shot.name,
                    "time", Text.time(settings().sheriffCooldown)));
            sheriff.sendMessage(Text.prefixed("<red>Your shot at <name> was stopped by a Protector.", "name", shot.name));
            return;
        }
        if (guilty) {
            Location where = target.getLocation();
            plugin.bodies().spawn(target, where);
            sheriff.sendMessage(Text.prefixed(shot.isImpostor() ? "<green>You shot <name>. <gray>They were an impostor."
                    : "<green>You shot <name>. <gray>They were the Jester, and no friend of the crew.", "name", shot.name));
            Sfx.KILL.play(plugin, sheriff);
            game.eliminate(shot, Cause.KILLED, where);
        } else {
            // A misfire: the crewmate falls, and the Sheriff with them.
            Location at = target.getLocation();
            Location where = sheriff.getLocation();
            sheriff.sendMessage(Text.prefixed(saved
                    ? "<red><name> was innocent, and a Protector saved them. <gray>Your shot turned on you."
                    : "<red><name> was innocent. <gray>Your shot killed them, and you with them.", "name", shot.name));
            game.atOnce(() -> {
                if (!saved) {
                    plugin.bodies().spawn(target, at);
                    game.eliminate(shot, Cause.KILLED, at);
                }
                plugin.bodies().spawn(sheriff, where);
                game.eliminate(pd, Cause.KILLED, where);
            });
        }
    }

    /**
     * No impostor is left. If it is early enough and the crew is large enough, one of them turns,
     * once per match. True when that happened, and the match goes on.
     */
    boolean turnTraitor() {
        GameManager game = plugin.game();
        Settings settings = settings();
        if (traitorUsed || !enabled(SpecialRole.TRAITOR) || game.impostors().isEmpty()
                || game.elapsed() >= settings.traitorUntil || game.livingCrew().size() < settings.traitorMinCrew) {
            return false;
        }
        List<PlayerData> plain = new ArrayList<>();
        List<PlayerData> any = new ArrayList<>();
        for (PlayerData pd : game.livingCrew()) {
            if (pd.online() && pd.special != SpecialRole.JESTER) {
                any.add(pd);
                if (pd.special == null) {
                    plain.add(pd);
                }
            }
        }
        List<PlayerData> from = plain.isEmpty() ? any : plain;
        if (from.isEmpty()) {
            return false;
        }
        makeTraitor(from.get(ThreadLocalRandom.current().nextInt(from.size())), true);
        return true;
    }

    private void makeTraitor(PlayerData pd, boolean announce) {
        GameManager game = plugin.game();
        Player player = pd.player();
        traitorUsed = true;
        clearTrack(pd.id, player);
        shields.remove(pd.id);
        pd.role = Role.IMPOSTOR;
        pd.special = SpecialRole.TRAITOR;
        pd.killReadyAt = game.elapsed() + settings().traitorGrace;
        pd.abilityReadyAt = 0;
        game.traitorTurned();
        plugin.getLogger().info(pd.name + " has turned traitor.");
        if (player != null) {
            player.showTitle(Title.title(Text.mm("<red><bold>TRAITOR"), Text.mm("<gray>The impostors are gone. You take their place."),
                    Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(4), Duration.ofMillis(700))));
            Sfx.ROLE_IMPOSTOR.play(plugin, player);
            game.showRole(player, pd, false);
        }
        if (announce && settings().traitorAnnounce) {
            game.broadcast(Text.prefixed("<red>The impostors are gone, but the match is not over: <white>one of the crew has turned traitor."));
        }
        plugin.hud().update();
    }

    // ------------------------------------------------------------------ Janitor

    /** Sneak and right-click on a body, or /ability beside one (body is null then). */
    public void clean(Player player, Body body) {
        GameManager game = plugin.game();
        PlayerData pd = game.get(player);
        if (pd == null || !pd.alive || !pd.isImpostor() || pd.special != SpecialRole.JANITOR || !game.isRunning()
                || player.isDead() || player.getGameMode() == GameMode.SPECTATOR) {
            return;
        }
        if (game.elapsed() < pd.abilityReadyAt) {
            refuse(player, "<red>You can clean again in <time>.", "time", Text.time(pd.abilityReadyAt - game.elapsed()));
            return;
        }
        Body found = body != null ? body : plugin.bodies().nearest(player.getLocation(), settings().reportRange);
        if (found == null) {
            refuse(player, "<red>No body within reach.");
            return;
        }
        plugin.bodies().remove(found);
        pd.abilityReadyAt = game.elapsed() + settings().janitorCooldown;
        player.sendActionBar(Text.mm("<red>You cleaned up <name>'s body. <gray>Again in <time>.", "name", found.name, "time", Text.time(settings().janitorCooldown)));
        player.sendMessage(Text.prefixed("<red>You cleaned up <name>'s body. <gray>Nobody will find it; they are missed at the next meeting.", "name", found.name));
        player.playSound(player.getLocation(), Sound.ITEM_BRUSH_BRUSHING_GENERIC, 0.5f, 0.8f);
        if (settings().killLogAttempts) {
            plugin.getLogger().info("Janitor " + plugin.disguises().realName(player) + " cleaned up " + found.name + "'s body");
        }
    }

    /** Whether a click on a body by this player is the Janitor's, not a report. */
    public boolean cleans(Player player) {
        PlayerData pd = plugin.game().get(player);
        return pd != null && pd.alive && pd.isImpostor() && pd.special == SpecialRole.JANITOR && player.isSneaking();
    }

    private void refuse(Player player, String message, String... placeholders) {
        player.sendActionBar(Text.mm(message, placeholders));
        player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.5f, 0.6f);
    }

    // ------------------------------------------------------------------ Wraith

    private void startWalk(Player player, PlayerData pd) {
        GameManager game = plugin.game();
        if (!game.isRunning() || player.isDead() || player.getGameMode() == GameMode.SPECTATOR) {
            refuse(player, "<red>You cannot leave your body right now.");
            return;
        }
        if (game.elapsed() < pd.abilityReadyAt) {
            refuse(player, "<red>You can leave your body again in <time>.", "time", Text.time(pd.abilityReadyAt - game.elapsed()));
            return;
        }
        player.leaveVehicle();
        Walk walk = new Walk();
        walk.origin = player.getLocation();
        walk.endsAt = game.elapsed() + settings().wraithSeconds;
        walk.decoy = plugin.bodies().spawnDecoy(player, walk.origin).getUniqueId();
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other != player) {
                other.hidePlayer(plugin, player);
            }
        }
        player.setCollidable(false);
        walks.put(player.getUniqueId(), walk);
        // On the locator bar the body stays where it is, and the Wraith is gone from it.
        if (Bukkit.getEntity(walk.decoy) instanceof org.bukkit.entity.LivingEntity body) {
            plugin.faces().leftBody(player, body);
        }
        player.sendMessage(Text.prefixed("<dark_purple>You have left your body. <gray>Nobody sees you for <white><time></white>. Kill, or type <white>/ability</white>, to go back early. Stay within <white><range></white> blocks.",
                "time", Text.time(settings().wraithSeconds), "range", String.valueOf((int) settings().wraithRange)));
        if (settings().killLogAttempts) {
            plugin.getLogger().info("Wraith " + plugin.disguises().realName(player) + " left their body");
        }
    }

    /** Puts a Wraith back where their body stands. message is MiniMessage for above the hotbar, or null. */
    private void endWalk(Player player, String message) {
        Walk walk = walks.remove(player.getUniqueId());
        if (walk == null) {
            return;
        }
        GameManager game = plugin.game();
        Location back = walk.origin;
        back.getChunk();
        Entity decoy = Bukkit.getEntity(walk.decoy);
        if (decoy != null) {
            // The body may have dropped to the ground since it was left in the air.
            back = decoy.getLocation();
            back.setYaw(walk.origin.getYaw());
            back.setPitch(walk.origin.getPitch());
            decoy.remove();
        }
        if (!player.isDead()) {
            Teleports.go(plugin, player, back);
        }
        player.setCollidable(true);
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other == player) {
                continue;
            }
            other.showPlayer(plugin, player);
            // Players stay off each other's player list during a match, so a death does not show there.
            if (settings().hideTabList && game.isActive() && game.isLiving(other.getUniqueId()) && game.get(player) != null) {
                other.unlistPlayer(player);
            }
        }
        plugin.faces().refresh(player);
        PlayerData pd = game.get(player);
        if (pd != null) {
            pd.abilityReadyAt = game.elapsed() + settings().wraithCooldown;
        }
        if (message != null) {
            player.sendActionBar(Text.mm(message));
        }
    }

    // ------------------------------------------------------------------ Sniper

    /** True for a Wraith who is walking unseen, away from the body they left. */
    public boolean outOfBody(Player player) {
        return walks.containsKey(player.getUniqueId());
    }

    public boolean isRoleItem(ItemStack item) {
        return item != null && item.getType() == Material.CROSSBOW && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(crossbowKey, PersistentDataType.BYTE);
    }

    private ItemStack crossbow() {
        ItemStack item = new ItemStack(Material.CROSSBOW);
        item.editMeta(meta -> {
            meta.displayName(Component.text("Sniper's Crossbow", NamedTextColor.RED).decoration(TextDecoration.ITALIC, false));
            meta.lore(List.of(Component.text("Loads itself when your kill is ready.", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                    Component.text("One bolt, one crewmate, any distance.", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)));
            meta.setUnbreakable(true);
            meta.getPersistentDataContainer().set(crossbowKey, PersistentDataType.BYTE, (byte) 1);
        });
        return item;
    }

    /** The Sniper carries the crossbow, and it is loaded exactly when their kill is ready. */
    private void syncCrossbow(Player player, PlayerData pd) {
        PlayerInventory inventory = player.getInventory();
        int slot = -1;
        for (int i = 0; i < inventory.getSize(); i++) {
            if (isRoleItem(inventory.getItem(i))) {
                slot = i;
                break;
            }
        }
        if (slot < 0) {
            if (isRoleItem(player.getItemOnCursor()) || !inventory.addItem(crossbow()).isEmpty()) {
                return;
            }
            for (int i = 0; i < inventory.getSize(); i++) {
                if (isRoleItem(inventory.getItem(i))) {
                    slot = i;
                    break;
                }
            }
            if (slot < 0) {
                return;
            }
        }
        boolean ready = plugin.game().elapsed() >= pd.killReadyAt;
        ItemStack item = inventory.getItem(slot);
        if (item.getItemMeta() instanceof CrossbowMeta meta && meta.hasChargedProjectiles() != ready) {
            meta.setChargedProjectiles(ready ? List.of(new ItemStack(Material.ARROW)) : List.of());
            item.setItemMeta(meta);
            inventory.setItem(slot, item);
            if (ready) {
                crossbowLoaded(player);
            }
        }
    }

    /**
     * The crossbow has just loaded. Until the Sniper has fired it once this is said where it
     * cannot be missed, with how to shoot: in a whole evening of matches no Sniper fired a bolt.
     * After that a line above the hotbar is enough.
     */
    private void crossbowLoaded(Player player) {
        if (sniperFired.contains(player.getUniqueId())) {
            player.sendActionBar(Text.mm("<red>Your crossbow is loaded."));
            return;
        }
        boolean inHand = isRoleItem(player.getInventory().getItemInMainHand());
        player.showTitle(Title.title(Component.empty(), Text.mm(inHand ? "<red>Crossbow loaded: <white>right-click</white> to shoot"
                : "<red>Crossbow loaded: <white>hold it and right-click</white> to shoot"),
                Title.Times.times(Duration.ofMillis(200), Duration.ofSeconds(4), Duration.ofMillis(600))));
        player.playSound(player.getLocation(), Sound.ITEM_CROSSBOW_LOADING_END, 0.8f, 1f);
        if (sniperTold.add(player.getUniqueId())) {
            player.sendMessage(Text.prefixed("<gold>Sniper: <gray>your crossbow is loaded. <white>Hold it and right-click</white> <gray>to shoot: "
                    + "the bolt kills a crewmate at any distance. It loads again whenever your kill is ready."));
        }
    }

    /** Takes the Sniper's crossbow away from someone who should not have it (any more). */
    private void strip(Player player) {
        PlayerInventory inventory = player.getInventory();
        for (int i = 0; i < inventory.getSize(); i++) {
            if (isRoleItem(inventory.getItem(i))) {
                inventory.setItem(i, null);
            }
        }
        if (isRoleItem(player.getItemOnCursor())) {
            player.setItemOnCursor(null);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onLoad(EntityLoadCrossbowEvent event) {
        // It loads itself; arrows of the player's own do not go in.
        if (isRoleItem(event.getCrossbow())) {
            event.setCancelled(true);
        }
    }

    /**
     * The advancements a crossbow and its bolt earn. The game tells everyone who got one, and
     * "Ol' Betsy" in the chat a moment after a bolt flew names the Sniper.
     */
    private static final Set<String> SHOOTING_ADVANCEMENTS = Set.of("adventure/ol_betsy", "adventure/shoot_arrow",
            "adventure/whos_the_pillager_now", "adventure/two_birds_one_arrow", "adventure/arbalistic", "adventure/sniper_duel",
            "adventure/bullseye");

    /** A Sniper earns none of them while the match is on: not the entry in the chat, and not the progress either. */
    @EventHandler(ignoreCancelled = true)
    public void onShootingAdvancement(com.destroystokyo.paper.event.player.PlayerAdvancementCriterionGrantEvent event) {
        NamespacedKey key = event.getAdvancement().getKey();
        if (!key.getNamespace().equals(NamespacedKey.MINECRAFT) || !SHOOTING_ADVANCEMENTS.contains(key.getKey()) || !plugin.game().isActive()) {
            return;
        }
        PlayerData pd = plugin.game().get(event.getPlayer());
        if (pd != null && pd.isImpostor() && pd.special == SpecialRole.SNIPER) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onShoot(EntityShootBowEvent event) {
        if (!isRoleItem(event.getBow())) {
            return;
        }
        GameManager game = plugin.game();
        PlayerData pd = event.getEntity() instanceof Player player ? game.get(player) : null;
        if (pd == null || !pd.alive || !pd.isImpostor() || pd.special != SpecialRole.SNIPER || !game.isRunning() || game.elapsed() < pd.killReadyAt) {
            event.setCancelled(true);
            return;
        }
        Player sniper = (Player) event.getEntity();
        event.setConsumeItem(false);
        Entity bolt = event.getProjectile();
        bolt.getPersistentDataContainer().set(boltKey, PersistentDataType.BYTE, (byte) 1);
        if (bolt instanceof AbstractArrow arrow) {
            arrow.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
        }
        pd.killReadyAt = game.elapsed() + settings().sniperCooldown;
        sniperFired.add(sniper.getUniqueId());
        plugin.kills().answered(sniper);
        sniper.sendActionBar(Text.mm("<red>Bolt away. <gray>The next one loads in <time>.", "time", Text.time(settings().sniperCooldown)));
        if (settings().killLogAttempts) {
            plugin.getLogger().info("Sniper " + plugin.disguises().realName(sniper) + " fired a bolt");
        }
    }

    @EventHandler
    public void onBoltHit(ProjectileHitEvent event) {
        Projectile bolt = event.getEntity();
        if (!bolt.getPersistentDataContainer().has(boltKey, PersistentDataType.BYTE) || !(event.getHitEntity() instanceof Player target)) {
            return;
        }
        // Through players it goes on flying: nobody is hurt or pushed by it, and it may meet a second one.
        event.setCancelled(true);
        GameManager game = plugin.game();
        if (!(bolt.getShooter() instanceof Player sniper) || sniper == target) {
            return;
        }
        PlayerData pd = game.get(sniper);
        PlayerData victim = game.get(target);
        if (pd == null || victim == null || !pd.alive || !pd.isImpostor() || !game.isRunning() || !victim.alive || victim.isImpostor()
                || target.isDead() || target.getGameMode() == GameMode.SPECTATOR) {
            return;
        }
        if (blocked(sniper, victim)) {
            bolt.remove();
            plugin.kills().answered(sniper);
            sniper.sendActionBar(Text.mm("<red><name> is protected. <gray>Your bolt did nothing.", "name", victim.name));
            sniper.sendMessage(Text.prefixed("<red>Your bolt at <name> was stopped by a Protector.", "name", victim.name));
            return;
        }
        int kills = boltKills.merge(bolt.getUniqueId(), 1, Integer::sum);
        plugin.kills().strike(sniper, pd, target, "sniped");
        if (kills >= (settings().sniperPierce ? 2 : 1)) {
            bolt.remove();
        }
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        // An ordinary death: the crossbow is not among the drops, and comes back by itself.
        event.getDrops().removeIf(this::isRoleItem);
        if (walks.containsKey(event.getPlayer().getUniqueId())) {
            endWalk(event.getPlayer(), null);
        }
    }

    // ------------------------------------------------------------------ a Wraith out of their body

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player && walks.containsKey(player.getUniqueId())
                && event.getCause() != EntityDamageEvent.DamageCause.KILL && event.getCause() != EntityDamageEvent.DamageCause.VOID) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onAttack(EntityDamageByEntityEvent event) {
        Entity damager = event.getDamager();
        Player attacker = damager instanceof Player direct ? direct
                : damager instanceof Projectile projectile && projectile.getShooter() instanceof Player shooter ? shooter : null;
        if (attacker != null && walks.containsKey(attacker.getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onTarget(EntityTargetLivingEntityEvent event) {
        if (event.getTarget() instanceof Player player && walks.containsKey(player.getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        if (walks.containsKey(event.getPlayer().getUniqueId())) {
            endWalk(event.getPlayer(), "<red>You strayed too far from your body.");
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onQuit(PlayerQuitEvent event) {
        endWalk(event.getPlayer(), null);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        unsize(player);
        for (UUID id : walks.keySet()) {
            Player unseen = Bukkit.getPlayer(id);
            if (unseen != null && unseen != player) {
                player.hidePlayer(plugin, unseen);
            }
        }
        Track track = tracks.get(player.getUniqueId());
        if (track != null && track.bar != null) {
            player.showBossBar(track.bar);
        }
    }

    // ------------------------------------------------------------------ Tracker

    public void track(Player player, String[] args) {
        GameManager game = plugin.game();
        PlayerData pd = game.get(player);
        if (pd == null || !pd.alive || pd.special != SpecialRole.TRACKER || !game.isActive()) {
            player.sendMessage(Text.prefixed("<red>Only the Tracker can do that."));
            return;
        }
        Track current = tracks.get(pd.id);
        if (current != null && current.target != null && game.elapsed() < current.switchReadyAt) {
            String wait = Text.time(current.switchReadyAt - game.elapsed());
            refuse(player, "<red>You can pick someone else in <time>.", "time", wait);
            player.sendMessage(Text.prefixed("<red>You can pick someone else in <time>.", "time", wait));
            return;
        }
        if (args.length == 0) {
            pick(player, pd, "<dark_aqua>Track...", List.of("<gray>An arrow at the top of your screen", "<gray>points to this player."),
                    target -> track(player, new String[]{target.name}));
            return;
        }
        PlayerData target = named(player, pd, args[0]);
        if (target == null) {
            return;
        }
        Track track = tracks.computeIfAbsent(pd.id, id -> new Track());
        track.target = target.id;
        track.name = target.name;
        track.seen = null;
        track.switchReadyAt = game.elapsed() + settings().trackerSwitch;
        sample(track);
        if (track.bar == null) {
            track.bar = BossBar.bossBar(Component.empty(), 1f, BossBar.Color.BLUE, BossBar.Overlay.PROGRESS);
            player.showBossBar(track.bar);
        }
        track.bar.name(trackLine(player, track));
        plugin.getLogger().info("Tracker " + pd.name + " tracks " + target.name);
        player.sendMessage(Text.prefixed("<aqua>You are tracking <white><name></white>. <gray>The arrow at the top of your screen shows where they were a few seconds ago.",
                "name", target.name));
    }

    /** Looks where the target is. A target who has died stays where they were last seen, and nothing says so. */
    private void sample(Track track) {
        GameManager game = plugin.game();
        track.sampledAt = game.elapsed();
        PlayerData target = game.get(track.target);
        Player player = target == null ? null : target.player();
        if (target != null && target.alive && player != null && !player.isDead() && player.getGameMode() != GameMode.SPECTATOR
                && !walks.containsKey(player.getUniqueId())) {
            track.seen = player.getLocation();
        }
    }

    private Component trackLine(Player tracker, Track track) {
        if (track.seen == null || track.seen.getWorld() == null) {
            return Text.mm("<aqua>Tracking <white><name></white> <dark_gray>| <gray>not seen yet", "name", track.name);
        }
        Location here = tracker.getLocation();
        if (track.seen.getWorld() != here.getWorld()) {
            String where = switch (track.seen.getWorld().getEnvironment()) {
                case NETHER -> "the Nether";
                case THE_END -> "the End";
                default -> "the Overworld";
            };
            return Text.mm("<aqua>Tracking <white><name></white> <dark_gray>| <gray>in <where>", "name", track.name, "where", where);
        }
        double dx = track.seen.getX() - here.getX();
        double dz = track.seen.getZ() - here.getZ();
        // The game's yaw: 0 looks south (+z) and grows turning right.
        double bearing = Math.toDegrees(Math.atan2(-dx, dz));
        double turn = ((bearing - here.getYaw()) % 360 + 540) % 360 - 180;
        char arrow = ARROWS.charAt(Math.floorMod((int) Math.round(turn / 45.0), 8));
        return Text.mm("<aqua>Tracking <white><name></white> <dark_gray>| <yellow><arrow></yellow> <white><far></white> <gray>blocks",
                "name", track.name, "arrow", String.valueOf(arrow), "far", String.valueOf(Math.round(Math.sqrt(dx * dx + dz * dz))));
    }

    private void clearTrack(UUID id, Player player) {
        Track track = tracks.remove(id);
        if (track != null && track.bar != null && player != null) {
            player.hideBossBar(track.bar);
        }
    }

    // ------------------------------------------------------------------ Protector

    /**
     * /ability for the Protector, alive or eliminated. With a name, that player is protected.
     * Without one, a living Protector gets the screen of heads; an eliminated one protects the
     * player they are watching, or gets the names in chat, because a ghost cannot click in a menu.
     */
    public void protect(Player player, String[] args) {
        GameManager game = plugin.game();
        Settings settings = settings();
        PlayerData pd = game.get(player);
        if (pd == null || pd.isImpostor() || pd.special != SpecialRole.PROTECTOR || !game.isActive()) {
            player.sendMessage(Text.prefixed("<red>Only the Protector can do that."));
            return;
        }
        boolean ghost = !pd.alive;
        String refusal = protectRefusal(pd);
        if (refusal != null) {
            refuse(player, refusal);
            if (ghost) {
                player.sendMessage(Text.prefixed(refusal));
            }
            return;
        }
        PlayerData target;
        if (args.length > 0) {
            target = named(player, pd, args[0]);
            if (target == null) {
                return;
            }
            // A ghost knows who is dead, so for them a name has to be a living player's.
            if (ghost && !target.alive) {
                player.sendMessage(Text.prefixed("<red><name> is out of the match.", "name", target.name));
                return;
            }
        } else if (!ghost) {
            pick(player, pd, "<dark_aqua>Protect...", List.of("<gray>The next kill aimed at this player fails,", "<gray>for " + Text.time(settings.protectorSeconds) + "."),
                    chosen -> protect(player, new String[]{chosen.name}));
            return;
        } else {
            PlayerData watched = player.getSpectatorTarget() instanceof Player other ? game.get(other) : null;
            if (watched == null || !watched.alive || watched == pd) {
                ghostList(player, pd);
                return;
            }
            target = watched;
        }
        Shield shield = new Shield();
        shield.target = target.id;
        shield.name = target.name;
        shield.endsAt = game.elapsed() + settings.protectorSeconds;
        shields.put(pd.id, shield);
        pd.abilityReadyAt = game.elapsed() + settings.protectorCooldown;
        plugin.kills().answered(player);
        player.sendActionBar(Text.mm("<aqua>You are protecting <white><name></white> for <white><time></white>.", "name", target.name,
                "time", Text.time(settings.protectorSeconds)));
        player.sendMessage(Text.prefixed("<aqua>You are protecting <white><name></white> for <white><time></white>. <gray>You can protect again in <wait>.",
                "name", target.name, "time", Text.time(settings.protectorSeconds), "wait", Text.time(settings.protectorCooldown)));
        if (settings.killLogAttempts) {
            plugin.getLogger().info("Protector " + pd.name + (ghost ? " (eliminated)" : "") + " protects " + target.name);
        }
        if (settings.protectorAnnounce) {
            // Everyone hears that it happened. Not who cast it, and not on whom.
            String line = "<aqua>A guardian angel has cast a protection on someone.";
            for (Player online : plugin.game().audience()) {
                if (!settings.notices.equals("chat")) {
                    plugin.hud().notice(online, Text.mm(line), 6);
                }
                if (!settings.notices.equals("screen")) {
                    online.sendMessage(Text.prefixed(line));
                }
                online.playSound(online.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 0.4f, 1.6f);
            }
        } else {
            player.playSound(player.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 0.4f, 1.6f);
        }
    }

    /** Why this Protector cannot cast right now (MiniMessage), or null when they can. */
    private String protectRefusal(PlayerData pd) {
        GameManager game = plugin.game();
        if (pd.alive && !settings().protectorAlive) {
            return "<yellow>Your protection works once you are out of the match.";
        }
        if (!game.isRunning()) {
            return "<yellow>Not during a meeting.";
        }
        if (game.elapsed() < pd.abilityReadyAt) {
            return "<yellow>You can protect again in " + Text.time(pd.abilityReadyAt - game.elapsed()) + ".";
        }
        return null;
    }

    /** The living players as buttons in chat, for a Protector who has been eliminated. */
    private void ghostList(Player player, PlayerData pd) {
        Component line = Text.prefixed("<gray>Protect: ");
        boolean any = false;
        for (PlayerData other : pickable(pd)) {
            if (!other.alive) {
                continue;
            }
            any = true;
            line = line.append(Component.text("[" + other.name + "]", NamedTextColor.AQUA)
                    .clickEvent(ClickEvent.runCommand("/ability " + other.name))
                    .hoverEvent(HoverEvent.showText(Component.text("Protect " + other.name, NamedTextColor.GRAY))))
                    .append(Component.space());
        }
        player.sendMessage(any ? line : Text.prefixed("<gray>There is nobody left to protect."));
    }


    /**
     * A kill is about to land on this player. True when a Protector's protection stops it; the
     * protection is used up, and the Protector and the player it saved are told.
     */
    boolean blocked(Player killer, PlayerData victim) {
        GameManager game = plugin.game();
        for (Iterator<Map.Entry<UUID, Shield>> it = shields.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Shield> entry = it.next();
            if (!entry.getValue().target.equals(victim.id)) {
                continue;
            }
            it.remove();
            PlayerData protector = game.get(entry.getKey());
            Player guard = protector == null ? null : protector.player();
            if (guard != null) {
                guard.sendMessage(Text.prefixed("<aqua>Your protection saved <white><name></white> from a kill.", "name", victim.name));
                guard.playSound(guard.getLocation(), Sound.ITEM_SHIELD_BLOCK, 1f, 1f);
            }
            Player saved = victim.player();
            if (saved != null) {
                saved.sendMessage(Text.prefixed("<aqua>Someone just tried to kill you. <gray>A guardian angel's protection stopped it, and is gone now."));
                saved.playSound(saved.getLocation(), Sound.ITEM_SHIELD_BLOCK, 1f, 1f);
            }
            killer.playSound(killer.getLocation(), Sound.ITEM_SHIELD_BLOCK, 1f, 0.8f);
            if (settings().killLogAttempts) {
                plugin.getLogger().info("Kill by " + plugin.disguises().realName(killer) + " failed: " + victim.name + " was protected"
                        + (protector != null ? " by " + protector.name : ""));
            }
            return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ picking a player

    /** Everyone this player may point an ability at. Someone whose death nobody knows of yet is still among them. */
    private List<PlayerData> pickable(PlayerData pd) {
        List<PlayerData> out = new ArrayList<>();
        for (PlayerData other : plugin.game().participants()) {
            if (other != pd && (other.alive || !other.deathPublic)) {
                out.add(other);
            }
        }
        out.sort(Comparator.comparing(other -> other.name.toLowerCase(Locale.ROOT)));
        return out;
    }

    /** The player of that name an ability may be pointed at, or null after telling why not. */
    private PlayerData named(Player player, PlayerData pd, String name) {
        for (PlayerData other : plugin.game().participants()) {
            if (other != pd && other.name.equalsIgnoreCase(name)) {
                if (!other.alive && other.deathPublic) {
                    player.sendMessage(Text.prefixed("<red><name> is out of the match.", "name", other.name));
                    return null;
                }
                return other;
            }
        }
        player.sendMessage(Text.prefixed("<red>No other player named '<name>' is in this match.", "name", name));
        return null;
    }

    /** Opens a screen with the head of everyone the ability may be pointed at; a click hands that player on. */
    private void pick(Player player, PlayerData pd, String title, List<String> lore, Consumer<PlayerData> chosen) {
        List<PlayerData> others = pickable(pd);
        if (others.isEmpty()) {
            refuse(player, "<red>There is nobody to pick.");
            return;
        }
        PickMenu menu = new PickMenu();
        int size = Math.min(54, (others.size() + 8) / 9 * 9);
        menu.inventory = Bukkit.createInventory(menu, size, Text.mm(title));
        for (int slot = 0; slot < others.size() && slot < size; slot++) {
            PlayerData target = others.get(slot);
            ItemStack head = Icons.item(Material.PLAYER_HEAD, Icons.line("<aqua><name>", "name", target.name),
                    Icons.lines(lore.toArray(new String[0])));
            Player online = target.player();
            if (online != null && head.getItemMeta() instanceof SkullMeta skull) {
                // Their own face, whatever an impostor is wearing right now.
                skull.setPlayerProfile(plugin.disguises().realProfile(online));
                head.setItemMeta(skull);
            }
            menu.inventory.setItem(slot, head);
            menu.actions.put(slot, () -> {
                player.closeInventory();
                chosen.accept(target);
            });
        }
        player.openInventory(menu.inventory);
    }

    // ------------------------------------------------------------------ the tablet's button

    /** The button the tablet shows this player for their role, or null when the role has nothing to press. */
    public AbilityButton button(Player player) {
        GameManager game = plugin.game();
        PlayerData pd = game.get(player);
        if (pd == null || !pd.alive || !game.isActive() || pd.special == null || !hasButton(pd)) {
            return null;
        }
        Settings settings = settings();
        List<String> lore = new ArrayList<>();
        String name;
        Material icon;
        // What stands in the way of a click, or null.
        String wait = game.isRunning() ? null : "<yellow>Not during a meeting.";
        String ready;
        switch (pd.special) {
            case JANITOR -> {
                icon = Material.BRUSH;
                name = "Clean up a body";
                lore.add("<gray>Makes the nearest body disappear, so");
                lore.add("<gray>nobody can find or report it.");
                if (wait == null && game.elapsed() < pd.abilityReadyAt) {
                    wait = "<yellow>Ready again in " + Text.time(pd.abilityReadyAt - game.elapsed()) + ".";
                } else if (wait == null && plugin.bodies().nearest(player.getLocation(), settings.reportRange) == null) {
                    wait = "<yellow>No body within reach.";
                }
                ready = "<green>Ready. Click to clean it up.";
            }
            case WRAITH -> {
                icon = Material.PHANTOM_MEMBRANE;
                boolean out = walks.containsKey(pd.id);
                name = out ? "Return to your body" : "Leave your body";
                if (!out) {
                    lore.add("<gray>Your body stays standing here while you");
                    lore.add("<gray>walk unseen for " + Text.time(settings.wraithSeconds) + ", within " + (int) settings.wraithRange + " blocks.");
                    if (wait == null && game.elapsed() < pd.abilityReadyAt) {
                        wait = "<yellow>Ready again in " + Text.time(pd.abilityReadyAt - game.elapsed()) + ".";
                    }
                }
                ready = out ? "<green>Click to go back now." : "<green>Ready. Click to leave.";
            }
            case TRACKER -> {
                icon = Material.COMPASS;
                name = "Track a player";
                lore.add("<gray>An arrow at the top of your screen");
                lore.add("<gray>points to the player you pick.");
                Track track = tracks.get(pd.id);
                boolean tracking = track != null && track.target != null;
                if (tracking) {
                    lore.add("<gray>Tracking: <white>" + track.name);
                    if (wait == null && game.elapsed() < track.switchReadyAt) {
                        wait = "<yellow>You can pick someone else in " + Text.time(track.switchReadyAt - game.elapsed()) + ".";
                    }
                }
                ready = tracking ? "<green>Click to pick someone else." : "<green>Ready. Click to pick a player.";
            }
            case ENGINEER -> {
                icon = Material.IRON_PICKAXE;
                name = "Fix the sabotage";
                lore.add("<gray>Ends the sabotage that is running,");
                lore.add("<gray>from wherever you are.");
                lore.add("<gray>Fixes left: <white>" + Math.max(0, settings.engineerUses - pd.abilityUses));
                if (wait == null) {
                    wait = engineerRefusal(pd);
                }
                ready = plugin.sabotage().active() != null ? "<green>Ready. Click to fix " + plugin.sabotage().active().display + "." : "<green>Ready.";
            }
            case SEER -> {
                icon = Material.ENDER_EYE;
                name = "Look into a player";
                lore.add("<gray>Face a player beside you: you alone");
                lore.add("<gray>learn whether they are an impostor.");
                lore.add("<gray>Looks left: <white>" + Math.max(0, settings.seerUses - pd.abilityUses));
                if (wait == null) {
                    wait = seerRefusal(pd);
                }
                ready = "<green>Ready. Face a player and click.";
            }
            default -> {
                icon = Material.SHIELD;
                name = "Protect a player";
                lore.add("<gray>The next kill aimed at the player you");
                lore.add("<gray>pick fails, for " + Text.time(settings.protectorSeconds) + ". Everyone is told a");
                lore.add("<gray>guardian angel has acted, not who or on whom.");
                Shield shield = shields.get(pd.id);
                if (shield != null) {
                    lore.add("<gray>Protecting: <white>" + shield.name + "<gray>, " + Text.time(Math.max(0, shield.endsAt - game.elapsed())) + " left");
                }
                // Not during a meeting, not on cooldown, and on some servers not while alive.
                wait = protectRefusal(pd);
                ready = "<green>Ready. Click to pick a player.";
            }
        }
        lore.add(wait != null ? wait : ready);
        return new AbilityButton(icon, name, lore, wait == null);
    }

    /**
     * Sneak + right-click with the tablet: the button without the tablet being opened. False
     * when this player has no button, and the tablet opens as it does for everyone else.
     */
    public boolean quickUse(Player player) {
        GameManager game = plugin.game();
        PlayerData pd = game.get(player);
        if (pd == null || !pd.alive || !game.isRunning() || pd.special == null
                || !(hasButton(pd) || pd.special == SpecialRole.MORPHLING)) {
            return false;
        }
        ability(player, new String[0]);
        return true;
    }

    // ------------------------------------------------------------------ sizes

    /**
     * An early build of 1.1.0 made players Mini or Giant. Nothing does any more; this gives
     * their own size back to anyone that build left small or large.
     */
    private void unsize(Player player) {
        if (!player.getPersistentDataContainer().has(sizeKey, PersistentDataType.BYTE)) {
            return;
        }
        AttributeInstance scale = player.getAttribute(Attribute.SCALE);
        if (scale != null) {
            scale.setBaseValue(1.0);
        }
        player.getPersistentDataContainer().remove(sizeKey);
    }

    // ------------------------------------------------------------------ players' commands

    // ------------------------------------------------------------------ Engineer and Seer

    /** Why the Engineer cannot fix right now (a meeting aside), or null. */
    private String engineerRefusal(PlayerData pd) {
        GameManager game = plugin.game();
        if (pd.abilityUses >= settings().engineerUses) {
            return "<red>No fixes left this match.";
        }
        if (game.elapsed() < pd.abilityReadyAt) {
            return "<yellow>Ready again in " + Text.time(pd.abilityReadyAt - game.elapsed()) + ".";
        }
        return plugin.sabotage().active() == null ? "<yellow>No sabotage is running." : null;
    }

    private void repair(Player player, PlayerData pd) {
        if (!plugin.game().isRunning()) {
            player.sendMessage(Text.prefixed("<red>Not during a meeting."));
            return;
        }
        String refusal = engineerRefusal(pd);
        if (refusal != null) {
            player.sendMessage(Text.prefixed(refusal));
            return;
        }
        if (plugin.sabotage().repair()) {
            pd.abilityUses++;
            pd.abilityReadyAt = plugin.game().elapsed() + settings().engineerCooldown;
            int left = Math.max(0, settings().engineerUses - pd.abilityUses);
            player.sendActionBar(Text.mm("<aqua>Fixed. <gray>" + (left == 0 ? "No fixes left." : left + (left == 1 ? " fix" : " fixes") + " left.")));
        }
    }

    /** Why the Seer cannot look right now (a meeting aside), or null. */
    private String seerRefusal(PlayerData pd) {
        GameManager game = plugin.game();
        if (pd.abilityUses >= settings().seerUses) {
            return "<red>No looks left this match.";
        }
        return game.elapsed() < pd.abilityReadyAt ? "<yellow>Ready again in " + Text.time(pd.abilityReadyAt - game.elapsed()) + "." : null;
    }

    /**
     * Someone was just killed here. A living Seer close enough feels it: the direction alone, to
     * them alone, never who. Not at a meeting, where everyone sees it happen.
     */
    void senseDeath(Player victim, Location where) {
        int range = settings().seerSenseRange;
        GameManager game = plugin.game();
        if (range <= 0 || !game.isRunning() || plugin.meetings().active()) {
            return;
        }
        for (PlayerData pd : game.living()) {
            Player seer = pd.player();
            if (pd.special != SpecialRole.SEER || pd.isImpostor() || seer == null || seer.isDead()
                    || seer.getUniqueId().equals(victim.getUniqueId()) || seer.getWorld() != where.getWorld()
                    || seer.getLocation().distanceSquared(where) > (double) range * range) {
                continue;
            }
            double dx = where.getX() - seer.getX();
            double dz = where.getZ() - seer.getZ();
            String way = dx * dx + dz * dz < 16 ? "right beside you" : "to the " + compass(dx, dz);
            seer.sendMessage(Text.prefixed("<light_purple>You felt a death <white><way></white>.", "way", way));
            seer.sendActionBar(Text.mm("<light_purple>You felt a death <white><way></white>.", "way", way));
            seer.playSound(seer.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 0.5f);
        }
    }

    /** One of eight ways, from a step along x (east) and z (south). */
    static String compass(double dx, double dz) {
        String[] ways = {"north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west"};
        double degrees = Math.toDegrees(Math.atan2(dx, -dz));
        return ways[(int) Math.floorMod(Math.round(degrees / 45.0), 8)];
    }

    private void look(Player player, PlayerData pd) {
        GameManager game = plugin.game();
        if (!game.isRunning()) {
            player.sendMessage(Text.prefixed("<red>Not during a meeting."));
            return;
        }
        String refusal = seerRefusal(pd);
        if (refusal != null) {
            player.sendMessage(Text.prefixed(refusal));
            return;
        }
        List<PlayerData> others = new ArrayList<>(game.living());
        others.remove(pd);
        Player target = plugin.kills().findTarget(player, others);
        if (target == null) {
            player.sendMessage(Text.prefixed("<yellow>Face a living player within <white><range></white> blocks, in sight.",
                    "range", String.valueOf((int) Math.round(settings().killRange))));
            return;
        }
        PlayerData seen = game.get(target);
        pd.abilityUses++;
        pd.abilityReadyAt = game.elapsed() + settings().seerCooldown;
        boolean evil = seen.isImpostor();
        String verdict = evil ? "<red><bold>is an impostor.</bold>" : "<green>is not an impostor.";
        player.showTitle(Title.title(Text.mm("<white>" + seen.name), Text.mm(verdict),
                Title.Times.times(java.time.Duration.ofMillis(200), java.time.Duration.ofSeconds(3), java.time.Duration.ofMillis(500))));
        player.sendMessage(Text.prefixed("<light_purple>You looked into <white><name></white>: " + verdict, "name", seen.name));
        // Only the Seer hears it: nothing gives away that someone was looked at.
        player.playSound(player.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.8f, evil ? 0.6f : 1.4f);
    }

    /** /ability: whatever the player's role switches on. */
    public void ability(Player player, String[] args) {
        GameManager game = plugin.game();
        PlayerData pd = game.get(player);
        // The Protector's is the one ability that goes on after its owner is eliminated.
        if (pd != null && !pd.alive && game.isActive() && pd.special == SpecialRole.PROTECTOR && !pd.isImpostor()) {
            protect(player, args);
            return;
        }
        if (pd == null || !pd.alive || !game.isActive() || pd.special == null) {
            player.sendMessage(Text.prefixed("<gray>You have no ability to use."));
            return;
        }
        switch (pd.special) {
            case JANITOR -> clean(player, null);
            case WRAITH -> {
                if (walks.containsKey(player.getUniqueId())) {
                    endWalk(player, "<gray>You are back in your body.");
                } else {
                    startWalk(player, pd);
                }
            }
            case TRACKER -> track(player, args);
            case PROTECTOR -> protect(player, args);
            case MORPHLING -> {
                if (args.length == 0) {
                    plugin.disguises().openMenu(player);
                } else {
                    plugin.disguises().morph(player, args[0]);
                }
            }
            case SHERIFF -> plugin.kills().attempt(player);
            case ENGINEER -> repair(player, pd);
            case SEER -> look(player, pd);
            case MAYOR -> player.sendMessage(Text.prefixed("<gray>Your vote counts twice at meetings: there is nothing to press."));
            case SNIPER -> player.sendMessage(Text.prefixed("<gray>Your crossbow is your ability: it loads itself when your kill is ready."));
            default -> player.sendMessage(Text.prefixed("<gray>Your role has nothing to switch on."));
        }
    }

    // ------------------------------------------------------------------ admin

    /** /impostor role &lt;player&gt; &lt;role|none&gt;: for the next match, or at once during one. */
    public void force(CommandSender sender, Player target, String word) {
        GameManager game = plugin.game();
        SpecialRole role = SpecialRole.parse(word);
        boolean none = word.equalsIgnoreCase("none");
        if (role == null && !none) {
            sender.sendMessage(Text.prefixed("<red>Unknown role. Options: <white><roles></white>, or none.",
                    "roles", String.join(", ", SpecialRole.ids())));
            return;
        }
        if (!game.isActive()) {
            if (none) {
                forcedRoles.remove(target.getUniqueId());
                sender.sendMessage(Text.prefixed("<green><name> gets whatever the next match deals them.", "name", target.getName()));
            } else if (role == SpecialRole.TRAITOR) {
                sender.sendMessage(Text.prefixed("<red>The Traitor only appears during a match. Use this command once one is running."));
            } else {
                forcedRoles.put(target.getUniqueId(), role);
                // An impostor's role needs them to be an impostor; a crew role keeps them out of the pick.
                game.assign(sender, target, role.side());
                sender.sendMessage(Text.prefixed("<green><name> will be the <role> in the next match.", "name", target.getName(), "role", role.display()));
            }
            return;
        }
        PlayerData pd = game.get(target);
        if (pd == null || !pd.alive) {
            sender.sendMessage(Text.prefixed("<red><name> is not playing in this match.", "name", target.getName()));
            return;
        }
        endWalk(target, null);
        clearTrack(pd.id, target);
        shields.remove(pd.id);
        // A Morphling who stops being one looks like themselves again.
        if (plugin.disguises().morphed(target)) {
            plugin.disguises().restore(target);
        }
        if (none) {
            pd.special = null;
            strip(target);
            target.sendMessage(Text.prefixed("<yellow>An admin has taken your role away."));
            sender.sendMessage(Text.prefixed("<green><name> has no special role now.", "name", target.getName()));
            return;
        }
        if (role == SpecialRole.TRAITOR) {
            if (pd.isImpostor()) {
                sender.sendMessage(Text.prefixed("<red><name> is an impostor already.", "name", target.getName()));
                return;
            }
            makeTraitor(pd, false);
            pd.killReadyAt = game.elapsed();
        } else {
            pd.role = role.side();
            pd.special = role;
            // Ready at once: this is for trying the role out.
            pd.killReadyAt = game.elapsed();
            pd.abilityReadyAt = game.elapsed();
            if (role == SpecialRole.MORPHLING) {
                plugin.disguises().readyNow(target);
            }
            strip(target);
            target.sendMessage(Text.prefixed("<yellow>An admin has changed your role."));
            game.showRole(target, pd, true);
        }
        sender.sendMessage(Text.prefixed("<green><name> is the <role> now, with every cooldown cleared. Nobody else was told.",
                "name", target.getName(), "role", role.display()));
        plugin.hud().update();
    }

    /** /impostor roles: what is switched on, and what is waiting for the next match. */
    public void list(CommandSender sender) {
        Settings settings = settings();
        sender.sendMessage(Text.prefixed("<yellow>Roles are " + (settings.rolesEnabled ? "<green>on" : "<red>off")
                + "<yellow>. <gray>/impostor roles <white>name|all on|off</white> changes that."));
        for (SpecialRole role : SpecialRole.values()) {
            sender.sendMessage(Text.mm("<gray> - <white><id></white> <dark_gray>(<side>)</dark_gray> " + (settings.roleOn.getOrDefault(role, true) ? "<green>on" : "<red>off"),
                    "id", role.id(), "side", role == SpecialRole.JESTER ? "alone" : role.side() == Role.IMPOSTOR ? "impostor" : "crew"));
        }
        List<String> waiting = new ArrayList<>();
        forcedRoles.forEach((id, role) -> waiting.add(nameOf(id) + " = " + role.id()));
        if (!waiting.isEmpty()) {
            sender.sendMessage(Text.mm("<gray>Asked for in the next match: <white><list>", "list", String.join(", ", waiting)));
        }
    }

    private static String nameOf(UUID id) {
        Player player = Bukkit.getPlayer(id);
        return player != null ? player.getName() : id.toString().substring(0, 8);
    }

    /** /impostor roles &lt;name|all&gt; &lt;on|off&gt;: switches a role on or off and writes it to config.yml. */
    public void toggle(CommandSender sender, String word, boolean on) {
        SpecialRole role = SpecialRole.parse(word);
        String path;
        String what;
        if (word.equalsIgnoreCase("all")) {
            path = "roles.enabled";
            what = "Roles are";
            settings().rolesEnabled = on;
        } else if (role != null) {
            path = "roles." + role.id() + ".enabled";
            what = "The " + role.display() + " is";
            settings().roleOn.put(role, on);
        } else {
            sender.sendMessage(Text.prefixed("<red>Unknown role. Options: <white><roles></white>, or all.",
                    "roles", String.join(", ", SpecialRole.ids())));
            return;
        }
        try {
            // Line by line, so the file keeps its comments, and nothing waiting in it from the menu is lost.
            plugin.settingsMenu().store(com.eldor.speedrunimpostor.gui.SettingsMenu.Source.CONFIG, path, on);
            plugin.getConfig().set(path, on);
        } catch (java.io.IOException | IllegalStateException e) {
            plugin.getConfig().set(path, on);
            plugin.saveConfig();
        }
        sender.sendMessage(Text.prefixed("<green>" + what + " " + (on ? "on" : "off") + " from the next match. <gray>(" + path + " in config.yml)"));
    }
}
