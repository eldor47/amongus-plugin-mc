package com.eldor.speedrunimpostor.game;

import com.eldor.speedrunimpostor.Settings;
import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.game.BodyManager.Body;
import com.eldor.speedrunimpostor.game.GameManager.Cause;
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
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.CrossbowMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The special roles and the two sizes: who gets which at the start of a match, what an admin
 * has asked for, and everything the roles can do that is not an ordinary kill. KillManager asks
 * here for the Sheriff's shot and the Underdog's cooldown; MeetingManager for the Jester.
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

    private final SpeedrunImpostorPlugin plugin;
    private final NamespacedKey crossbowKey;
    private final NamespacedKey boltKey;
    private final NamespacedKey sizeKey;
    /** Asked for by an admin, for the next match. */
    private final Map<UUID, SpecialRole> forcedRoles = new LinkedHashMap<>();
    private final Map<UUID, Trait> forcedTraits = new LinkedHashMap<>();
    private final Map<UUID, Walk> walks = new HashMap<>();
    private final Map<UUID, Track> tracks = new HashMap<>();
    /** Crewmates each Sniper bolt has killed. */
    private final Map<UUID, Integer> boltKills = new HashMap<>();
    private boolean traitorUsed;
    private BukkitTask fast;

    public RoleManager(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
        this.crossbowKey = new NamespacedKey(plugin, "sniper_crossbow");
        this.boltKey = new NamespacedKey(plugin, "sniper_bolt");
        this.sizeKey = new NamespacedKey(plugin, "size");
    }

    private Settings settings() {
        return plugin.settings();
    }

    public boolean enabled(SpecialRole role) {
        return settings().rolesEnabled && settings().roleOn.getOrDefault(role, true);
    }

    public boolean enabled(Trait trait) {
        return settings().rolesEnabled && settings().traitOn.getOrDefault(trait, true);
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
        Set<Trait> usedTraits = EnumSet.noneOf(Trait.class);
        // What an admin asked for comes first, and does not care what is switched off.
        for (PlayerData pd : all) {
            pd.special = null;
            pd.trait = null;
            pd.abilityReadyAt = 0;
            SpecialRole forced = forcedRoles.get(pd.id);
            if (forced != null && forced != SpecialRole.TRAITOR && forced.side() == pd.role) {
                pd.special = forced;
                used.add(forced);
            }
            Trait trait = forcedTraits.get(pd.id);
            if (trait != null) {
                pd.trait = trait;
                usedTraits.add(trait);
            }
        }
        forcedRoles.clear();
        forcedTraits.clear();
        if (!settings.rolesEnabled) {
            return;
        }
        ThreadLocalRandom random = ThreadLocalRandom.current();

        List<SpecialRole> evil = new ArrayList<>();
        for (SpecialRole role : List.of(SpecialRole.JANITOR, SpecialRole.SNIPER, SpecialRole.WRAITH, SpecialRole.UNDERDOG)) {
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
        List<SpecialRole> good = new ArrayList<>();
        for (SpecialRole role : List.of(SpecialRole.SHERIFF, SpecialRole.TRACKER)) {
            if (enabled(role) && !used.contains(role)) {
                good.add(role);
            }
        }
        Collections.shuffle(good);
        for (int i = 0; i < Math.min(settings.crewRolesPerMatch, good.size()) && !crew.isEmpty(); i++) {
            crew.remove(0).special = good.get(i);
        }
        if (enabled(SpecialRole.JESTER) && !used.contains(SpecialRole.JESTER) && all.size() >= settings.jesterMinPlayers && !crew.isEmpty()) {
            crew.remove(0).special = SpecialRole.JESTER;
        }

        List<Trait> sizes = new ArrayList<>();
        for (Trait trait : Trait.values()) {
            if (enabled(trait) && !usedTraits.contains(trait)) {
                sizes.add(trait);
            }
        }
        Collections.shuffle(sizes);
        Collections.shuffle(all);
        int wanted = Math.max(0, settings.traitsPerMatch - usedTraits.size());
        for (PlayerData pd : all) {
            if (wanted <= 0 || sizes.isEmpty()) {
                break;
            }
            if (pd.trait == null) {
                pd.trait = sizes.remove(0);
                wanted--;
            }
        }
    }

    /** Once the players stand in the match world: the sizes are put on. */
    void applyTraits() {
        for (PlayerData pd : plugin.game().participants()) {
            Player player = pd.player();
            if (player != null) {
                size(player, pd.trait);
            }
        }
    }

    /** The countdown is over. Everyone hears which roles are about, never who has them. */
    void matchBegan() {
        if (fast == null) {
            fast = Bukkit.getScheduler().runTaskTimer(plugin, this::fastTick, FAST_PERIOD, FAST_PERIOD);
        }
        if (!settings().rolesAnnounce) {
            return;
        }
        List<String> names = new ArrayList<>();
        for (SpecialRole role : SpecialRole.values()) {
            for (PlayerData pd : plugin.game().participants()) {
                if (pd.special == role) {
                    names.add(role.display());
                    break;
                }
            }
        }
        for (Trait trait : Trait.values()) {
            for (PlayerData pd : plugin.game().participants()) {
                if (pd.trait == trait) {
                    names.add(trait.display());
                    break;
                }
            }
        }
        if (!names.isEmpty()) {
            plugin.game().broadcast(Text.prefixed("<gold>Roles in this match: <white><names></white>. <gray>/role shows yours.",
                    "names", String.join(", ", names)));
        }
    }

    /** Puts everything back: at the start of a match and when one ends. */
    void reset() {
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
        boltKills.clear();
        traitorUsed = false;
        for (Player player : Bukkit.getOnlinePlayers()) {
            strip(player);
            size(player, null);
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
        }
        if (pd.trait != null) {
            player.sendMessage(Text.mm("<gold><bold>" + pd.trait.display() + ".</bold></gold> <gray>" + pd.trait.description()));
        }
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
        Player player = pd.player();
        if (player != null) {
            endWalk(player, null);
            strip(player);
            size(player, null);
            clearTrack(pd.id, player);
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
            plugin.getLogger().info("Sheriff " + sheriff.getName() + " shot " + shot.name + ": " + (guilty ? "hit" : "a crewmate, so the Sheriff dies"));
        }
        if (guilty) {
            Location where = target.getLocation();
            plugin.bodies().spawn(target, where);
            sheriff.sendMessage(Text.prefixed(shot.isImpostor() ? "<green>You shot <name>. <gray>They were an impostor."
                    : "<green>You shot <name>. <gray>They were the Jester, and no friend of the crew.", "name", shot.name));
            Sfx.KILL.play(plugin, sheriff);
            game.eliminate(shot, Cause.KILLED, where);
        } else {
            Location where = sheriff.getLocation();
            plugin.bodies().spawn(sheriff, where);
            sheriff.sendMessage(Text.prefixed("<red><name> was innocent. <gray>Your shot turned on you.", "name", shot.name));
            game.eliminate(pd, Cause.KILLED, where);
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
            plugin.getLogger().info("Janitor " + player.getName() + " cleaned up " + found.name + "'s body");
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
        player.sendMessage(Text.prefixed("<dark_purple>You have left your body. <gray>Nobody sees you for <white><time></white>. Kill, or type <white>/ability</white>, to go back early. Stay within <white><range></white> blocks.",
                "time", Text.time(settings().wraithSeconds), "range", String.valueOf((int) settings().wraithRange)));
        if (settings().killLogAttempts) {
            plugin.getLogger().info("Wraith " + player.getName() + " left their body");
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
        PlayerData pd = game.get(player);
        if (pd != null) {
            pd.abilityReadyAt = game.elapsed() + settings().wraithCooldown;
        }
        if (message != null) {
            player.sendActionBar(Text.mm(message));
        }
    }

    // ------------------------------------------------------------------ Sniper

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
                player.sendActionBar(Text.mm("<red>Your crossbow is loaded."));
            }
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
        plugin.kills().answered(sniper);
        sniper.sendActionBar(Text.mm("<red>Bolt away. <gray>The next one loads in <time>.", "time", Text.time(settings().sniperCooldown)));
        if (settings().killLogAttempts) {
            plugin.getLogger().info("Sniper " + sniper.getName() + " fired a bolt");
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

    /** A respawn after an ordinary death gives the player a fresh body: their size is put back on it. */
    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTask(plugin, () -> {
            PlayerData pd = plugin.game().isActive() ? plugin.game().get(player) : null;
            if (player.isOnline() && pd != null && pd.alive && pd.trait != null) {
                size(player, pd.trait);
            }
        });
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        GameManager game = plugin.game();
        PlayerData pd = game.isActive() ? game.get(player) : null;
        // A size left over from a match that ended while they were away, or their size in this one.
        size(player, pd != null && pd.alive ? pd.trait : null);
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
        if (args.length == 0) {
            Component line = Text.prefixed("<gray>Track: ");
            for (PlayerData other : game.participants()) {
                // Someone whose death nobody knows of yet is still on the list.
                if (other == pd || (!other.alive && other.deathPublic)) {
                    continue;
                }
                line = line.append(Component.text("[" + other.name + "] ", NamedTextColor.AQUA)
                        .clickEvent(ClickEvent.runCommand("/track " + other.name))
                        .hoverEvent(HoverEvent.showText(Component.text("Track " + other.name, NamedTextColor.GRAY))));
            }
            player.sendMessage(line);
            return;
        }
        PlayerData target = null;
        for (PlayerData other : game.participants()) {
            if (other.name.equalsIgnoreCase(args[0])) {
                target = other;
            }
        }
        if (target == null || target == pd) {
            player.sendMessage(Text.prefixed("<red>No other player named '<name>' is in this match.", "name", args[0]));
            return;
        }
        if (!target.alive && target.deathPublic) {
            player.sendMessage(Text.prefixed("<red><name> is out of the match.", "name", target.name));
            return;
        }
        Track track = tracks.computeIfAbsent(pd.id, id -> new Track());
        if (track.target != null && game.elapsed() < track.switchReadyAt) {
            player.sendMessage(Text.prefixed("<red>You can pick someone else in <time>.", "time", Text.time(track.switchReadyAt - game.elapsed())));
            return;
        }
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

    // ------------------------------------------------------------------ sizes

    /** Gives the player this size, or their own back with null. Only sizes this plugin gave are taken back. */
    private void size(Player player, Trait trait) {
        AttributeInstance scale = player.getAttribute(Attribute.SCALE);
        if (scale == null) {
            return;
        }
        boolean ours = player.getPersistentDataContainer().has(sizeKey, PersistentDataType.BYTE);
        if (trait == null) {
            if (ours) {
                scale.setBaseValue(1.0);
                player.getPersistentDataContainer().remove(sizeKey);
            }
            return;
        }
        scale.setBaseValue(trait == Trait.MINI ? settings().miniScale : settings().giantScale);
        player.getPersistentDataContainer().set(sizeKey, PersistentDataType.BYTE, (byte) 1);
    }

    // ------------------------------------------------------------------ players' commands

    /** /ability: whatever the player's role switches on. */
    public void ability(Player player, String[] args) {
        GameManager game = plugin.game();
        PlayerData pd = game.get(player);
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
            case SHERIFF -> plugin.kills().attempt(player);
            case SNIPER -> player.sendMessage(Text.prefixed("<gray>Your crossbow is your ability: it loads itself when your kill is ready."));
            default -> player.sendMessage(Text.prefixed("<gray>Your role has nothing to switch on."));
        }
    }

    // ------------------------------------------------------------------ admin

    /** /impostor role &lt;player&gt; &lt;role|size|none&gt;: for the next match, or at once during one. */
    public void force(CommandSender sender, Player target, String word) {
        GameManager game = plugin.game();
        SpecialRole role = SpecialRole.parse(word);
        Trait trait = Trait.parse(word);
        boolean none = word.equalsIgnoreCase("none");
        if (role == null && trait == null && !none) {
            sender.sendMessage(Text.prefixed("<red>Unknown role. Options: <white><roles></white>, or none.",
                    "roles", String.join(", ", SpecialRole.ids()) + ", " + String.join(", ", Trait.ids())));
            return;
        }
        if (!game.isActive()) {
            if (none) {
                forcedRoles.remove(target.getUniqueId());
                forcedTraits.remove(target.getUniqueId());
                sender.sendMessage(Text.prefixed("<green><name> gets whatever the next match deals them.", "name", target.getName()));
            } else if (trait != null) {
                forcedTraits.put(target.getUniqueId(), trait);
                sender.sendMessage(Text.prefixed("<green><name> will be <trait> in the next match.", "name", target.getName(), "trait", trait.display()));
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
        if (trait != null) {
            pd.trait = trait;
            size(target, trait);
            target.sendMessage(Text.prefixed("<yellow>An admin has made you " + trait.display() + "."));
            sender.sendMessage(Text.prefixed("<green><name> is <trait> now.", "name", target.getName(), "trait", trait.display()));
            return;
        }
        endWalk(target, null);
        clearTrack(pd.id, target);
        if (none) {
            pd.special = null;
            pd.trait = null;
            size(target, null);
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
        for (Trait trait : Trait.values()) {
            sender.sendMessage(Text.mm("<gray> - <white><id></white> <dark_gray>(size)</dark_gray> " + (settings.traitOn.getOrDefault(trait, true) ? "<green>on" : "<red>off"),
                    "id", trait.id()));
        }
        List<String> waiting = new ArrayList<>();
        forcedRoles.forEach((id, role) -> waiting.add(nameOf(id) + " = " + role.id()));
        forcedTraits.forEach((id, trait) -> waiting.add(nameOf(id) + " = " + trait.id()));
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
        Trait trait = Trait.parse(word);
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
        } else if (trait != null) {
            path = "roles." + trait.id() + ".enabled";
            what = trait.display() + " is";
            settings().traitOn.put(trait, on);
        } else {
            sender.sendMessage(Text.prefixed("<red>Unknown role. Options: <white><roles></white>, or all.",
                    "roles", String.join(", ", SpecialRole.ids()) + ", " + String.join(", ", Trait.ids())));
            return;
        }
        plugin.getConfig().set(path, on);
        plugin.saveConfig();
        sender.sendMessage(Text.prefixed("<green>" + what + " " + (on ? "on" : "off") + " from the next match. <gray>(" + path + " in config.yml)"));
    }
}
