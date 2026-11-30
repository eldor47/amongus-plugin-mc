package com.eldor.speedrunimpostor.game;

import com.eldor.speedrunimpostor.Settings;
import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.hud.Sfx;
import com.eldor.speedrunimpostor.gui.Icons;
import com.eldor.speedrunimpostor.gui.MenuLayouts;
import com.eldor.speedrunimpostor.util.SafeLocations;
import com.eldor.speedrunimpostor.util.Text;
import com.eldor.speedrunimpostor.util.Teleports;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.inventory.Book;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Impostor sabotage abilities: temporary, reversible, one at a time. */
public final class SabotageManager {

    public enum SabotageType {
        // In the order they unlock, which is also the order of the menu.
        BLACKOUT("blackout", "blackout", "Blackout", "Blackout", Material.SCULK, 120, 15, false, false, true,
                "Plunges the crew into darkness."),
        HIDDEN_NAMES("hidden-names", "names", "Hidden Names", "No names", Material.NAME_TAG, 150, 45, false, true, true,
                "Nobody's name tag can be seen."),
        PUMPKINS("halloween", "halloween", "Halloween", "Pumpkins", Material.CARVED_PUMPKIN, 180, 60, false, true, true,
                "A cursed pumpkin is stuck on everyone's head."),
        RUST("rust", "rust", "Rust", "Rust", Material.RAW_IRON, 210, 0, true, true, true,
                "Everyone's iron crumbles away."),
        EARTHQUAKE("earthquake", "earthquake", "Earthquake", "Quake", Material.COBBLED_DEEPSLATE, 240, 20, false, false, true,
                "Digging, walking and hitting all get weaker."),
        SPILL("spill", "spill", "Spill at the Depot", "Spill", Material.COBWEB, 270, 0, true, false, true,
                "The Depot fills with cobwebs and spiders. No portal works and everyone is slowed until the crew cleans it up."),
        TAG("tag", "tag", "Tag", "Tag", Material.LEAD, 300, 30, false, true, true,
                "One player is it and passes it on with a hit. Whoever is it at the end dies."),
        SPAWNER_LOCKDOWN("spawner-lockdown", "lockdown", "Spawner Lockdown", "Lockdown", Material.SPAWNER, 330, 300, false, false, true,
                "Blaze spawners stop working."),
        SMOTHER("smother", "smother", "Smothered Signal Fire", "Smother", Material.GRAVEL, 390, 0, true, false, true,
                "The Signal Fire is buried in gravel, with husks. No portal works and everyone is slowed until the crew cleans it up."),
        HOT_POTATO("hot-potato", "potato", "Hot Potato", "Potato", Material.BAKED_POTATO, 360, 5, false, true, true,
                "Everyone has to drop the potato in their hand before it blows up."),
        SNIPER("sniper", "sniper", "Sniper! Get Down!", "Sniper", Material.SPYGLASS, 420, 2, false, true, true,
                "Crouch before the shot, or be sniped."),
        CAVE_IN("cave-in", "cavein", "Cave-in at the Dig Site", "Cave-in", Material.COBBLESTONE, 450, 0, true, false, true,
                "The Dig Site caves in, with cave spiders. No portal works and everyone is slowed until the crew cleans it up."),
        CHAOS("chaos", "chaos", "Chaos", "Chaos", Material.ENDER_PEARL, 480, 0, true, true, true,
                "Scatters every living player a short distance."),
        SPEED("need-for-speed", "speed", "Need for Speed", "Speed", Material.SUGAR, 540, 15, false, true, true,
                "Anyone who stands still explodes."),
        SCRAMBLE("scramble", "scramble", "Identity Scramble", "Scramble", Material.ARMOR_STAND, 600, 30, false, true, false,
                "Everyone swaps skins and name tags."),
        RESOURCE_CRISIS("resource-crisis", "crisis", "Resource Crisis", "Crisis", Material.CHEST, 600, 60, false, false, true,
                "Jams all task progress."),
        BUILD_UP("build-up", "buildup", "Build Up", "Build Up", Material.SCAFFOLDING, 900, 120, false, false, true,
                "Every crewmate has to get 100 blocks higher in time, or is eliminated. Once a match."),
        REACTOR("reactor", "reactor", "Reactor Meltdown", "Reactor", Material.RESPAWN_ANCHOR, 1200, 90, false, false, true,
                "Two players must hold the Depot and the Signal Fire at once, or every crewmate at neither is eliminated. Once a match.");

        public final String configKey;
        /** The short name typed after /sabotage. */
        public final String command;
        public final String display;
        /** A name short enough for a card in the drawn menu. */
        public final String card;
        public final Material icon;
        public final int defaultUnlock;
        public final int defaultDuration;
        /** Happens once and is over, so it never counts as the "active" sabotage. */
        public final boolean instant;
        /** Whether the impostor is hit too unless the config says otherwise. */
        public final boolean hitsImpostorByDefault;
        /** Whether a server whose config does not mention this ability has it. */
        public final boolean enabledByDefault;
        public final String description;

        SabotageType(String configKey, String command, String display, String card, Material icon, int defaultUnlock, int defaultDuration,
                     boolean instant, boolean hitsImpostorByDefault, boolean enabledByDefault, String description) {
            this.configKey = configKey;
            this.command = command;
            this.display = display;
            this.card = card;
            this.icon = icon;
            this.defaultUnlock = defaultUnlock;
            this.defaultDuration = defaultDuration;
            this.instant = instant;
            this.hitsImpostorByDefault = hitsImpostorByDefault;
            this.enabledByDefault = enabledByDefault;
            this.description = description;
        }

        public static SabotageType parse(String input) {
            String key = input.toLowerCase(Locale.ROOT).replace("_", "").replace("-", "");
            for (SabotageType type : values()) {
                if (type.configKey.replace("-", "").equals(key) || type.command.equals(key)
                        || (type == RUST && key.equals("iron")) || (type == SPAWNER_LOCKDOWN && key.equals("spawners"))
                        || (type == PUMPKINS && (key.equals("pumpkins") || key.equals("pumpkin"))) || (type == SPEED && key.equals("needforspeed"))) {
                    return type;
                }
            }
            return null;
        }

        /** The names accepted by /sabotage, for help text and tab completion. */
        public static List<String> commands() {
            List<String> out = new ArrayList<>();
            for (SabotageType type : values()) {
                out.add(type.command);
            }
            return out;
        }
    }

    /** Inventory holder that marks the sabotage menu. */
    public static final class Menu implements InventoryHolder {
        private Inventory inventory;
        private final Map<Integer, SabotageType> slots = new HashMap<>();

        @Override
        public Inventory getInventory() {
            return inventory;
        }

        public SabotageType typeAt(int slot) {
            return slots.get(slot);
        }
    }

    private final SpeedrunImpostorPlugin plugin;
    /** The sabotages that are small games: Halloween, Hot Potato, Sniper, Need for Speed, Tag. */
    private final SabotageGames games;
    /** Build Up, the meltdown and the clean-ups. */
    private final Crises crises;
    private final Set<SabotageType> announced = EnumSet.noneOf(SabotageType.class);
    private SabotageType active;
    private int activeUntil;
    private int readyAt;
    /** The cooldown of the eliminated impostors, which is their own and shorter. */
    private int ghostReadyAt;
    private int count;
    /** The line at the top of an eliminated impostor's screen that says when they can sabotage. */
    private final Map<UUID, BossBar> ghostBars = new HashMap<>();
    /** Whether the eliminated impostors could sabotage a second ago, so they are told once when they can. */
    private boolean ghostWasReady;
    /** Server tick of each ghost's last click that opened the menu, and of their last click on a player. */
    private final Map<UUID, Integer> ghostMenuTick = new HashMap<>();
    private final Map<UUID, Integer> ghostWatchTick = new HashMap<>();

    public SabotageManager(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
        this.games = new SabotageGames(plugin);
        this.crises = new Crises(plugin);
    }

    public SabotageGames games() {
        return games;
    }

    public Crises crises() {
        return crises;
    }

    /** True while the emergency button may not be pressed: Build Up or a meltdown is on. */
    public boolean blocksMeetings() {
        return crises.blocksMeetings(active);
    }

    public void reset() {
        games.reset();
        crises.reset();
        announced.clear();
        active = null;
        activeUntil = 0;
        readyAt = 0;
        ghostReadyAt = 0;
        count = 0;
        ghostWasReady = false;
        for (Map.Entry<UUID, BossBar> entry : ghostBars.entrySet()) {
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player != null) {
                player.hideBossBar(entry.getValue());
            }
        }
        ghostBars.clear();
        ghostMenuTick.clear();
        ghostWatchTick.clear();
    }

    /**
     * True for an eliminated impostor who may still sabotage. sabotage.ghost-needs-living-impostor
     * limits that to matches in which an impostor is still alive to sabotage for.
     */
    public boolean ghostMay(PlayerData pd) {
        return pd != null && pd.isImpostor() && !pd.alive && plugin.settings().ghostSabotage && plugin.game().isActive()
                && (!plugin.settings().ghostNeedsImpostor || !plugin.game().livingImpostors().isEmpty());
    }

    public int ghostCooldownLeft() {
        return Math.max(0, ghostReadyAt - plugin.game().elapsed());
    }

    /** An impostor has just been eliminated. Their first sabotage as a ghost is one cooldown away. */
    void impostorDied(PlayerData pd) {
        if (!ghostMay(pd)) {
            return;
        }
        ghostReadyAt = Math.max(ghostReadyAt, plugin.game().elapsed() + plugin.settings().ghostSabotageCooldown);
        ghostWasReady = false;
        Player player = pd.player();
        if (player != null) {
            player.sendMessage(Text.prefixed("<red><bold>You can still sabotage.</bold> <white>Left-click the air</white> <gray>(or <white>/sabotage</white>) "
                    + "opens the menu. The line at the top of your screen says when: the first one in <white><time></white>.",
                    "time", Text.time(plugin.settings().ghostSabotageCooldown)));
            showGhostBar(player);
        }
    }

    // ------------------------------------------------------------------ eliminated impostors

    /** Puts the line at the top of an eliminated impostor's screen, or brings it up to date. */
    private void showGhostBar(Player player) {
        BossBar bar = ghostBars.computeIfAbsent(player.getUniqueId(),
                id -> BossBar.bossBar(Component.empty(), 1f, BossBar.Color.RED, BossBar.Overlay.PROGRESS));
        int wait = ghostCooldownLeft();
        int cooldown = Math.max(1, plugin.settings().ghostSabotageCooldown);
        if (!plugin.game().isRunning()) {
            bar.name(Text.mm("<gray>Sabotage: not during a meeting"));
            bar.progress(0f);
        } else if (active != null) {
            bar.name(Text.mm("<yellow>Sabotage: <white><name></white> is running", "name", active.display));
            bar.progress(0f);
        } else if (wait > 0) {
            bar.name(Text.mm("<yellow>Sabotage ready in <white><time>", "time", Text.time(wait)));
            bar.progress(Math.max(0f, Math.min(1f, 1f - wait / (float) cooldown)));
        } else if (unlockedCount() == 0) {
            int next = nextUnlockIn();
            bar.name(Text.mm(next >= 0 ? "<yellow>First sabotage unlocks in <white>" + Text.time(next) : "<gray>No sabotage to use"));
            bar.progress(0f);
        } else {
            bar.name(Text.mm("<red><bold>SABOTAGE READY</bold> <white>left-click the air, or /sabotage"));
            bar.progress(1f);
        }
        player.showBossBar(bar);
    }

    /** Once a second: every eliminated impostor's line, and a note the moment they can sabotage again. */
    private void tickGhosts() {
        boolean ready = plugin.game().isRunning() && active == null && ghostCooldownLeft() <= 0 && unlockedCount() > 0;
        for (PlayerData pd : plugin.game().impostors()) {
            Player player = pd.player();
            if (player == null) {
                continue;
            }
            if (!ghostMay(pd)) {
                BossBar bar = ghostBars.remove(pd.id);
                if (bar != null) {
                    player.hideBossBar(bar);
                }
                continue;
            }
            showGhostBar(player);
            if (ready && !ghostWasReady) {
                player.sendMessage(Text.prefixed("<red>A sabotage is ready. ").append(Component.text("[Open the menu]", NamedTextColor.GOLD)
                        .clickEvent(ClickEvent.runCommand("/sabotage"))
                        .hoverEvent(HoverEvent.showText(Component.text("Pick a sabotage", NamedTextColor.GRAY)))));
                player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 0.7f, 0.8f);
            }
        }
        ghostWasReady = ready;
    }

    /** A spectator clicked a player to watch them: that click is not one for the menu. */
    void ghostWatched(Player player) {
        ghostWatchTick.put(player.getUniqueId(), Bukkit.getCurrentTick());
    }

    /**
     * An eliminated impostor swung their arm, which is what a left click in the air is. A ghost
     * has no item to hold and cannot click in a chest menu, so this is their button.
     */
    void ghostClicked(Player player) {
        PlayerData pd = plugin.game().get(player);
        if (!ghostMay(pd) || player.getGameMode() != GameMode.SPECTATOR || !plugin.game().isRunning()) {
            return;
        }
        int now = Bukkit.getCurrentTick();
        UUID id = player.getUniqueId();
        if (now - ghostWatchTick.getOrDefault(id, -100) < 5 || now - ghostMenuTick.getOrDefault(id, -100) < 20) {
            return;
        }
        ghostMenuTick.put(id, now);
        ghostBook(player);
    }

    /**
     * The eliminated impostors' menu: a book, because its lines can be clicked by a spectator.
     * Each sabotage that can be used right now is a button.
     */
    private void ghostBook(Player player) {
        int wait = ghostCooldownLeft();
        boolean ready = wait <= 0 && active == null && plugin.game().isRunning();
        int elapsed = plugin.game().elapsed();
        Component head = Component.text("SABOTAGE\n", NamedTextColor.DARK_RED, TextDecoration.BOLD)
                .append(Component.text(!plugin.game().isRunning() ? "Not during a meeting.\n" : active != null ? active.display + " is running.\n"
                        : wait > 0 ? "Ready in " + Text.time(wait) + ".\n" : "Click one.\n", NamedTextColor.DARK_GRAY).decoration(TextDecoration.BOLD, false));
        List<Component> lines = new ArrayList<>();
        for (SabotageType type : SabotageType.values()) {
            Settings.Ability ability = plugin.settings().ability(type);
            if (!ability.enabled) {
                continue;
            }
            if (elapsed < ability.unlockSeconds) {
                lines.add(Component.text(type.card + " " + Text.time(ability.unlockSeconds - elapsed) + "\n", NamedTextColor.GRAY));
            } else if (crises.used(type)) {
                lines.add(Component.text(type.card + " used\n", NamedTextColor.GRAY));
            } else if (ready) {
                lines.add(Component.text("> " + type.display + "\n", NamedTextColor.DARK_RED)
                        .clickEvent(ClickEvent.runCommand("/sabotage " + type.command))
                        .hoverEvent(HoverEvent.showText(Component.text(type.description))));
            } else {
                lines.add(Component.text(type.display + "\n", NamedTextColor.DARK_GRAY));
            }
        }
        // A page of a book holds about fourteen lines; the heading takes two of them.
        List<Component> pages = new ArrayList<>();
        for (int i = 0; i < lines.size() || pages.isEmpty(); i += 10) {
            Component page = head;
            for (int j = i; j < Math.min(lines.size(), i + 10); j++) {
                page = page.append(lines.get(j).decoration(TextDecoration.BOLD, false));
            }
            pages.add(page);
        }
        player.openBook(Book.book(Component.text("Sabotage"), Component.text(plugin.settings().tabletName), pages));
    }

    /** How many sabotages have been triggered this match. */
    public int count() {
        return count;
    }

    public boolean unlocked(SabotageType type) {
        Settings.Ability ability = plugin.settings().ability(type);
        return ability.enabled && plugin.game().elapsed() >= ability.unlockSeconds && !crises.used(type);
    }

    public int unlockedCount() {
        int n = 0;
        for (SabotageType type : SabotageType.values()) {
            if (unlocked(type)) {
                n++;
            }
        }
        return n;
    }

    /** Seconds until the next ability unlocks, or -1 if everything is unlocked. */
    public int nextUnlockIn() {
        int best = -1;
        for (SabotageType type : SabotageType.values()) {
            Settings.Ability ability = plugin.settings().ability(type);
            int wait = ability.unlockSeconds - plugin.game().elapsed();
            if (ability.enabled && wait > 0 && (best < 0 || wait < best)) {
                best = wait;
            }
        }
        return best;
    }

    public int cooldownLeft() {
        return Math.max(0, readyAt - plugin.game().elapsed());
    }

    /** Seconds the running sabotage has left, or 0 when none is running. */
    public int activeLeft() {
        return active != null ? Math.max(0, activeUntil - plugin.game().elapsed()) : 0;
    }

    public SabotageType active() {
        return active;
    }

    /** True while Spawner Lockdown is running and this is one of the mobs it stops. */
    public boolean blocksSpawner(EntityType type) {
        if (active != SabotageType.SPAWNER_LOCKDOWN || !plugin.game().isRunning()) {
            return false;
        }
        Set<EntityType> mobs = plugin.settings().lockdownMobs;
        return mobs.isEmpty() || mobs.contains(type);
    }

    /** Called once per match second. */
    void tick() {
        int now = plugin.game().elapsed();
        plugin.disguises().tick();
        if (active != null && now >= activeUntil) {
            SabotageType over = active;
            active = null;
            finish(over, true);
        }
        if (active == SabotageType.TAG) {
            games.tick(activeLeft());
        }
        if (crises.tick(active, activeLeft(), active == null ? 1 : plugin.settings().ability(active).durationSeconds)) {
            // The crew dealt with it before its time was up.
            SabotageType over = active;
            active = null;
            crises.finish(over, false);
            plugin.hud().update();
        }
        boolean first = announced.isEmpty();
        boolean unlockedSomething = false;
        for (SabotageType type : SabotageType.values()) {
            Settings.Ability ability = plugin.settings().ability(type);
            if (ability.enabled && now >= ability.unlockSeconds && announced.add(type) && ability.unlockSeconds > 0) {
                unlockedSomething = true;
            }
        }
        // The first unlock is news for everyone; the impostors hear it once, and the later ones simply appear in their menu.
        if (unlockedSomething && first) {
            plugin.game().broadcast(Text.prefixed("<dark_red>The impostor can sabotage from now on. Stay alert."));
            for (PlayerData imp : plugin.game().impostors()) {
                Player player = imp.player();
                if (player != null && (imp.alive || ghostMay(imp))) {
                    player.sendMessage(Text.prefixed("<red>You can sabotage now: <white>Sabotage</white> on your tablet. <gray>More of them unlock as the match goes on."));
                    player.playSound(player.getLocation(), Sound.BLOCK_BEACON_POWER_SELECT, 0.6f, 0.7f);
                }
            }
        }
        tickGhosts();
    }

    /** One of the small games has ended by itself, before its second ran out here. */
    void finished(SabotageType type) {
        if (active == type) {
            active = null;
            plugin.hud().update();
        }
    }

    private List<Player> targets(SabotageType type, boolean everyone) {
        boolean includeImpostor = everyone || plugin.settings().ability(type).affectImpostor;
        List<Player> out = new ArrayList<>();
        for (Player player : plugin.game().onlineLiving()) {
            if (includeImpostor || !plugin.game().get(player).isImpostor()) {
                out.add(player);
            }
        }
        return out;
    }

    public void activate(Player player, SabotageType type) {
        GameManager game = plugin.game();
        PlayerData pd = game.get(player);
        if (pd == null || !pd.isImpostor() || !game.isActive()) {
            player.sendMessage(Text.prefixed("<red>Only the impostor can do that."));
            return;
        }
        boolean ghost = !pd.alive;
        if (ghost && !ghostMay(pd)) {
            player.sendMessage(Text.prefixed(ghostRefusal()));
            return;
        }
        Settings.Ability ability = plugin.settings().ability(type);
        if (!ability.enabled) {
            player.sendMessage(Text.prefixed("<red><name> is disabled on this server.", "name", type.display));
            return;
        }
        if (!game.isRunning()) {
            player.sendMessage(Text.prefixed("<red>You cannot sabotage right now."));
            return;
        }
        if (game.elapsed() < ability.unlockSeconds) {
            player.sendMessage(Text.prefixed("<red><name> unlocks in <time>.", "name", type.display,
                    "time", Text.time(ability.unlockSeconds - game.elapsed())));
            return;
        }
        if (active != null) {
            player.sendMessage(Text.prefixed("<red>Another sabotage is still active."));
            return;
        }
        int wait = ghost ? ghostCooldownLeft() : cooldownLeft();
        if (wait > 0) {
            player.sendMessage(Text.prefixed("<red>Sabotage is on cooldown for <time>.", "time", Text.time(wait)));
            return;
        }
        String refusal = crises.refusal(type, false);
        if (refusal != null) {
            player.sendMessage(Text.prefixed(refusal));
            return;
        }

        count++;
        // The living and the eliminated impostors each wait on their own clock.
        int cooldown = ghost ? plugin.settings().ghostSabotageCooldown : plugin.settings().sabotageCooldown;
        if (ghost) {
            ghostReadyAt = game.elapsed() + cooldown;
        } else {
            readyAt = game.elapsed() + cooldown;
        }
        apply(type, false);
        player.sendMessage(Text.prefixed("<gray>Sabotage triggered. Next one in <white><time></white>.", "time", Text.time(cooldown)));
        plugin.hud().update();
    }

    private String ghostRefusal() {
        return !plugin.settings().ghostSabotage ? "<red>Eliminated impostors cannot sabotage on this server."
                : "<red>No impostor is left alive to sabotage for.";
    }

    /**
     * Admin test: runs a sabotage right now, whatever its unlock time or cooldown. It hits every
     * living player (the impostor too, so an admin playing the impostor sees it) and leaves the
     * impostor's cooldown and the sabotage count alone.
     */
    public void test(CommandSender sender, SabotageType type) {
        if (!plugin.game().isRunning()) {
            sender.sendMessage(Text.prefixed(plugin.game().isActive()
                    ? "<red>Sabotages cannot run during the countdown or a meeting."
                    : "<red>Start a match first: <white>/impostor start force"));
            return;
        }
        String refusal = crises.refusal(type, true);
        if (refusal != null) {
            sender.sendMessage(Text.prefixed(refusal));
            return;
        }
        clearEffects();
        apply(type, true);
        sender.sendMessage(Text.prefixed("<gray>Test: <white><name></white> triggered for every living player. "
                + "The impostor's cooldown is unchanged.", "name", type.display));
        plugin.hud().update();
    }

    /** Applies the effect and tells everyone. */
    private void apply(SabotageType type, boolean everyone) {
        GameManager game = plugin.game();
        String extra = null;
        Settings.Ability ability = plugin.settings().ability(type);
        int ticks = ability.durationSeconds * 20;
        switch (type) {
            case BLACKOUT -> {
                for (Player target : targets(type, everyone)) {
                    target.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, ticks, 0, false, false, true));
                    target.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, ticks, 0, false, false, true));
                }
            }
            case EARTHQUAKE -> {
                Settings settings = plugin.settings();
                for (Player target : targets(type, everyone)) {
                    target.addPotionEffect(new PotionEffect(PotionEffectType.MINING_FATIGUE, ticks, settings.fatigueLevel - 1, false, false, true));
                    if (settings.slownessLevel > 0) {
                        target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, ticks, settings.slownessLevel - 1, false, false, true));
                    }
                    if (settings.weaknessLevel > 0) {
                        target.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS, ticks, settings.weaknessLevel - 1, false, false, true));
                    }
                }
            }
            case RUST -> rust(targets(type, everyone));
            case CHAOS -> scatter(targets(type, everyone));
            case RESOURCE_CRISIS -> plugin.tasks().jam(game.elapsed() + ability.durationSeconds);
            case HIDDEN_NAMES -> plugin.hud().hideNametags(true);
            case SCRAMBLE -> plugin.disguises().scramble(targets(type, everyone));
            case SPAWNER_LOCKDOWN -> {
                // Nothing to do now: spawners are refused while this is the active sabotage.
            }
            case PUMPKINS, HOT_POTATO, SNIPER, SPEED, TAG -> games.start(type, targets(type, everyone), Math.max(1, ability.durationSeconds));
            case BUILD_UP, REACTOR, SPILL, SMOTHER, CAVE_IN -> extra = crises.start(type, everyone);
        }
        boolean lasting = !type.instant && ability.durationSeconds > 0;
        if (lasting) {
            active = type;
            // The potato and the shot go off to the tick, on their own clock; this one only has to outlast them.
            boolean ownClock = type == SabotageType.HOT_POTATO || type == SabotageType.SNIPER;
            activeUntil = game.elapsed() + ability.durationSeconds + (ownClock ? 1 : 0);
        }

        // Everyone hears about the sabotage, but never who caused it.
        String duration = !lasting ? "" : ability.durationSeconds >= 120
                ? " (" + Text.time(ability.durationSeconds) + ")" : " (" + ability.durationSeconds + "s)";
        String tagged = type == SabotageType.TAG ? games.tagName() : null;
        switch (type) {
            case HOT_POTATO -> game.broadcastTitle(Text.mm("<red><bold>HOT POTATO!"),
                    Text.mm("<yellow>Drop it, or it blows up! <gray>(" + ability.durationSeconds + "s)"), 3);
            case SNIPER -> game.broadcastTitle(Text.mm("<red><bold>SNIPER! GET DOWN!"), Text.mm("<yellow>Crouch, now!"), 2);
            case SPEED -> game.broadcastTitle(Text.mm("<red><bold>NEED FOR SPEED"),
                    Text.mm("<yellow>Stand still and you explode <gray>" + duration.trim()), 3);
            case TAG -> game.broadcastTitle(Text.mm("<red><bold>TAG!"), Text.mm(tagged == null ? "<yellow>Nobody is it"
                    : "<white><name></white> <yellow>is it <gray>" + duration.trim(), "name", tagged == null ? "" : tagged), 3);
            case BUILD_UP -> game.broadcastTitle(Text.mm("<red><bold>BUILD UP!"),
                    Text.mm("<yellow>Get high, or be eliminated <gray>" + duration.trim()), 3);
            case REACTOR -> game.broadcastTitle(Text.mm("<red><bold>REACTOR MELTDOWN"),
                    Text.mm("<yellow>Hold the Depot and the Signal Fire <gray>" + duration.trim()), 3);
            default -> game.broadcastTitle(Text.mm("<dark_red><bold>SABOTAGE"),
                    Text.mm("<red><name><gray><duration>", "name", type.display, "duration", duration), 3);
        }
        game.broadcast(Text.prefixed("<dark_red>Sabotage! <red><name></red><gray>: <desc><duration>", "name", type.display,
                "desc", type.description, "duration", duration));
        if (extra != null) {
            game.broadcast(Text.prefixed(extra));
        }
        Sfx sound = type == SabotageType.EARTHQUAKE ? Sfx.EARTHQUAKE : Sfx.SABOTAGE;
        for (Player online : plugin.game().audience()) {
            sound.play(plugin, online);
        }
    }

    /** Takes the configured iron items out of every target's inventory. */
    private void rust(List<Player> players) {
        Set<Material> items = plugin.settings().rustItems;
        for (Player target : players) {
            int lost = 0;
            PlayerInventory inventory = target.getInventory();
            for (int slot = 0; slot < inventory.getSize(); slot++) {
                ItemStack item = inventory.getItem(slot);
                if (item != null && items.contains(item.getType())) {
                    lost += item.getAmount();
                    inventory.setItem(slot, null);
                }
            }
            ItemStack cursor = target.getItemOnCursor();
            if (!cursor.isEmpty() && items.contains(cursor.getType())) {
                lost += cursor.getAmount();
                target.setItemOnCursor(null);
            }
            if (lost > 0) {
                target.sendMessage(Text.prefixed("<red>Rust took <white><n></white> of your iron.", "n", String.valueOf(lost)));
                target.playSound(target.getLocation(), Sound.ENTITY_ITEM_BREAK, 0.9f, 0.7f);
            }
        }
    }

    /** Teleports each player to a random nearby spot that is verified safe; players with no safe spot stay put. */
    private void scatter(List<Player> players) {
        Settings settings = plugin.settings();
        for (Player target : players) {
            if (target.isDead()) {
                continue;
            }
            Location destination = SafeLocations.randomNearby(target.getLocation(), settings.chaosMinDistance, settings.chaosMaxDistance);
            if (destination == null || !destination.getWorld().getWorldBorder().isInside(destination)) {
                continue;
            }
            target.leaveVehicle();
            target.setFallDistance(0f);
            Teleports.go(plugin, target, destination);
            target.setFallDistance(0f);
            target.playSound(destination, Sound.ENTITY_ENDERMAN_TELEPORT, 0.8f, 1f);
        }
    }

    /**
     * The Engineer's fix: the running sabotage ends now, as a meeting would end it, and everyone
     * is told an engineer fixed it, never who. False when nothing is running.
     */
    public boolean repair() {
        SabotageType fixed = active;
        if (fixed == null) {
            return false;
        }
        clearEffects();
        plugin.hud().update();
        plugin.game().broadcast(Text.prefixed("<aqua>An engineer fixed the sabotage: <white><name></white>.", "name", fixed.display));
        for (Player online : plugin.game().onlineLiving()) {
            online.playSound(online.getLocation(), Sound.BLOCK_ANVIL_USE, 0.5f, 1.4f);
        }
        return true;
    }

    /** Ends the active sabotage immediately (meetings and match end). */
    public void clearEffects() {
        if (active == null) {
            return;
        }
        switch (active) {
            case BLACKOUT -> remove(PotionEffectType.DARKNESS, PotionEffectType.BLINDNESS);
            case EARTHQUAKE -> remove(PotionEffectType.MINING_FATIGUE, PotionEffectType.SLOWNESS, PotionEffectType.WEAKNESS);
            case RESOURCE_CRISIS -> plugin.tasks().jam(-1);
            default -> finish(active, false);
        }
        active = null;
    }

    /**
     * Puts back what a sabotage changed that does not wear off by itself. ranOut is true when its
     * time is up, and false when a meeting or the end of the match cuts it short: only then does
     * a potato not go off, the shot not come, and whoever is it live.
     */
    private void finish(SabotageType type, boolean ranOut) {
        switch (type) {
            case HIDDEN_NAMES -> plugin.hud().hideNametags(false);
            case SCRAMBLE -> plugin.disguises().endScramble();
            case PUMPKINS, HOT_POTATO, SNIPER, SPEED, TAG -> games.finish(type, ranOut);
            case BUILD_UP, REACTOR -> crises.finish(type, ranOut);
            default -> {
            }
        }
    }

    private void remove(PotionEffectType... types) {
        for (PlayerData pd : plugin.game().participants()) {
            Player player = pd.player();
            if (player != null) {
                for (PotionEffectType type : types) {
                    player.removePotionEffect(type);
                }
            }
        }
    }

    // ------------------------------------------------------------------ menu

    public void openMenu(Player player) {
        PlayerData pd = plugin.game().get(player);
        if (pd != null && pd.isImpostor() && !pd.alive && plugin.game().isActive()) {
            if (ghostMay(pd)) {
                ghostBook(player);
            } else {
                player.sendMessage(Text.prefixed(ghostRefusal()));
            }
            return;
        }
        if (pd == null || !pd.isImpostor() || !pd.alive || !plugin.game().isActive()) {
            player.sendMessage(Text.prefixed("<red>Only the impostor can do that."));
            return;
        }
        Menu menu = new Menu();
        if (plugin.pack().has(player)) {
            // Drawn menu: a card per ability, three to a row, the whole card clickable, and one status line.
            // Only the sabotages this server has: there are more of them than the menu has cards.
            List<SabotageType> shown = new ArrayList<>();
            for (SabotageType type : SabotageType.values()) {
                if (plugin.settings().ability(type).enabled) {
                    shown.add(type);
                }
            }
            List<MenuLayouts.AbilityCard> cards = new ArrayList<>();
            for (SabotageType type : shown) {
                cards.add(card(type));
            }
            String[] overall = overall();
            menu.inventory = Bukkit.createInventory(menu, 54, Icons.title(MenuLayouts.sabotage(plugin.pack().font(), cards,
                    overall[0], Integer.parseInt(overall[1]))));
            int card = 0;
            for (SabotageType type : shown) {
                if (card >= MenuLayouts.SABOTAGE_CARDS) {
                    break;
                }
                // A card this narrow has room for the name only, so its slots hold the tooltip and nothing to see.
                ItemStack item = abilityItem(type);
                ItemStack filler = Icons.filler(true, item.getItemMeta().customName(), item.getItemMeta().lore());
                int first = MenuLayouts.slot(MenuLayouts.thirdRow(card), MenuLayouts.thirdCol(card));
                for (int i = 0; i < MenuLayouts.VOTE_THIRD_WIDTH; i++) {
                    menu.inventory.setItem(first + i, filler);
                    menu.slots.put(first + i, type);
                }
                card++;
            }
        } else {
            // One after the other, over as many rows as it takes.
            menu.inventory = Bukkit.createInventory(menu, (SabotageType.values().length + 8) / 9 * 9, Text.mm("<dark_red>Sabotage"));
            int slot = 0;
            for (SabotageType type : SabotageType.values()) {
                menu.inventory.setItem(slot, abilityItem(type));
                menu.slots.put(slot, type);
                slot++;
            }
        }
        player.openInventory(menu.inventory);
    }

    private ItemStack abilityItem(SabotageType type) {
        ItemStack item = new ItemStack(type.icon);
        ItemMeta meta = item.getItemMeta();
        meta.customName(Text.mm("<red>" + type.display).decoration(TextDecoration.ITALIC, false));
        List<Component> lore = new ArrayList<>();
        lore.add(Text.mm("<gray>" + type.description).decoration(TextDecoration.ITALIC, false));
        lore.add(Text.mm(status(type)).decoration(TextDecoration.ITALIC, false));
        meta.lore(lore);
        item.setItemMeta(meta);
        return item;
    }

    /** One ability's card in the drawn menu: faint when disabled, dim when locked, red when it can be used now. */
    private MenuLayouts.AbilityCard card(SabotageType type) {
        Settings.Ability ability = plugin.settings().ability(type);
        if (!ability.enabled) {
            return new MenuLayouts.AbilityCard(type.card, MenuLayouts.FAINT, false);
        }
        if (plugin.game().elapsed() < ability.unlockSeconds || crises.used(type)) {
            return new MenuLayouts.AbilityCard(type.card, MenuLayouts.DIM, false);
        }
        if (active != null) {
            return new MenuLayouts.AbilityCard(type.card, active == type ? MenuLayouts.YELLOW : MenuLayouts.SOFT, false);
        }
        boolean ready = cooldownLeft() <= 0;
        return new MenuLayouts.AbilityCard(type.card, ready ? MenuLayouts.WHITE : MenuLayouts.SOFT, ready);
    }

    /** The line under the cards: what all abilities share. Returns the text and its colour. */
    private String[] overall() {
        if (active != null) {
            return new String[] {active.display + " is active: " + Text.time(activeLeft()), String.valueOf(MenuLayouts.YELLOW)};
        }
        if (cooldownLeft() > 0) {
            return new String[] {"Cooldown: " + Text.time(cooldownLeft()), String.valueOf(MenuLayouts.YELLOW)};
        }
        if (unlockedCount() == 0) {
            int wait = nextUnlockIn();
            return new String[] {wait >= 0 ? "First unlock in " + Text.time(wait) : "Nothing to use", String.valueOf(MenuLayouts.DIM)};
        }
        return new String[] {"Ready: pick one", String.valueOf(MenuLayouts.GREEN)};
    }

    /** MiniMessage status line for one ability. */
    public String status(SabotageType type) {
        Settings.Ability ability = plugin.settings().ability(type);
        if (!ability.enabled) {
            return "<dark_gray>Disabled";
        }
        int elapsed = plugin.game().elapsed();
        if (elapsed < ability.unlockSeconds) {
            return "<yellow>Locked - unlocks in " + Text.time(ability.unlockSeconds - elapsed);
        }
        if (crises.used(type)) {
            return "<dark_gray>Used - once a match";
        }
        if (active != null) {
            return "<yellow>Waiting - " + active.display + " is active";
        }
        if (cooldownLeft() > 0) {
            return "<yellow>Cooldown " + Text.time(cooldownLeft());
        }
        return "<green>Ready - click to trigger";
    }
}
