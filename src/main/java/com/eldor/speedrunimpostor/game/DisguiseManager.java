package com.eldor.speedrunimpostor.game;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.eldor.speedrunimpostor.Settings;
import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.gui.ClickMenu;
import com.eldor.speedrunimpostor.gui.Icons;
import com.eldor.speedrunimpostor.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Lets a player look like someone else: the other player's skin and name, on the name tag,
 * in chat and in the player list. Two things use it: the Morphling's Morph ability and the
 * Identity Scramble sabotage.
 *
 * <p>A disguise swaps the player's profile on the server and has every client draw them
 * again. The real profile is kept here and put back when the disguise ends, at every meeting,
 * when the player is eliminated or leaves, and when the match ends. The plugin's own messages
 * and records always use real names.
 */
public final class DisguiseManager implements Listener {

    /** The player picker for Morph. */
    private static final class MorphMenu implements ClickMenu {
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

    private final SpeedrunImpostorPlugin plugin;
    /** The true profile of everyone who is wearing a disguise right now. */
    private final Map<UUID, PlayerProfile> real = new HashMap<>();
    /** Match second at which each impostor's morph ends. */
    private final Map<UUID, Integer> morphUntil = new HashMap<>();
    /** Match second from which each impostor may morph again. */
    private final Map<UUID, Integer> morphReadyAt = new HashMap<>();
    /** Morphlings an admin made in a running match, who do not wait for the unlock time. */
    private final Set<UUID> unlockedEarly = new HashSet<>();
    private boolean scrambled;

    public DisguiseManager(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
    }

    /** Ends every disguise and forgets all cooldowns (match start and end). */
    public void reset() {
        restoreAll();
        morphReadyAt.clear();
        unlockedEarly.clear();
    }

    // ------------------------------------------------------------------ real identities

    public boolean disguised(Player player) {
        return real.containsKey(player.getUniqueId());
    }

    /** The player's own profile, whatever they look like at the moment. */
    public PlayerProfile realProfile(Player player) {
        PlayerProfile mine = real.get(player.getUniqueId());
        return mine != null ? mine : player.getPlayerProfile();
    }

    /** The player's own name, whatever name they carry at the moment. */
    public String realName(Player player) {
        PlayerProfile mine = real.get(player.getUniqueId());
        return mine != null && mine.getName() != null ? mine.getName() : player.getName();
    }

    // ------------------------------------------------------------------ putting a look on and taking it off

    private void wear(Player player, PlayerProfile look) {
        real.putIfAbsent(player.getUniqueId(), player.getPlayerProfile());
        // The name has to be the other player's exactly: the server takes only ordinary name
        // characters, so nothing invisible can be added to tell the two apart. While a morph
        // lasts there are therefore two players with one name. The server itself looks players
        // up by the name they joined with and is not confused; a plugin that lists players by
        // name may be (spark's ping monitor logs one error and stops until the next restart).
        PlayerProfile fake = Bukkit.createProfileExact(player.getUniqueId(), look.getName());
        fake.setProperties(look.getProperties());
        show(player, fake, look.getName());
    }

    /** Sends the profile to everyone; name is what chat and the player list show, null for the player's own. */
    private void show(Player player, PlayerProfile profile, String name) {
        try {
            player.setPlayerProfile(profile);
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "Could not change how " + realName(player) + " looks.", e);
        }
        player.displayName(name == null ? null : Component.text(name));
        player.playerListName(name == null ? null : Component.text(name));
        // The locator bar shows the face of the look, not of the player.
        plugin.faces().refresh(player);
    }

    /** Gives the player their own skin and name back. Does nothing when they are not disguised. */
    public void restore(Player player) {
        UUID id = player.getUniqueId();
        morphUntil.remove(id);
        PlayerProfile mine = real.remove(id);
        if (mine != null) {
            show(player, mine, null);
        }
    }

    public void restoreAll() {
        scrambled = false;
        morphUntil.clear();
        for (UUID id : new ArrayList<>(real.keySet())) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) {
                restore(player);
            }
        }
        real.clear();
    }

    /** Runs before the server takes the leaving player off its lists, which go by the name they carry. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent event) {
        restore(event.getPlayer());
    }

    // ------------------------------------------------------------------ Identity Scramble

    public boolean scrambled() {
        return scrambled;
    }

    /** Every one of these players takes the skin and name of another of them; nobody keeps their own. */
    public void scramble(List<Player> players) {
        restoreAll();
        if (players.size() < 2) {
            return;
        }
        List<Player> order = new ArrayList<>(players);
        Collections.shuffle(order);
        List<PlayerProfile> looks = new ArrayList<>();
        for (Player player : order) {
            looks.add(player.getPlayerProfile());
        }
        // Each takes the look of the next one round the circle, so no one can end up as themselves.
        for (int i = 0; i < order.size(); i++) {
            PlayerProfile look = looks.get((i + 1) % order.size());
            wear(order.get(i), look);
            order.get(i).sendMessage(Text.prefixed("<gray>You look like <white><name></white> for now.", "name", look.getName()));
        }
        scrambled = true;
    }

    public void endScramble() {
        if (scrambled) {
            restoreAll();
        }
    }

    // ------------------------------------------------------------------ Morph

    /** True when this player has the Morph ability in this match: a living Morphling. */
    public boolean canMorph(Player player) {
        PlayerData pd = plugin.game().get(player);
        return pd != null && pd.alive && pd.isImpostor() && pd.special == SpecialRole.MORPHLING;
    }

    /** An admin has just made this player the Morphling to try it: no unlock time, no cooldown. */
    void readyNow(Player player) {
        morphReadyAt.remove(player.getUniqueId());
        unlockedEarly.add(player.getUniqueId());
    }

    public boolean morphed(Player player) {
        return morphUntil.containsKey(player.getUniqueId());
    }

    /** Why this player cannot morph right now, as a MiniMessage line, or null when they can. */
    public String morphRefusal(Player player) {
        GameManager game = plugin.game();
        Settings settings = plugin.settings();
        if (!game.isRunning()) {
            return "<yellow>Not during a meeting.";
        }
        if (game.elapsed() < settings.morphUnlock && !unlockedEarly.contains(player.getUniqueId())) {
            return "<yellow>Unlocks in " + Text.time(settings.morphUnlock - game.elapsed()) + ".";
        }
        if (scrambled) {
            return "<yellow>Not while identities are scrambled.";
        }
        Integer until = morphUntil.get(player.getUniqueId());
        if (until != null) {
            return "<yellow>You are morphed for another " + Text.time(Math.max(0, until - game.elapsed())) + ".";
        }
        int wait = morphReadyAt.getOrDefault(player.getUniqueId(), 0) - game.elapsed();
        return wait > 0 ? "<yellow>Ready again in " + Text.time(wait) + "." : null;
    }

    /** The tablet button and /morph with no name: change back when morphed, otherwise pick someone. */
    public void openMenu(Player player) {
        if (!canMorph(player)) {
            player.sendMessage(Text.prefixed("<red>Only the Morphling can do that."));
            return;
        }
        if (morphed(player)) {
            restore(player);
            player.sendMessage(Text.prefixed("<gray>You look like yourself again."));
            return;
        }
        String refusal = morphRefusal(player);
        if (refusal != null) {
            player.sendMessage(Text.prefixed(refusal));
            return;
        }
        List<PlayerData> others = targets(player);
        if (others.isEmpty()) {
            player.sendMessage(Text.prefixed("<red>There is nobody to morph into."));
            return;
        }
        MorphMenu menu = new MorphMenu();
        int size = Math.min(54, (others.size() + 8) / 9 * 9);
        menu.inventory = Bukkit.createInventory(menu, size, Text.mm("<dark_red>Morph into..."));
        for (int slot = 0; slot < others.size() && slot < size; slot++) {
            PlayerData target = others.get(slot);
            ItemStack head = Icons.item(Material.PLAYER_HEAD, Icons.line("<red><name>", "name", target.name),
                    Icons.lines("<gray>Everyone sees you with this player's",
                            "<gray>skin and name for " + Text.time(plugin.settings().morphDuration) + "."));
            Player online = target.player();
            if (online != null && head.getItemMeta() instanceof SkullMeta skull) {
                skull.setPlayerProfile(realProfile(online));
                head.setItemMeta(skull);
            }
            menu.inventory.setItem(slot, head);
            menu.actions.put(slot, () -> {
                player.closeInventory();
                morph(player, target.name);
            });
        }
        player.openInventory(menu.inventory);
    }

    /** Living players the impostor can turn into: everyone in the match but themselves, by name. */
    private List<PlayerData> targets(Player player) {
        List<PlayerData> out = new ArrayList<>();
        for (Player other : plugin.game().onlineLiving()) {
            if (!other.equals(player)) {
                out.add(plugin.game().get(other));
            }
        }
        out.sort(Comparator.comparing(pd -> pd.name.toLowerCase()));
        return out;
    }

    public List<String> targetNames(Player player) {
        List<String> names = new ArrayList<>();
        for (PlayerData pd : targets(player)) {
            names.add(pd.name);
        }
        return names;
    }

    /** Turns the impostor into the named living player for the configured time. */
    public void morph(Player player, String name) {
        if (!canMorph(player)) {
            player.sendMessage(Text.prefixed("<red>Only the Morphling can do that."));
            return;
        }
        String refusal = morphRefusal(player);
        if (refusal != null) {
            player.sendMessage(Text.prefixed(refusal));
            return;
        }
        PlayerData target = null;
        for (PlayerData pd : targets(player)) {
            if (pd.name.equalsIgnoreCase(name)) {
                target = pd;
            }
        }
        Player look = target != null ? target.player() : null;
        if (look == null) {
            player.sendMessage(Text.prefixed("<red>You can only morph into a living player in the match."));
            return;
        }
        Settings settings = plugin.settings();
        int now = plugin.game().elapsed();
        wear(player, realProfile(look));
        morphUntil.put(player.getUniqueId(), now + settings.morphDuration);
        morphReadyAt.put(player.getUniqueId(), now + settings.morphDuration + settings.morphCooldown);
        plugin.getLogger().info("Morphling " + realName(player) + " looks like " + target.name);
        player.sendMessage(Text.prefixed("<red>You look like <white><name></white> for <white><time></white>. "
                + "<gray>Use the tablet's Morph button to change back sooner.", "name", target.name, "time", Text.time(settings.morphDuration)));
    }

    /** The impostor made a kill: ends their morph when the server is set up that way. */
    public void killed(Player killer) {
        if (plugin.settings().morphEndsOnKill && morphed(killer)) {
            restore(killer);
            killer.sendMessage(Text.prefixed("<gray>The kill broke your disguise."));
        }
    }

    /** Called once per match second. */
    void tick() {
        int now = plugin.game().elapsed();
        for (Map.Entry<UUID, Integer> morph : new ArrayList<>(morphUntil.entrySet())) {
            Player player = Bukkit.getPlayer(morph.getKey());
            if (player == null) {
                morphUntil.remove(morph.getKey());
            } else if (now >= morph.getValue()) {
                restore(player);
                player.sendMessage(Text.prefixed("<gray>Your disguise wore off. You look like yourself again."));
            } else {
                player.sendActionBar(Text.mm("<red>Morphed: <white><time></white> left", "time", Text.time(morph.getValue() - now)));
            }
        }
    }
}
