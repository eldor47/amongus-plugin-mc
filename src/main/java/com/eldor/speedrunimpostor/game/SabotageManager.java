package com.eldor.speedrunimpostor.game;

import com.eldor.speedrunimpostor.Settings;
import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.hud.Sfx;
import com.eldor.speedrunimpostor.gui.Icons;
import com.eldor.speedrunimpostor.gui.MenuLayouts;
import com.eldor.speedrunimpostor.util.SafeLocations;
import com.eldor.speedrunimpostor.util.Text;
import com.eldor.speedrunimpostor.util.Teleports;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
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

/** Impostor sabotage abilities: temporary, reversible, one at a time. */
public final class SabotageManager {

    public enum SabotageType {
        // In the order they unlock, which is also the order of the menu.
        BLACKOUT("blackout", "blackout", "Blackout", "Blackout", Material.SCULK, 300, 15, false, false, true,
                "Plunges the crew into darkness."),
        RUST("rust", "rust", "Rust", "Rust", Material.RAW_IRON, 420, 0, true, true, true,
                "Everyone's iron crumbles away."),
        HIDDEN_NAMES("hidden-names", "names", "Hidden Names", "No names", Material.NAME_TAG, 480, 45, false, true, true,
                "Nobody's name tag can be seen."),
        EARTHQUAKE("earthquake", "earthquake", "Earthquake", "Quake", Material.COBBLED_DEEPSLATE, 600, 20, false, false, true,
                "Digging, walking and hitting all get weaker."),
        SPAWNER_LOCKDOWN("spawner-lockdown", "lockdown", "Spawner Lockdown", "Lockdown", Material.SPAWNER, 720, 300, false, false, true,
                "Blaze spawners stop working."),
        CHAOS("chaos", "chaos", "Chaos", "Chaos", Material.ENDER_PEARL, 900, 0, true, true, true,
                "Scatters every living player a short distance."),
        SCRAMBLE("scramble", "scramble", "Identity Scramble", "Scramble", Material.ARMOR_STAND, 1080, 30, false, true, false,
                "Everyone swaps skins and name tags."),
        RESOURCE_CRISIS("resource-crisis", "crisis", "Resource Crisis", "Crisis", Material.CHEST, 1200, 60, false, false, true,
                "Jams all task progress.");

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
                        || (type == RUST && key.equals("iron")) || (type == SPAWNER_LOCKDOWN && key.equals("spawners"))) {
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
    private final Set<SabotageType> announced = EnumSet.noneOf(SabotageType.class);
    private SabotageType active;
    private int activeUntil;
    private int readyAt;
    /** The cooldown of the eliminated impostors, which is their own and shorter. */
    private int ghostReadyAt;
    private int count;

    public SabotageManager(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
    }

    public void reset() {
        announced.clear();
        active = null;
        activeUntil = 0;
        readyAt = 0;
        ghostReadyAt = 0;
        count = 0;
    }

    /**
     * True for an eliminated impostor who may still sabotage: only while an impostor is alive to
     * sabotage for, so never in a match with a single impostor.
     */
    public boolean ghostMay(PlayerData pd) {
        return pd != null && pd.isImpostor() && !pd.alive && plugin.settings().ghostSabotage
                && plugin.game().isActive() && !plugin.game().livingImpostors().isEmpty();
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
        Player player = pd.player();
        if (player != null) {
            player.sendMessage(Text.prefixed("<red>You can still sabotage for the impostors who are left: <white>/sabotage</white>. "
                    + "<gray>Your first one is ready in <white><time></white>.", "time", Text.time(plugin.settings().ghostSabotageCooldown)));
        }
    }

    /** How many sabotages have been triggered this match. */
    public int count() {
        return count;
    }

    public boolean unlocked(SabotageType type) {
        Settings.Ability ability = plugin.settings().ability(type);
        return ability.enabled && plugin.game().elapsed() >= ability.unlockSeconds;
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
            undo(active);
            active = null;
        }
        boolean unlockedSomething = false;
        for (SabotageType type : SabotageType.values()) {
            Settings.Ability ability = plugin.settings().ability(type);
            if (ability.enabled && now >= ability.unlockSeconds && announced.add(type) && ability.unlockSeconds > 0) {
                unlockedSomething = true;
                for (PlayerData imp : plugin.game().impostors()) {
                    Player player = imp.player();
                    if (player != null && (imp.alive || ghostMay(imp))) {
                        player.sendMessage(Text.prefixed("<red>New sabotage unlocked: <white><name></white>. <gray>Use /sabotage.", "name", type.display));
                        player.playSound(player.getLocation(), Sound.BLOCK_BEACON_POWER_SELECT, 0.6f, 0.7f);
                    }
                }
            }
        }
        if (unlockedSomething) {
            plugin.game().broadcast(Text.prefixed("<dark_red>The impostor has gained a new sabotage ability. Stay alert."));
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
     * A ghost cannot click in a menu, so an eliminated impostor gets the list in chat, each
     * sabotage that is ready as a button.
     */
    private void ghostList(Player player) {
        int wait = ghostCooldownLeft();
        Component line = Text.prefixed(wait > 0 ? "<gray>Sabotage is ready in <white><time></white>: " : active != null
                ? "<gray>Waiting for <white><name></white> to end: " : "<gray>Click a sabotage: ",
                "time", Text.time(wait), "name", active != null ? active.display : "");
        boolean ready = wait <= 0 && active == null && plugin.game().isRunning();
        int elapsed = plugin.game().elapsed();
        for (SabotageType type : SabotageType.values()) {
            Settings.Ability ability = plugin.settings().ability(type);
            if (!ability.enabled) {
                continue;
            }
            if (elapsed < ability.unlockSeconds) {
                line = line.append(Component.text(type.display + " (" + Text.time(ability.unlockSeconds - elapsed) + ") ", NamedTextColor.DARK_GRAY));
            } else if (ready) {
                line = line.append(Component.text("[" + type.display + "]", NamedTextColor.RED)
                        .clickEvent(ClickEvent.runCommand("/sabotage " + type.command))
                        .hoverEvent(HoverEvent.showText(Component.text(type.description)))).append(Component.space());
            } else {
                line = line.append(Component.text(type.display + " ", NamedTextColor.GRAY));
            }
        }
        player.sendMessage(line);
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
        clearEffects();
        apply(type, true);
        sender.sendMessage(Text.prefixed("<gray>Test: <white><name></white> triggered for every living player. "
                + "The impostor's cooldown is unchanged.", "name", type.display));
        plugin.hud().update();
    }

    /** Applies the effect and tells everyone. */
    private void apply(SabotageType type, boolean everyone) {
        GameManager game = plugin.game();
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
        }
        boolean lasting = !type.instant && ability.durationSeconds > 0;
        if (lasting) {
            active = type;
            activeUntil = game.elapsed() + ability.durationSeconds;
        }

        // Everyone hears about the sabotage, but never who caused it.
        String duration = !lasting ? "" : ability.durationSeconds >= 120
                ? " (" + Text.time(ability.durationSeconds) + ")" : " (" + ability.durationSeconds + "s)";
        game.broadcastTitle(Text.mm("<dark_red><bold>SABOTAGE"), Text.mm("<red><name><gray><duration>", "name", type.display, "duration", duration), 3);
        game.broadcast(Text.prefixed("<dark_red>Sabotage! <red><name></red><gray>: <desc><duration>", "name", type.display,
                "desc", type.description, "duration", duration));
        Sfx sound = type == SabotageType.EARTHQUAKE ? Sfx.EARTHQUAKE : Sfx.SABOTAGE;
        for (Player online : Bukkit.getOnlinePlayers()) {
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

    /** Ends the active sabotage immediately (meetings and match end). */
    public void clearEffects() {
        if (active == null) {
            return;
        }
        switch (active) {
            case BLACKOUT -> remove(PotionEffectType.DARKNESS, PotionEffectType.BLINDNESS);
            case EARTHQUAKE -> remove(PotionEffectType.MINING_FATIGUE, PotionEffectType.SLOWNESS, PotionEffectType.WEAKNESS);
            case RESOURCE_CRISIS -> plugin.tasks().jam(-1);
            default -> undo(active);
        }
        active = null;
    }

    /** Puts back what a sabotage changed that does not wear off by itself. */
    private void undo(SabotageType type) {
        switch (type) {
            case HIDDEN_NAMES -> plugin.hud().hideNametags(false);
            case SCRAMBLE -> plugin.disguises().endScramble();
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
                ghostList(player);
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
            // Drawn menu: a card per ability in two columns, the whole card clickable, and one status line.
            List<MenuLayouts.AbilityCard> cards = new ArrayList<>();
            for (SabotageType type : SabotageType.values()) {
                cards.add(card(type));
            }
            String[] overall = overall();
            menu.inventory = Bukkit.createInventory(menu, 54, Icons.title(MenuLayouts.sabotage(plugin.pack().font(), cards,
                    overall[0], Integer.parseInt(overall[1]))));
            int card = 0;
            for (SabotageType type : SabotageType.values()) {
                if (card >= MenuLayouts.SABOTAGE_CARDS) {
                    break;
                }
                ItemStack item = abilityItem(type);
                ItemStack filler = Icons.filler(true, item.getItemMeta().customName(), item.getItemMeta().lore());
                int first = MenuLayouts.slot(MenuLayouts.voteRow(card), MenuLayouts.voteCol(card));
                for (int i = 0; i < MenuLayouts.BUTTON_WIDTH; i++) {
                    menu.inventory.setItem(first + i, i == 0 ? item : filler);
                    menu.slots.put(first + i, type);
                }
                card++;
            }
        } else {
            menu.inventory = Bukkit.createInventory(menu, 9, Text.mm("<dark_red>Sabotage"));
            // Side by side in the middle of the row.
            int slot = Math.max(0, (9 - SabotageType.values().length) / 2);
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
        if (plugin.game().elapsed() < ability.unlockSeconds) {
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
        if (active != null) {
            return "<yellow>Waiting - " + active.display + " is active";
        }
        if (cooldownLeft() > 0) {
            return "<yellow>Cooldown " + Text.time(cooldownLeft());
        }
        return "<green>Ready - click to trigger";
    }
}
