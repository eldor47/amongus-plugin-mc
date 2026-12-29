package com.eldor.speedrunimpostor.gui;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.game.SabotageManager.SabotageType;
import com.eldor.speedrunimpostor.game.SpecialRole;
import com.eldor.speedrunimpostor.util.Text;
import com.eldor.speedrunimpostor.util.YamlLines;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * {@code /impostor settings}: the plugin's settings in a menu, for admins. A click changes the
 * value in config.yml or tasks.yml at once, line by line, so the file keeps its comments and
 * layout. Outside a match the plugin reloads a moment later; during one the change waits until
 * the match is over, so a match is never changed halfway.
 */
public final class SettingsMenu {

    public static final String PERMISSION = "speedrunimpostor.settings";

    /** The file a setting lives in. */
    public enum Source {
        CONFIG("config.yml"), TASKS("tasks.yml");

        public final String file;

        Source(String file) {
            this.file = file;
        }
    }

    enum Kind { BOOL, INT, DECIMAL, CHOICE }

    /** One setting in the menu. */
    static final class Entry {
        final Source source;
        final String path;
        final String label;
        final Material icon;
        final Kind kind;
        double min;
        double max;
        double step;
        double big;
        List<String> choices = List.of();
        String note;

        Entry(Source source, String path, String label, Material icon, Kind kind) {
            this.source = source;
            this.path = path;
            this.label = label;
            this.icon = icon;
            this.kind = kind;
        }

        Entry note(String text) {
            this.note = text;
            return this;
        }

        String key() {
            return source.name() + ":" + path;
        }

        boolean seconds() {
            return path.endsWith("seconds");
        }
    }

    /** A page of settings. Its items are settings and pages further down. */
    static final class Page {
        final String title;
        final Material icon;
        final String about;
        final List<Object> items = new ArrayList<>();
        Page parent;

        Page(String title, Material icon, String about) {
            this.title = title;
            this.icon = icon;
            this.about = about;
        }

        Page add(Object item) {
            if (item instanceof Page page) {
                page.parent = this;
            }
            items.add(item);
            return this;
        }
    }

    private final SpeedrunImpostorPlugin plugin;
    /** The files as they ship, with their comments: the defaults, and what a setting is for. */
    private final Map<Source, YamlConfiguration> shipped = new EnumMap<>(Source.class);
    /** The files as they are on disk, read again when they change. */
    private final Map<Source, YamlConfiguration> current = new EnumMap<>(Source.class);
    private final Map<Source, Long> readAt = new EnumMap<>(Source.class);
    /** Settings changed during a match, which take effect when it is over. */
    private final Set<String> pending = new HashSet<>();
    private boolean dirty;
    private BukkitTask reloadTask;
    private Page root;

    public SettingsMenu(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
        for (Source source : Source.values()) {
            YamlConfiguration yaml = new YamlConfiguration();
            try (InputStream in = plugin.getResource(source.file)) {
                if (in != null) {
                    yaml.load(new InputStreamReader(in, StandardCharsets.UTF_8));
                }
            } catch (Exception e) {
                plugin.getLogger().warning("Could not read the shipped " + source.file + " for the settings menu: " + e.getMessage());
            }
            shipped.put(source, yaml);
        }
    }

    // ------------------------------------------------------------------ opening

    public void open(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Text.prefixed("<red>The settings menu is for players in the game. Edit config.yml and tasks.yml, then /impostor reload."));
            return;
        }
        if (!player.hasPermission(PERMISSION)) {
            player.sendMessage(Text.prefixed("<red>Only admins can change the settings."));
            return;
        }
        if (root == null) {
            root = catalog();
        }
        show(player, root);
    }

    private void show(Player player, Page page) {
        View view = new View(page);
        view.inventory = Bukkit.createInventory(view, 54, Text.mm("<dark_gray>Settings" + (page == root ? "" : ": " + page.title)));
        fill(player, view);
        player.openInventory(view.inventory);
    }

    /** The menu a player has open. */
    public final class View implements ClickMenu {
        private final Page page;
        private Inventory inventory;
        private final Map<Integer, Object> slots = new HashMap<>();

        View(Page page) {
            this.page = page;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }

        @Override
        public Runnable actionAt(int slot) {
            return null;
        }

        @Override
        public Runnable actionAt(int slot, ClickType click, Player player) {
            Object item = slots.get(slot);
            if (item == null) {
                return null;
            }
            return () -> clicked(player, this, item, click);
        }
    }

    private static final int BACK = 45;
    private static final int INFO = 49;
    private static final int CLOSE = 53;
    /** Where the pages of the first screen go: two rows, the second one centred. */
    private static final int[] ROOT_SLOTS = {10, 11, 12, 13, 14, 15, 16, 20, 21, 22, 23, 24, 28, 29, 30, 31, 32, 33, 34};

    private void fill(Player player, View view) {
        view.inventory.clear();
        view.slots.clear();
        Page page = view.page;
        for (int i = 0; i < page.items.size(); i++) {
            int slot = page == root ? (i < ROOT_SLOTS.length ? ROOT_SLOTS[i] : -1) : (i < 45 ? i : -1);
            if (slot < 0) {
                break;
            }
            Object item = page.items.get(i);
            view.inventory.setItem(slot, item instanceof Page sub ? pageIcon(sub) : entryIcon(item instanceof Entry e ? e : null));
            view.slots.put(slot, item);
        }
        if (page.parent != null) {
            view.inventory.setItem(BACK, Icons.item(Material.ARROW, Icons.line("<white>Back"), Icons.lines("<gray>To " + page.parent.title)));
            view.slots.put(BACK, "back");
        }
        List<String> info = new ArrayList<>();
        info.add("<gray>Changes are saved to config.yml and");
        info.add("<gray>tasks.yml on the server at once.");
        if (plugin.game().isActive()) {
            info.add("");
            info.add("<gold>A match is on: what you change now");
            info.add("<gold>takes effect when it is over.");
            if (!pending.isEmpty()) {
                info.add("<gold>" + pending.size() + (pending.size() == 1 ? " change is" : " changes are") + " waiting.");
            }
        } else {
            info.add("<gray>They take effect from the next match.");
        }
        info.add("");
        info.add("<dark_gray>Everything else is in the files themselves.");
        view.inventory.setItem(INFO, Icons.item(Material.BOOK, Icons.line("<yellow>" + (page == root ? "Settings" : page.title)), Icons.lines(info.toArray(String[]::new))));
        view.inventory.setItem(CLOSE, Icons.item(Material.BARRIER, Icons.line("<white>Close"), List.of()));
        view.slots.put(CLOSE, "close");
    }

    private ItemStack pageIcon(Page page) {
        List<String> lore = new ArrayList<>(wrap("<gray>", page.about, 40, 4));
        Entry master = page.items.stream().filter(o -> o instanceof Entry e && e.path.endsWith(".enabled") && e.kind == Kind.BOOL)
                .map(o -> (Entry) o).findFirst().orElse(null);
        if (page.parent != root && master != null) {
            lore.add(0, value(master).equals(Boolean.TRUE) ? "<green>On" : "<red>Off");
        }
        lore.add("");
        lore.add("<yellow>Click to open");
        return Icons.item(page.icon, Icons.line("<white>" + page.title), Icons.lines(lore.toArray(String[]::new)));
    }

    private ItemStack entryIcon(Entry entry) {
        Object now = value(entry);
        if (entry.path.equals(com.eldor.speedrunimpostor.world.InvertedWorlds.OPTION)
                && !com.eldor.speedrunimpostor.world.InvertedWorlds.supportedVersion()) {
            return Icons.item(Material.BARRIER, Icons.line("<red>Inverted World Mode: unavailable"),
                    Icons.lines("<gray>Requires Minecraft 26.3.", "<gray>Server: " + Bukkit.getMinecraftVersion()));
        }
        Object def = defaultOf(entry);
        String name = switch (entry.kind) {
            case BOOL -> (Boolean.TRUE.equals(now) ? "<green>" : "<red>") + entry.label + ": " + (Boolean.TRUE.equals(now) ? "On" : "Off");
            default -> "<white>" + entry.label + ": <aqua>" + show(entry, now);
        };
        List<String> lore = new ArrayList<>(wrap("<gray>", describe(entry), 40, 5));
        lore.add("<dark_gray>Default: " + show(entry, def));
        lore.add("");
        switch (entry.kind) {
            case BOOL -> lore.add("<yellow>Click to switch");
            case CHOICE -> lore.add("<yellow>Left-click next, right-click back");
            default -> {
                lore.add("<yellow>Left-click +" + step(entry, entry.step) + ", right-click -" + step(entry, entry.step));
                lore.add("<yellow>Shift: +" + step(entry, entry.big) + " / -" + step(entry, entry.big));
            }
        }
        lore.add("<dark_gray>Q: back to the default");
        if (pending.contains(entry.key())) {
            lore.add("<gold>Takes effect when the match is over");
        }
        lore.add("<dark_gray>" + entry.source.file + ": " + entry.path);
        ItemStack item = Icons.item(entry.icon, Icons.line(name), Icons.lines(lore.toArray(String[]::new)));
        return entry.kind == Kind.BOOL && Boolean.TRUE.equals(now) ? Icons.glint(item) : item;
    }

    // ------------------------------------------------------------------ clicks

    private void clicked(Player player, View view, Object item, ClickType click) {
        if (!player.hasPermission(PERMISSION)) {
            player.closeInventory();
            player.sendMessage(Text.prefixed("<red>Only admins can change the settings."));
            return;
        }
        if ("close".equals(item)) {
            player.closeInventory();
            return;
        }
        if ("back".equals(item)) {
            show(player, view.page.parent);
            return;
        }
        if (item instanceof Page page) {
            show(player, page);
            return;
        }
        if (!(item instanceof Entry entry)) {
            return;
        }
        if (entry.path.equals(com.eldor.speedrunimpostor.world.InvertedWorlds.OPTION)
                && !com.eldor.speedrunimpostor.world.InvertedWorlds.supportedVersion()) {
            player.sendMessage(Text.prefixed("<red>Inverted World Mode requires Minecraft 26.3."));
            return;
        }
        Object next = next(entry, click);
        if (next == null || next.equals(value(entry))) {
            return;
        }
        try {
            store(entry.source, entry.path, next);
        } catch (IOException | IllegalStateException e) {
            player.sendMessage(Text.prefixed("<red>Could not change <setting>: <why>", "setting", entry.path, "why", String.valueOf(e.getMessage())));
            return;
        }
        dirty = true;
        if (plugin.game().isActive()) {
            pending.add(entry.key());
            player.sendActionBar(Text.mm("<gold>" + entry.label + ": " + show(entry, next) + " <gray>(when the match is over)"));
        } else {
            player.sendActionBar(Text.mm("<green>" + entry.label + ": " + show(entry, next)));
            reloadSoon();
        }
        plugin.getLogger().info(player.getName() + " set " + entry.source.file + " " + entry.path + " to " + next + " in the settings menu.");
        fill(player, view);
    }

    /** The value a click makes of the setting, or null for a click that does nothing. */
    private Object next(Entry entry, ClickType click) {
        if (click == ClickType.DROP || click == ClickType.CONTROL_DROP) {
            return defaultOf(entry);
        }
        Object now = value(entry);
        boolean back = click.isRightClick();
        boolean shift = click.isShiftClick();
        if (!click.isLeftClick() && !click.isRightClick()) {
            return null;
        }
        return switch (entry.kind) {
            case BOOL -> !Boolean.TRUE.equals(now);
            case CHOICE -> {
                int at = entry.choices.indexOf(String.valueOf(now));
                int n = entry.choices.size();
                yield entry.choices.get(at < 0 ? 0 : Math.floorMod(at + (back ? -1 : 1), n));
            }
            case INT -> {
                int by = (int) (shift ? entry.big : entry.step) * (back ? -1 : 1);
                int raw = ((Number) now).intValue() + by;
                yield (int) Math.max(entry.min, Math.min(entry.max, raw));
            }
            case DECIMAL -> {
                double by = (shift ? entry.big : entry.step) * (back ? -1 : 1);
                double raw = Math.round((((Number) now).doubleValue() + by) * 1000.0) / 1000.0;
                yield Math.max(entry.min, Math.min(entry.max, raw));
            }
        };
    }

    // ------------------------------------------------------------------ values

    private YamlConfiguration file(Source source) {
        File f = new File(plugin.getDataFolder(), source.file);
        long stamp = f.exists() ? f.lastModified() : -1;
        if (!current.containsKey(source) || readAt.get(source) != stamp) {
            YamlConfiguration yaml = new YamlConfiguration();
            if (f.exists()) {
                try {
                    yaml.load(f);
                } catch (Exception e) {
                    plugin.getLogger().warning(source.file + " could not be read for the settings menu: " + e.getMessage());
                }
            }
            yaml.setDefaults(shipped.get(source));
            current.put(source, yaml);
            readAt.put(source, stamp);
        }
        return current.get(source);
    }

    /** What the setting is in the file now, as the kind of value the menu works with. */
    private Object value(Entry entry) {
        return normal(entry, file(entry.source).get(entry.path));
    }

    private Object defaultOf(Entry entry) {
        return normal(entry, shipped.get(entry.source).get(entry.path));
    }

    private static Object normal(Entry entry, Object raw) {
        return switch (entry.kind) {
            case BOOL -> raw instanceof Boolean b ? b : Boolean.parseBoolean(String.valueOf(raw));
            case INT -> raw instanceof Number n ? n.intValue() : parseOr(raw, (int) entry.min);
            case DECIMAL -> raw instanceof Number n ? n.doubleValue() : (double) parseOr(raw, (int) entry.min);
            case CHOICE -> {
                // An unquoted off is read by YAML as false.
                String s = raw instanceof Boolean b && !b && entry.choices.contains("off") ? "off" : raw == null ? "" : String.valueOf(raw);
                yield s;
            }
        };
    }

    private static int parseOr(Object raw, int fallback) {
        try {
            return Integer.parseInt(String.valueOf(raw).trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static String show(Entry entry, Object value) {
        return switch (entry.kind) {
            case BOOL -> Boolean.TRUE.equals(value) ? "On" : "Off";
            case CHOICE -> String.valueOf(value).isEmpty() ? "(the server's)" : String.valueOf(value);
            case INT -> entry.seconds() ? duration(((Number) value).intValue()) : String.valueOf(value);
            case DECIMAL -> YamlLines.scalar(((Number) value).doubleValue());
        };
    }

    private static String step(Entry entry, double by) {
        if (entry.kind == Kind.DECIMAL) {
            return YamlLines.scalar(by);
        }
        return entry.seconds() ? duration((int) by) : String.valueOf((int) by);
    }

    /** 45 s, 2 min, 1 min 30 s. */
    private static String duration(int seconds) {
        if (seconds < 60) {
            return seconds + " s";
        }
        int m = seconds / 60;
        int s = seconds % 60;
        return m + " min" + (s == 0 ? "" : " " + s + " s");
    }

    /** The menu's own note, or else the comment beside the setting in the shipped file. */
    private String describe(Entry entry) {
        if (entry.note != null) {
            return entry.note;
        }
        YamlConfiguration yaml = shipped.get(entry.source);
        List<String> inline = yaml.getInlineComments(entry.path);
        if (!inline.isEmpty()) {
            return String.join(" ", inline.stream().map(String::strip).toList());
        }
        List<String> above = yaml.getComments(entry.path);
        return String.join(" ", above.stream().filter(s -> s != null && !s.isBlank()).map(String::strip).toList());
    }

    private static List<String> wrap(String colour, String text, int width, int maxLines) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return out;
        }
        StringBuilder line = new StringBuilder();
        for (String word : text.split("\\s+")) {
            if (line.length() > 0 && line.length() + 1 + word.length() > width) {
                out.add(colour + escape(line.toString()));
                line.setLength(0);
                if (out.size() == maxLines) {
                    String last = out.remove(out.size() - 1);
                    out.add(last + "...");
                    return out;
                }
            }
            if (line.length() > 0) {
                line.append(' ');
            }
            line.append(word);
        }
        if (line.length() > 0) {
            out.add(colour + escape(line.toString()));
        }
        return out;
    }

    /** The comments are plain text: a < in them is not to be read as MiniMessage. */
    private static String escape(String text) {
        return text.replace("<", "\\<");
    }

    // ------------------------------------------------------------------ saving and applying

    /**
     * Sets one value in config.yml or tasks.yml on disk, keeping the rest of the file as it is.
     * Nothing is applied: that is for the caller, or for the next reload.
     */
    public void store(Source source, String path, Object value) throws IOException {
        File f = new File(plugin.getDataFolder(), source.file);
        byte[] before = f.exists() ? Files.readAllBytes(f.toPath()) : new byte[0];
        if (!f.exists() && source == Source.CONFIG) {
            plugin.saveDefaultConfig();
            before = Files.readAllBytes(f.toPath());
        }
        String text = YamlLines.set(new String(before, StandardCharsets.UTF_8), path, value);
        byte[] after = text.getBytes(StandardCharsets.UTF_8);
        File tmp = new File(f.getParentFile(), f.getName() + ".tmp");
        Files.write(tmp.toPath(), after);
        try {
            Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
        if (source == Source.TASKS) {
            plugin.editedInGame(source.file, before, after, path, value);
        }
        current.remove(source);
    }

    /** A reload a moment after the last click, so that a row of clicks reloads once. */
    private void reloadSoon() {
        dirty = true;
        if (reloadTask != null) {
            reloadTask.cancel();
        }
        reloadTask = Bukkit.getScheduler().runTaskLater(plugin, this::flush, 40L);
    }

    /** Applies what the menu changed, unless a match is on. Called before a match starts, too. */
    public void flush() {
        if (reloadTask != null) {
            reloadTask.cancel();
            reloadTask = null;
        }
        if (dirty && !plugin.game().isActive() && !plugin.worlds().preparing() && !plugin.game().starting()) {
            plugin.reload();
        }
    }

    /** The match is over: what was changed during it takes effect now. */
    public void matchOver() {
        if (!dirty) {
            return;
        }
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!dirty || plugin.game().isActive()) {
                return;
            }
            int n = pending.size();
            plugin.reload();
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.hasPermission(PERMISSION) && n > 0) {
                    p.sendMessage(Text.prefixed("<gray>The " + (n == 1 ? "setting" : n + " settings") + " changed during the match " + (n == 1 ? "is" : "are") + " in effect now."));
                }
            }
        });
    }

    /** The plugin has read its files again: everything the menu wrote is in effect. */
    public void reloaded() {
        dirty = false;
        pending.clear();
        current.clear();
    }

    /** Marks that a change waits for the end of the match (for a change made with a command). */
    public void changedDuringMatch(Source source, String path) {
        dirty = true;
        pending.add(source.name() + ":" + path);
    }

    // ------------------------------------------------------------------ the catalogue

    private Entry bool(Source s, String path, String label, Material icon) {
        return new Entry(s, path, label, icon, Kind.BOOL);
    }

    private Entry num(Source s, String path, String label, Material icon, int min, int max, int step, int big) {
        Entry e = new Entry(s, path, label, icon, Kind.INT);
        e.min = min;
        e.max = max;
        e.step = step;
        e.big = big;
        return e;
    }

    private Entry dec(Source s, String path, String label, Material icon, double min, double max, double step, double big) {
        Entry e = new Entry(s, path, label, icon, Kind.DECIMAL);
        e.min = min;
        e.max = max;
        e.step = step;
        e.big = big;
        return e;
    }

    private Entry choice(Source s, String path, String label, Material icon, String... choices) {
        Entry e = new Entry(s, path, label, icon, Kind.CHOICE);
        e.choices = List.of(choices);
        return e;
    }

    private static final Source C = Source.CONFIG;
    private static final Source T = Source.TASKS;

    private Page catalog() {
        Page top = new Page("Settings", Material.COMPARATOR, "");

        top.add(new Page("Match", Material.CLOCK, "How long a match is, how many impostors, and the rules everyone plays by.")
                .add(num(C, "match.duration-seconds", "Match length", Material.CLOCK, 300, 7200, 60, 300))
                .add(num(C, "match.min-players", "Players needed to start", Material.PLAYER_HEAD, 1, 20, 1, 5))
                .add(num(C, "match.impostor-count", "Impostors", Material.IRON_SWORD, 1, 5, 1, 1))
                .add(bool(C, "match.announce-impostor-count", "Tell everyone how many impostors", Material.BELL))
                .add(bool(C, "match.crew-wins-when-impostors-gone", "Crew wins when the impostors are out", Material.TOTEM_OF_UNDYING)
                        .note("The crew wins the moment no impostor is left, without having to kill the dragon."))
                .add(num(C, "match.win-scene-seconds", "Winners shown in the meeting room", Material.FIREWORK_ROCKET, 0, 60, 1, 5)
                        .note("After a crew or impostor win. 0 = no scene."))
                .add(dec(C, "match.impostor-repeat-weight", "Same impostor twice", Material.REPEATER, 0, 1, 0.05, 0.25)
                        .note("How much each earlier turn as impostor cuts a player's chance of the next. 1 = plain chance."))
                .add(num(C, "match.start-countdown-seconds", "Countdown before the start", Material.LIGHT, 0, 60, 1, 10))
                .add(bool(C, "match.keep-inventory", "Keep inventory on death", Material.CHEST)
                        .note("An ordinary death (lava, mobs, a fall) keeps the player's items and levels."))
                .add(bool(C, "match.disable-pvp", "No PvP", Material.SHIELD))
                .add(bool(C, "match.hide-tab-list", "Hide the tab list", Material.PAPER))
                .add(bool(C, "match.hide-nametags", "Hide name tags", Material.NAME_TAG))
                .add(bool(C, "match.reset-advancements", "Reset advancements", Material.KNOWLEDGE_BOOK))
                .add(bool(C, "match.prepare-players", "Clear and heal at the start", Material.MILK_BUCKET))
                .add(bool(C, "match.teleport-to-spawn", "Gather everyone at spawn", Material.ENDER_PEARL))
                .add(bool(C, "match.reset-time", "Morning and clear weather at the start", Material.SUNFLOWER))
                .add(num(C, "disconnect.grace-seconds", "Time to rejoin after leaving", Material.OAK_DOOR, 30, 1200, 30, 120)
                        .note("A living player offline longer than this is taken out of the match.")));

        top.add(new Page("Kills and bodies", Material.IRON_SWORD, "The impostor's kill and the bodies it leaves.")
                .add(dec(C, "kill.range", "Kill range", Material.IRON_SWORD, 1, 8, 0.5, 1))
                .add(num(C, "kill.cooldown-seconds", "Kill cooldown", Material.CLOCK, 5, 300, 5, 30))
                .add(num(C, "kill.grace-seconds", "No kills at the start for", Material.GOLDEN_APPLE, 0, 900, 10, 60))
                .add(num(C, "kill.post-meeting-cooldown-seconds", "Kill cooldown after a meeting", Material.BELL, 0, 300, 5, 30))
                .add(bool(C, "kill.require-line-of-sight", "Must see the target", Material.ENDER_EYE))
                .add(bool(C, "kill.sneak-swap-hotkey", "Kill with sneak + F", Material.LEVER))
                .add(bool(C, "kill.drop-victim-inventory", "Victims drop their items", Material.HOPPER))
                .add(dec(C, "kill.report-range", "Report range", Material.SPYGLASS, 1, 16, 0.5, 2))
                .add(dec(C, "kill.body-highlight-range", "Body outline range", Material.GLOWSTONE_DUST, 0, 32, 1, 4))
                .add(dec(C, "kill.body-found-range", "Body found from", Material.SKELETON_SKULL, 0, 32, 1, 4))
                .add(choice(C, "kill.body-pose", "Body pose", Material.ARMOR_STAND, "SLEEPING", "SWIMMING", "STANDING", "SNEAKING")));

        top.add(new Page("Meetings", Material.BELL, "Emergency meetings, the discussion and the vote.")
                .add(num(C, "meeting.calls-per-player", "Emergency calls per player", Material.BELL, 0, 5, 1, 1))
                .add(num(C, "meeting.emergency-meetings", "Shared emergency meetings", Material.LIGHTNING_ROD, 0, 10, 1, 2))
                .add(num(C, "meeting.emergency-cooldown-seconds", "Wait before a call", Material.CLOCK, 0, 600, 10, 60))
                .add(num(C, "meeting.discussion-seconds", "Discussion time", Material.WRITABLE_BOOK, 0, 600, 15, 60))
                .add(choice(C, "meeting.skip-discussion", "Skip to voting needs", Material.FEATHER, "majority", "all", "off")
                        .note("majority = more than half of the living, all = every one of them, off = the discussion always runs out."))
                .add(num(C, "meeting.voting-seconds", "Voting time", Material.PAPER, 5, 300, 5, 30))
                .add(num(C, "meeting.results-seconds", "Results shown for", Material.MAP, 2, 30, 1, 5))
                .add(bool(C, "meeting.end-voting-when-all-voted", "End the vote when all have voted", Material.LIME_DYE))
                .add(bool(C, "meeting.reveal-role-on-eject", "Say if the ejected was the impostor", Material.ENDER_EYE))
                .add(bool(C, "meeting.reveal-special-role-on-eject", "Name the ejected's special role", Material.ENCHANTED_BOOK))
                .add(bool(C, "meeting.show-individual-votes", "Show who voted for whom", Material.NAME_TAG))
                .add(bool(C, "meeting.call-anywhere", "Shared meetings from anywhere", Material.COMPASS))
                .add(bool(C, "meeting.pause-match-timer", "Clock stops during meetings", Material.CLOCK))
                .add(bool(C, "meeting.freeze-world", "World freezes during meetings", Material.BLUE_ICE))
                .add(bool(C, "meeting.eject-animation", "Voted out: shot out of the room", Material.TNT)
                        .note("Everyone watches them fly; the Jester goes up like a firework."))
                .add(num(C, "meeting.return-protection-seconds", "Protection after a meeting", Material.SHIELD, 0, 30, 1, 5))
                .add(num(C, "meeting.blindness-after-seconds", "Blindness after a meeting", Material.INK_SAC, 0, 30, 1, 5))
                .add(bool(C, "meeting.blind-impostors", "Impostors blinded too", Material.BLACK_DYE))
                .add(bool(C, "meeting.bring-spectators", "Ghosts listen in", Material.PHANTOM_MEMBRANE))
                .add(bool(C, "meeting.pause-potion-effects", "Potion effects pause", Material.POTION)));

        Page sabotages = new Page("Sabotages", Material.TNT, "The sabotages, each on or off, when they unlock and how long they last.")
                .add(num(C, "sabotage.cooldown-seconds", "Cooldown between sabotages", Material.CLOCK, 10, 900, 10, 60))
                .add(bool(C, "sabotage.ghost-sabotage", "Dead impostors can sabotage", Material.PHANTOM_MEMBRANE))
                .add(num(C, "sabotage.ghost-cooldown-seconds", "Cooldown for dead impostors", Material.CLOCK, 10, 900, 5, 30))
                .add(bool(C, "sabotage.ghost-needs-living-impostor", "Only while an impostor lives", Material.SKELETON_SKULL));
        Set<String> keepImpostor = Set.of("rust", "chaos", "scramble");
        for (SabotageType type : SabotageType.values()) {
            String base = "sabotage.abilities." + type.configKey;
            Page page = new Page(type.display, type.icon, type.description);
            generated(page, base, keepImpostor.contains(type.configKey) ? Set.of("affect-impostor") : Set.of());
            sabotages.add(page);
        }
        top.add(sabotages);

        Page roles = new Page("Roles", Material.ENCHANTED_BOOK, "The special roles, each on or off, with their timings.")
                .add(bool(C, "roles.enabled", "Special roles", Material.ENCHANTED_BOOK))
                .add(bool(C, "roles.announce", "Tell everyone which roles are in play", Material.BELL))
                .add(num(C, "roles.impostor-role-chance", "Chance of an impostor role (%)", Material.IRON_SWORD, 0, 100, 10, 25))
                .add(num(C, "roles.crew-roles-per-match", "Crew roles per match", Material.SHIELD, 0, 6, 1, 1));
        for (SpecialRole role : SpecialRole.values()) {
            Page page = new Page(role.display() + (role.side() == com.eldor.speedrunimpostor.game.Role.IMPOSTOR ? " (impostor)" : " (crew)"),
                    roleIcon(role), role.description().replaceAll("<[^>]+>", ""));
            generated(page, "roles." + role.id(), Set.of());
            if (role == SpecialRole.MORPHLING) {
                page.add(num(C, "morph.unlock-seconds", "Morph unlocks after", Material.CLOCK, 0, 1800, 30, 120))
                        .add(num(C, "morph.duration-seconds", "Morph lasts", Material.ARMOR_STAND, 5, 300, 5, 30))
                        .add(num(C, "morph.cooldown-seconds", "Morph cooldown", Material.CLOCK, 0, 900, 10, 60))
                        .add(bool(C, "morph.ends-on-kill", "A kill ends the morph", Material.IRON_SWORD));
            }
            roles.add(page);
        }
        top.add(roles);

        top.add(new Page("Tasks", Material.WRITABLE_BOOK, "Tasks, the crew meter, the rewards and the portal locks.")
                .add(bool(C, "tasks.enabled", "Tasks", Material.WRITABLE_BOOK))
                .add(num(T, "active", "Tasks held at a time", Material.PAPER, 1, 3, 1, 1))
                .add(num(T, "goal-per-crewmate", "Crew meter: tasks per crewmate", Material.EXPERIENCE_BOTTLE, 1, 20, 1, 3))
                .add(bool(T, "swap.enabled", "Tasks can be swapped", Material.LEAD))
                .add(num(T, "swap.cooldown-seconds", "Wait between swaps", Material.CLOCK, 0, 600, 10, 60))
                .add(num(T, "out-of-place-seconds", "Replace a task out of reach after", Material.MAP, 0, 600, 10, 60))
                .add(bool(T, "rewards.enabled", "Normal tasks pay out items", Material.GOLD_INGOT))
                .add(bool(T, "inverted-rewards.enabled", "Inverted tasks pay out items", Material.ENDER_PEARL)
                        .note("Separate realm-specific rewards for inverted personal tasks, open bounties and milestones."))
                .add(bool(T, "inverted-rewards.objectives-enabled", "Inverted objectives pay out items", Material.OBSIDIAN))
                .add(bool(T, "stats.enabled", "Stat clues", Material.SPYGLASS))
                .add(num(T, "stats.suspects-left", "Clues always fit at least", Material.PLAYER_HEAD, 1, 10, 1, 1)
                        .note("Clues add up to a short list, never to a name: at least this many living players fit all of them."))
                .add(bool(T, "ghosts.enabled", "Ghost tasks", Material.PHANTOM_MEMBRANE))
                .add(num(T, "ghosts.active", "Tasks a ghost holds", Material.PAPER, 1, 5, 1, 1))
                .add(dec(T, "ghosts.value", "A ghost task counts for", Material.EXPERIENCE_BOTTLE, 0, 2, 0.25, 0.5))
                .add(bool(C, "tasks.locks.enabled", "Portal locks", Material.IRON_BARS)
                        .note("No Nether portal lights and no eye goes into the End portal until the crew meter is far enough."))
                .add(choice(C, "tasks.locks.nether", "Nether portal opens at", Material.OBSIDIAN, percents()))
                .add(choice(C, "tasks.locks.end", "End portal opens at", Material.END_PORTAL_FRAME, percents()))
                .add(bool(C, "tasks.special-rewards.enabled", "Normal objectives pay out items", Material.CHEST))
                .add(bool(C, "tasks.hint-distance", "Hints say how far", Material.COMPASS))
                .add(new Page("Task mix", Material.HOPPER, "How often a new task is of each kind, and of each difficulty. Higher = more often.")
                        .add(num(T, "mix.depot", "Depot deliveries", Material.BARREL, 0, 20, 1, 5))
                        .add(num(T, "mix.den", "Bounties", Material.BONE, 0, 20, 1, 5))
                        .add(num(T, "mix.fire", "Signal Fire", Material.CAMPFIRE, 0, 20, 1, 5))
                        .add(num(T, "mix.dig", "Dig Site", Material.IRON_SHOVEL, 0, 20, 1, 5))
                        .add(num(T, "mix.parkour", "Parkour House", Material.GOLDEN_BOOTS, 0, 20, 1, 5))
                        .add(num(T, "mix.plain", "Plain tasks (own list only)", Material.PAPER, 0, 20, 1, 5))
                        .add(num(T, "weights.easy", "Easy", Material.WOODEN_PICKAXE, 0, 20, 1, 5))
                        .add(num(T, "weights.medium", "Medium", Material.IRON_PICKAXE, 0, 20, 1, 5))
                        .add(num(T, "weights.hard", "Hard", Material.DIAMOND_PICKAXE, 0, 20, 1, 5))
                        .add(num(T, "weights.extreme", "Extreme", Material.NETHERITE_PICKAXE, 0, 20, 1, 5))));

        top.add(new Page("Sites", Material.BEACON, "The Depot, Signal Fire, Dig Site, Bounty Den and Parkour House.")
                .add(bool(T, "sites.enabled", "Sites", Material.BEACON))
                .add(num(T, "sites.min-distance", "Closest to the middle", Material.LEAD, 10, 500, 10, 50))
                .add(num(T, "sites.max-distance", "Furthest from the middle", Material.LEAD, 20, 1000, 10, 50))
                .add(num(T, "sites.reach", "New set beyond", Material.MAP, 50, 2000, 25, 100))
                .add(num(T, "sites.max-per-world", "Sets per dimension", Material.STRUCTURE_BLOCK, 1, 20, 1, 3))
                .add(bool(T, "sites.beams", "Columns of light", Material.END_ROD))
                .add(bool(T, "sites.locator-bar", "On the locator bar", Material.RECOVERY_COMPASS))
                .add(bool(T, "sites.schematics", "Use your schematics", Material.STRUCTURE_BLOCK))
                .add(num(T, "sites.fire-seconds", "Signal Fire burns for", Material.CAMPFIRE, 5, 600, 5, 30))
                .add(num(T, "sites.dig-depth", "Dig Site depth", Material.IRON_SHOVEL, 2, 20, 1, 3))
                .add(new Page("Parkour House", Material.GOLDEN_BOOTS, "The house with the parkour course, and the trip there and back.")
                        .add(bool(T, "sites.parkour.enabled", "Parkour House", Material.GOLDEN_BOOTS))
                        .add(bool(T, "sites.parkour.schematics", "Use your schematics", Material.STRUCTURE_BLOCK))
                        .add(bool(T, "sites.parkour.built-in", "The plugin's own tower", Material.STONE_BRICKS))
                        .add(num(T, "sites.parkour.jumps", "Jumps in the tower", Material.SLIME_BLOCK, 4, 24, 1, 4))
                        .add(bool(T, "sites.parkour.fall-damage", "Fall damage in the house", Material.FEATHER))
                        .add(bool(T, "sites.parkour.teleport", "Teleport there and back", Material.ENDER_PEARL))
                        .add(num(T, "sites.parkour.teleport-warmup-seconds", "Stand still first for", Material.CLOCK, 0, 10, 1, 3))
                        .add(bool(T, "sites.parkour.figure", "Figure where they left", Material.ARMOR_STAND))
                        .add(num(T, "sites.parkour.teleport-cooldown-seconds", "Wait between trips", Material.CLOCK, 0, 600, 5, 30))
                        .add(num(T, "sites.parkour.return-seconds", "Back after the finish in", Material.HEAVY_WEIGHTED_PRESSURE_PLATE, 0, 30, 1, 5))
                        .add(bool(T, "sites.parkour.worldguard.enabled", "WorldGuard region", Material.IRON_DOOR)))
                .add(new Page("Open bounties", Material.BONE, "Named mobs called out to everyone; the first to kill one is paid.")
                        .add(bool(T, "bounties.open.enabled", "Open bounties", Material.BONE))
                        .add(num(T, "bounties.open.first-after-seconds", "First one after", Material.CLOCK, 0, 3600, 30, 120))
                        .add(num(T, "bounties.open.every-seconds", "Then every", Material.CLOCK, 30, 3600, 30, 120))
                        .add(num(T, "bounties.open.lasts-seconds", "Each one lasts", Material.CLOCK, 30, 3600, 30, 120))
                        .add(choice(T, "bounties.open.pays", "Pays from the list", Material.GOLD_INGOT, "easy", "medium", "hard", "extreme"))
                        .add(num(T, "bounties.open.rolls", "Rewards paid", Material.CHEST, 1, 5, 1, 1))));

        top.add(new Page("Extras", Material.COMPASS, "The structure compass, the seed vote, checkpoints, piglin trades, the tablet and the HUD.")
                .add(bool(C, "structure-compass.enabled", "Structure compass", Material.COMPASS))
                .add(bool(C, "structure-compass.show-distance", "Compass shows the distance", Material.MAP))
                .add(bool(C, "structure-compass.menu", "Compass menu on right-click", Material.CHEST))
                .add(bool(C, "structure-compass.stronghold-after-blind", "Compass finds the stronghold later", Material.ENDER_EYE)
                        .note("The stronghold is left out until a player leaves the Nether with the fortress and the bastion done. Off = from the first minute."))
                .add(bool(C, "seed-vote.enabled", "Seed vote", Material.WHEAT_SEEDS))
                .add(num(C, "seed-vote.window-seconds", "Seed vote can be called for", Material.CLOCK, 0, 1800, 30, 300))
                .add(num(C, "seed-vote.vote-seconds", "Seed vote lasts", Material.CLOCK, 10, 300, 5, 30))
                .add(bool(C, "tablet.enabled", "Crew Tablet", Material.WRITABLE_BOOK))
                .add(bool(C, "checkpoints.enabled", "Checkpoints", Material.RESPAWN_ANCHOR))
                .add(bool(C, "checkpoints.override-beds", "Checkpoints over beds", Material.RED_BED))
                .add(num(C, "checkpoints.respawn-countdown-seconds", "Respawn wait", Material.CLOCK, 0, 120, 5, 15))
                .add(bool(C, "checkpoints.show-respawning", "Show who is respawning", Material.NAME_TAG))
                .add(bool(C, "checkpoints.tablet-button", "Checkpoint button on the tablet", Material.STONE_BUTTON))
                .add(num(C, "checkpoints.teleport-cooldown-seconds", "Wait between checkpoint trips", Material.CLOCK, 0, 900, 10, 60))
                .add(bool(C, "piglin-trades.enabled", "Changed piglin trades", Material.GOLD_INGOT))
                .add(bool(C, "piglin-trades.only-during-match", "Only during a match", Material.CLOCK))
                .add(num(C, "piglin-trades.pearl-guarantee", "Pearls at least every", Material.ENDER_PEARL, 0, 20, 1, 3)
                        .note("6 = never more than five trades in a row without pearls. 0 = no guarantee."))
                .add(choice(C, "hud.style", "HUD", Material.ITEM_FRAME, "strip", "sidebar", "both")
                        .note("strip = one line at the top of the screen, sidebar = the detailed sidebar, both = the two together."))
                .add(bool(C, "hud.locator-heads", "Faces on the locator bar", Material.PLAYER_HEAD))
                .add(choice(C, "hud.alive-count", "Alive count drops", Material.SKELETON_SKULL, "found", "meeting", "instant")
                        .note("found = when a crewmate comes near the body or at the next meeting, meeting = only at the next meeting, instant = at once."))
                .add(choice(C, "hud.advancements", "Advancements in chat", Material.KNOWLEDGE_BOOK, "progress", "all", "vanilla", "off")
                        .note("progress = only those that say where a player is, one short line each. all = every one, short. vanilla = the game's own lines."))
                .add(bool(C, "hud.tips", "Tips for new players", Material.LANTERN))
                .add(choice(C, "tablet.layout", "Tablet buttons", Material.NAME_TAG, "labelled", "classic")
                        .note("labelled = an icon and a word on every button. classic = icons alone."))
                .add(choice(C, "hud.notices", "Intel shown", Material.OAK_SIGN, "screen", "chat", "both"))
                .add(num(C, "hud.notice-seconds", "Intel stays on screen", Material.CLOCK, 2, 60, 1, 5)));

        top.add(new Page("World", Material.GRASS_BLOCK, "The match worlds: their border, difficulty and how they are generated.")
                .add(choice(C, "world.difficulty", "Difficulty of the match", Material.ZOMBIE_HEAD, "", "easy", "normal", "hard", "peaceful")
                        .note("(the server's) = what the server's own world was on before the lobby was made peaceful."))
                .add(num(C, "world.border-size-chunks", "World border (chunks across)", Material.IRON_BARS, 0, 1024, 8, 64)
                        .note("64 = 1024 blocks across. 0 = no border."))
                .add(bool(C, "world.border-opens-for-stronghold", "Border opens for the stronghold", Material.END_PORTAL_FRAME))
                .add(choice(C, "world.seed-order", "Seed order", Material.WHEAT_SEEDS, "cycle", "random"))
                .add(bool(C, "world.inverted-world-mode", "Inverted World Mode", Material.WARPED_NYLIUM)
                        .note("Minecraft 26.3 only. Swap Overworld and Nether contents. Plugin-added starting structures, portal-side structures and extra pools are automatically off; saved normal settings stay intact."))
                .add(bool(C, "world.inverted-cavern-fauna", "Inverted cavern animals", Material.WHEAT)
                        .note("Small groups of Overworld animals can appear on dark grass in inverted Nether caverns. Normal matches are unaffected."))
                .add(bool(C, "world.surface-portals", "Nether portals on the surface", Material.OBSIDIAN))
                .add(bool(C, "world.custom-generation.enabled", "The plugin's world changes", Material.GRASS_BLOCK)
                        .note("Off = no plugin-added starting structures or landscaping. Always off in inverted matches; this saved value applies to normal matches."))
                .add(num(C, "world.custom-generation.structure-distance", "Structures near the start (blocks)", Material.BELL, 0, 1000, 10, 50))
                .add(num(C, "world.custom-generation.iron", "Extra iron", Material.RAW_IRON, 0, 10, 1, 2))
                .add(num(C, "world.custom-generation.lava-pools", "Lava pools near the start", Material.LAVA_BUCKET, 0, 10, 1, 2))
                .add(bool(C, "world.custom-generation.lava-pools-when-off", "Lava pools with custom generation off", Material.BUCKET)
                        .note("Always off in inverted matches."))
                .add(bool(C, "world.custom-generation.wood", "Trees near the start", Material.OAK_LOG))
                .add(bool(C, "world.custom-generation.nether-structures", "Nether structures near the portal", Material.NETHER_BRICKS)
                        .note("Always off in inverted matches; naturally generated inverted structures are unaffected."))
                .add(bool(C, "world.custom-generation.nether-open", "Open Nether", Material.NETHERRACK)));

        top.add(new Page("Lobby", Material.RED_BED, "The rules of the lobby, between matches.")
                .add(bool(C, "lobby.peaceful", "Peaceful", Material.POPPY))
                .add(bool(C, "lobby.pvp", "PvP", Material.IRON_SWORD))
                .add(bool(C, "lobby.hunger", "Hunger", Material.COOKED_BEEF))
                .add(bool(C, "lobby.clear-inventory", "Empty inventory after a match", Material.CHEST))
                .add(dec(C, "lobby.gravity", "Gravity", Material.FEATHER, 0.05, 1, 0.05, 0.25))
                .add(bool(C, "lobby.void-rescue.enabled", "Rescue from the void", Material.ENDER_PEARL))
                .add(num(C, "lobby.void-rescue.below-y", "Rescue below height", Material.LADDER, -64, 320, 5, 20))
                .add(bool(C, "lobby.game-room.enabled", "Game room", Material.OAK_DOOR)
                        .note("Whoever stands in the room when a match starts plays; the rest stay in the lobby. Made with /impostor gameroom."))
                .add(num(C, "lobby.game-room.countdown-seconds", "Game room: countdown", Material.CLOCK, 3, 120, 1, 5))
                .add(num(C, "lobby.game-room.return-seconds", "Game room: back in the lobby after", Material.ENDER_PEARL, 0, 300, 5, 30)
                        .note("Seconds after a match until everyone is brought back and the match world is deleted. 0 = only with /impostor reset."))
                .add(bool(C, "lobby.game-room.hide-from-meetings", "Game room: lobby hidden in meetings", Material.GLASS))
                .add(bool(C, "lobby.game-room.stand-ins", "Game room: copies of those who play", Material.ARMOR_STAND)
                        .note("While a match is on, a copy of each of its players stands where they stood in the room."))
                .add(bool(C, "lobby.game-room.spectate", "Game room: click a copy to watch", Material.SPYGLASS)
                        .note("A click on a copy takes a player of the lobby into the match as a spectator. /lobby brings them back."))
                .add(bool(C, "hats.enabled", "Hats", Material.LEATHER_HELMET)));
        return top;
    }

    /** A page for every setting under a section of the shipped config: a switch for each true/false, a number for each number. */
    private void generated(Page page, String base, Set<String> leaveOut) {
        ConfigurationSection section = shipped.get(C).getConfigurationSection(base);
        if (section == null) {
            return;
        }
        for (String key : section.getKeys(false)) {
            if (leaveOut.contains(key)) {
                continue;
            }
            Object v = section.get(key);
            String path = base + "." + key;
            String label = label(key);
            Material icon = key.equals("enabled") ? Material.LEVER : key.endsWith("seconds") || key.equals("seconds") ? Material.CLOCK : key.equals("affect-impostor") ? Material.IRON_SWORD : Material.PAPER;
            if (v instanceof Boolean) {
                page.add(bool(C, path, label, icon));
            } else if (v instanceof Integer i) {
                boolean secs = key.endsWith("seconds");
                int step = secs ? (i <= 10 ? 1 : 5) : 1;
                int big = secs ? (i <= 10 ? 5 : 30) : 5;
                int max = secs ? 3600 : Math.max(100, i * 4);
                page.add(num(C, path, label, icon, 0, max, step, big));
            } else if (v instanceof Double d) {
                page.add(dec(C, path, label, icon, 0, Math.max(64, d * 4), 0.5, 2));
            }
        }
    }

    private static String label(String key) {
        return switch (key) {
            case "enabled" -> "On";
            case "unlock-seconds" -> "Unlocks after";
            case "duration-seconds" -> "Lasts";
            case "affect-impostor" -> "Hits the impostor too";
            case "cooldown-seconds" -> "Cooldown";
            case "seconds" -> "Lasts";
            case "announce" -> "Tell everyone";
            case "min-players" -> "Only with at least this many players";
            case "min-crew" -> "Only with at least this many crewmates";
            case "grace-seconds" -> "Wait before the first kill";
            case "until-minute" -> "Can happen until minute";
            case "range" -> "Range (blocks)";
            case "while-alive" -> "Works while alive";
            case "two-with-one-bolt" -> "One bolt, two kills";
            case "update-seconds" -> "Arrow updates every";
            case "switch-cooldown-seconds" -> "Wait before a new target";
            case "no-tag-back-seconds" -> "No tag back for";
            case "stand-still-seconds" -> "May stand still for";
            default -> Text.pretty(key.replace('-', '_'));
        };
    }

    private static Material roleIcon(SpecialRole role) {
        return switch (role) {
            case JANITOR -> Material.BRUSH;
            case SNIPER -> Material.CROSSBOW;
            case WRAITH -> Material.PHANTOM_MEMBRANE;
            case UNDERDOG -> Material.BONE;
            case MORPHLING -> Material.ARMOR_STAND;
            case POISONER -> Material.SPIDER_EYE;
            case TRAITOR -> Material.GOLDEN_SWORD;
            case SHERIFF -> Material.BOW;
            case TRACKER -> Material.COMPASS;
            case PROTECTOR -> Material.TOTEM_OF_UNDYING;
            case MAYOR -> Material.GOLDEN_HELMET;
            case ENGINEER -> Material.IRON_PICKAXE;
            case SEER -> Material.ENDER_EYE;
            case JESTER -> Material.CAKE;
        };
    }

    private static String[] percents() {
        return new String[]{"0%", "10%", "20%", "25%", "30%", "40%", "50%", "60%", "70%", "75%", "80%", "90%", "100%"};
    }

    /** Every path the menu can change, for the tests and for /impostor settings list. */
    public List<String> paths() {
        if (root == null) {
            root = catalog();
        }
        List<String> out = new ArrayList<>();
        collect(root, out);
        return out;
    }

    private static void collect(Page page, List<String> out) {
        for (Object item : page.items) {
            if (item instanceof Page sub) {
                collect(sub, out);
            } else if (item instanceof Entry e) {
                out.add(e.source.file + " " + e.path);
            }
        }
    }

    /** Logs every setting of the menu that the shipped files do not have: a mistake in the menu. */
    public void check() {
        if (root == null) {
            root = catalog();
        }
        checkPage(root);
    }

    private void checkPage(Page page) {
        for (Object item : page.items) {
            if (item instanceof Page sub) {
                checkPage(sub);
            } else if (item instanceof Entry e && !shipped.get(e.source).contains(e.path)) {
                plugin.getLogger().warning("The settings menu has " + e.path + ", which " + e.source.file + " does not have.");
            }
        }
    }
}
