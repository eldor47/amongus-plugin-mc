package com.eldor.speedrunimpostor.hud;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.game.GameManager;
import com.eldor.speedrunimpostor.game.GameState;
import com.eldor.speedrunimpostor.game.PlayerData;
import com.eldor.speedrunimpostor.game.SpecialRole;
import com.eldor.speedrunimpostor.game.TaskManager.PlayerTask;
import com.eldor.speedrunimpostor.util.Text;
import io.papermc.paper.scoreboard.numbers.NumberFormat;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Score;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The on-screen HUD. It has two parts:
 * <ul>
 *   <li>the strip: one compact line at the top of the screen, carried by a boss bar. Players
 *       with the HUD resource pack see icons on a small panel; everyone else gets plain text.</li>
 *   <li>the sidebar: the detailed list, hidden by default and opened per player with /hud.</li>
 * </ul>
 * Every player gets their own boss bar and scoreboard, so the impostor's private information
 * (cooldowns, abilities) is only ever sent to the impostor.
 */
public final class HudManager {

    private static final String OBJECTIVE = "sri_hud";
    private static final String TEAM = "sri_players";
    private static final Key FONT = Key.key(HudFont.NAMESPACE, HudFont.FONT);

    private static final int WHITE = 0xFFFFFF;
    private static final int DIM = 0x8C8C9A;
    private static final int YELLOW = 0xFFD75E;
    private static final int RED = 0xFF5C5C;
    private static final int GREEN = 0x66E07A;
    private static final int AQUA = 0x5CD6FF;

    private final SpeedrunImpostorPlugin plugin;
    private final Map<UUID, Scoreboard> boards = new HashMap<>();
    private final Map<UUID, Integer> lineCounts = new HashMap<>();
    private final Map<UUID, BossBar> strips = new HashMap<>();
    /** Lines of intel on screen right now, by player, oldest first. */
    private final Map<UUID, List<BossBar>> notices = new HashMap<>();
    /** More lines than this at once would cover the view. */
    private static final int MAX_NOTICES = 3;
    /** True while the Hidden Names sabotage has every name tag switched off. */
    private boolean namesHidden;
    /** Players who used /hud to flip the sidebar away from the configured default. */
    private final Set<UUID> sidebarFlipped = new HashSet<>();

    public HudManager(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
    }

    public void attachAll() {
        for (Player player : plugin.game().audience()) {
            attach(player);
        }
    }

    public void attach(Player player) {
        Scoreboard board = Bukkit.getScoreboardManager().getNewScoreboard();
        Objective objective = board.registerNewObjective(OBJECTIVE, Criteria.DUMMY,
                Text.mm("<red><bold><title>", "title", plugin.settings().hudTitle));
        if (sidebarVisible(player)) {
            objective.setDisplaySlot(DisplaySlot.SIDEBAR);
        }
        objective.numberFormat(NumberFormat.blank());
        applyNametags(board, namesHidden || plugin.settings().hideNametags);
        boards.put(player.getUniqueId(), board);
        lineCounts.put(player.getUniqueId(), 0);
        player.setScoreboard(board);
        if (plugin.settings().hudStrip) {
            BossBar strip = BossBar.bossBar(Component.empty(), 1f, BossBar.Color.BLUE, BossBar.Overlay.PROGRESS);
            BossBar old = strips.put(player.getUniqueId(), strip);
            if (old != null) {
                player.hideBossBar(old);
            }
            player.showBossBar(strip);
        }
        render(player);
    }

    /** True while nobody's name tag is shown: the Hidden Names sabotage, or the setting. */
    public boolean nametagsHidden() {
        return namesHidden || plugin.settings().hideNametags;
    }

    /** Switches every participant's name tag off for everyone, or back to what the config says. */
    public void hideNametags(boolean hide) {
        namesHidden = hide;
        for (Scoreboard board : boards.values()) {
            applyNametags(board, hide || plugin.settings().hideNametags);
        }
        // Without name tags the locator bar does not tell anyone apart either.
        plugin.faces().refreshAll();
    }

    /** Name tags are hidden by a team on the viewer's own scoreboard that holds every participant's name. */
    private void applyNametags(Scoreboard board, boolean hidden) {
        Team team = board.getTeam(TEAM);
        if (!hidden) {
            if (team != null) {
                team.unregister();
            }
            return;
        }
        if (team == null) {
            team = board.registerNewTeam(TEAM);
            team.setOption(Team.Option.NAME_TAG_VISIBILITY, Team.OptionStatus.NEVER);
            // Sharing a team must not let anyone see through an invisibility potion.
            team.setCanSeeFriendlyInvisibles(false);
        }
        for (PlayerData pd : plugin.game().participants()) {
            team.addEntry(pd.name);
        }
    }

    /**
     * Puts a line of text near the top of the player's screen for a few seconds, under the
     * strip. It is a boss bar like the strip, and blue, because that is the bar the resource
     * pack makes invisible: with the pack only the text shows.
     */
    public void notice(Player player, Component text, int seconds) {
        UUID id = player.getUniqueId();
        BossBar bar = BossBar.bossBar(text, 1f, BossBar.Color.BLUE, BossBar.Overlay.PROGRESS);
        List<BossBar> shown = notices.computeIfAbsent(id, key -> new ArrayList<>());
        while (shown.size() >= MAX_NOTICES) {
            player.hideBossBar(shown.remove(0));
        }
        shown.add(bar);
        player.showBossBar(bar);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            List<BossBar> left = notices.get(id);
            Player online = Bukkit.getPlayer(id);
            if (left != null && left.remove(bar) && online != null) {
                online.hideBossBar(bar);
            }
        }, seconds * 20L);
    }

    private void clearNotices(UUID id) {
        List<BossBar> shown = notices.remove(id);
        Player player = Bukkit.getPlayer(id);
        if (shown != null && player != null) {
            for (BossBar bar : shown) {
                player.hideBossBar(bar);
            }
        }
    }

    public void detachAll() {
        namesHidden = false;
        for (UUID id : List.copyOf(notices.keySet())) {
            clearNotices(id);
        }
        for (UUID id : boards.keySet()) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) {
                player.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
            }
        }
        for (Map.Entry<UUID, BossBar> strip : strips.entrySet()) {
            Player player = Bukkit.getPlayer(strip.getKey());
            if (player != null) {
                player.hideBossBar(strip.getValue());
            }
        }
        boards.clear();
        lineCounts.clear();
        strips.clear();
    }

    public void forget(Player player) {
        clearNotices(player.getUniqueId());
        boards.remove(player.getUniqueId());
        lineCounts.remove(player.getUniqueId());
        BossBar strip = strips.remove(player.getUniqueId());
        if (strip != null) {
            player.hideBossBar(strip);
        }
    }

    public boolean sidebarVisible(Player player) {
        return plugin.settings().hudSidebar != sidebarFlipped.contains(player.getUniqueId());
    }

    /** /hud: opens or closes the detailed sidebar for one player. Returns true when it is now open. */
    public boolean toggleSidebar(Player player) {
        UUID id = player.getUniqueId();
        if (!sidebarFlipped.remove(id)) {
            sidebarFlipped.add(id);
        }
        boolean visible = sidebarVisible(player);
        Scoreboard board = boards.get(id);
        Objective objective = board != null ? board.getObjective(OBJECTIVE) : null;
        if (objective != null) {
            objective.setDisplaySlot(visible ? DisplaySlot.SIDEBAR : null);
            render(player);
        }
        return visible;
    }

    public void update() {
        for (UUID id : boards.keySet()) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) {
                render(player);
            }
        }
    }

    private void render(Player player) {
        renderStrip(player);
        Scoreboard board = boards.get(player.getUniqueId());
        Objective objective = board != null ? board.getObjective(OBJECTIVE) : null;
        if (objective == null || !sidebarVisible(player)) {
            return;
        }
        List<Component> lines = lines(player);
        for (int i = 0; i < lines.size(); i++) {
            Score score = objective.getScore("sri_line_" + i);
            score.setScore(lines.size() - i);
            score.customName(lines.get(i));
        }
        int previous = lineCounts.getOrDefault(player.getUniqueId(), 0);
        for (int i = lines.size(); i < previous; i++) {
            board.resetScores("sri_line_" + i);
        }
        lineCounts.put(player.getUniqueId(), lines.size());
    }

    // ------------------------------------------------------------------ strip

    private void renderStrip(Player player) {
        BossBar strip = strips.get(player.getUniqueId());
        if (strip == null) {
            return;
        }
        GameManager game = plugin.game();
        strip.name(plugin.pack().has(player) ? iconStrip(player) : textStrip(player));
        // Only players without the pack can see the bar itself; for them it drains with the clock.
        strip.progress(game.state() == GameState.STARTING ? 1f
                : Math.max(0f, Math.min(1f, game.remaining() / (float) plugin.settings().durationSeconds)));
    }

    /** The strip for players who have the resource pack: icons and numbers on a small panel. */
    private Component iconStrip(Player viewer) {
        GameManager game = plugin.game();
        PlayerData pd = game.get(viewer);
        HudFont.Line line = plugin.pack().font().line();

        if (game.state() == GameState.STARTING) {
            line.glyph(HudFont.CLOCK).space(2).color(YELLOW).number(Text.time(game.countdown()));
            return glyphs(line);
        }

        if (pd != null && !pd.alive) {
            line.glyph(HudFont.GHOST).space(5);
        }
        if (pd != null && plugin.settings().hudRole) {
            Badge badge = badge(pd);
            line.color(pd.alive ? badge.color() : DIM).text(badge.label()).space(5);
        }
        int remaining = game.remaining();
        line.color(WHITE).glyph(HudFont.CLOCK).space(2)
                .color(game.state() == GameState.MEETING ? DIM : remaining <= 60 ? RED : remaining <= 300 ? YELLOW : WHITE)
                .number(Text.time(remaining));

        if (plugin.settings().tasksEnabled) {
            int[] meter = plugin.tasks().meter();
            int level = meter[1] <= 0 ? 0 : meter[0] * HudFont.BAR_LEVELS / meter[1];
            if (meter[0] > 0) {
                level = Math.max(1, level);
            }
            line.space(5).color(WHITE).glyph(HudFont.TASKS).space(2)
                    .color(plugin.tasks().jammed() ? RED : meter[1] > 0 && meter[0] >= meter[1] ? GREEN : AQUA)
                    .glyph(HudFont.bar(level));
        }

        line.space(5).color(WHITE).glyph(HudFont.CREW).space(2)
                .number(String.valueOf(game.participants().size() - game.publicDeadCount()));

        if (pd != null && pd.alive && pd.isImpostor()) {
            // Private section: this boss bar belongs to the impostor alone.
            int killWait = pd.killReadyAt - game.elapsed();
            line.space(5);
            cooldown(line, HudFont.KILL, killWait > 0 ? Text.time(killWait) : null, false);

            line.space(5);
            if (plugin.sabotage().unlockedCount() == 0) {
                line.color(WHITE).glyph(HudFont.LOCK).space(2).color(DIM).number(Text.time(plugin.sabotage().nextUnlockIn()));
            } else if (plugin.sabotage().active() != null) {
                cooldown(line, HudFont.SABOTAGE, Text.time(plugin.sabotage().activeLeft()), true);
            } else {
                int wait = plugin.sabotage().cooldownLeft();
                cooldown(line, HudFont.SABOTAGE, wait > 0 ? Text.time(wait) : null, false);
            }
        }
        return glyphs(line);
    }

    private static final int GOLD = 0xFFB347;
    private static final int PINK = 0xE58CFF;

    /** The player's own role as the strip shows it: what it says, its colour, and that colour as a MiniMessage tag. */
    private record Badge(String label, int color, String tag) {
    }

    /**
     * Only ever on the player's own strip, which nobody else is sent: the special role's name
     * when they have one (SHERIFF, JANITOR ...), else IMPOSTOR or CREWMATE. Impostor roles are
     * red, crew roles gold, the Jester pink, a plain crewmate aqua.
     */
    private static Badge badge(PlayerData pd) {
        if (pd.special == SpecialRole.JESTER) {
            return new Badge("JESTER", PINK, "<#E58CFF>");
        }
        String label = pd.special != null ? pd.special.display().toUpperCase(Locale.ROOT)
                : pd.isImpostor() ? "IMPOSTOR" : "CREWMATE";
        if (pd.isImpostor()) {
            return new Badge(label, RED, "<#FF5C5C>");
        }
        return pd.special != null ? new Badge(label, GOLD, "<#FFB347>") : new Badge(label, AQUA, "<#5CD6FF>");
    }

    /** An ability icon followed by its timer, or by a green tick when it is ready (time == null). */
    private void cooldown(HudFont.Line line, char icon, String time, boolean running) {
        if (time == null) {
            line.color(WHITE).glyph(icon).space(2).color(GREEN).glyph(HudFont.TICK);
        } else if (running) {
            line.color(WHITE).glyph(icon).space(2).color(YELLOW).number(time);
        } else {
            line.color(DIM).glyph(icon).space(2).number(time);
        }
    }

    private Component glyphs(HudFont.Line line) {
        TextComponent.Builder out = Component.text().font(FONT).shadowColor(ShadowColor.none());
        for (HudFont.Run run : line.build()) {
            out.append(Component.text(run.text(), TextColor.color(run.color())));
        }
        return out.build();
    }

    /** The strip for players without the resource pack. */
    private Component textStrip(Player viewer) {
        GameManager game = plugin.game();
        PlayerData pd = game.get(viewer);
        if (game.state() == GameState.STARTING) {
            return Text.mm("<yellow>Starting in <white><n>", "n", String.valueOf(game.countdown()));
        }
        StringBuilder text = new StringBuilder();
        if (pd != null && !pd.alive) {
            text.append("<dark_gray>Ghost | ");
        }
        if (pd != null && plugin.settings().hudRole) {
            Badge badge = badge(pd);
            text.append(pd.alive ? badge.tag() + "<bold>" + badge.label() + "</bold>" : "<dark_gray>" + badge.label()).append(" <dark_gray>| ");
        }
        int remaining = game.remaining();
        text.append(game.state() == GameState.MEETING ? "<gray>" : remaining <= 60 ? "<red>" : remaining <= 300 ? "<yellow>" : "<white>")
                .append(Text.time(remaining));
        if (plugin.settings().tasksEnabled) {
            int[] meter = plugin.tasks().meter();
            text.append(" <dark_gray>| <gray>Tasks ").append(plugin.tasks().jammed() ? "<red>" : "<aqua>")
                    .append(meter[0]).append('/').append(meter[1]);
        }
        text.append(" <dark_gray>| <gray>Alive <green>").append(game.participants().size() - game.publicDeadCount());
        if (pd != null && pd.alive && pd.isImpostor()) {
            int killWait = pd.killReadyAt - game.elapsed();
            text.append(" <dark_gray>| <gray>Kill ").append(killWait > 0 ? "<yellow>" + Text.time(killWait) : "<green>ready");
            int wait = plugin.sabotage().cooldownLeft();
            text.append(" <dark_gray>| <gray>Sabotage ").append(plugin.sabotage().unlockedCount() == 0
                    ? "<dark_gray>locked " + Text.time(plugin.sabotage().nextUnlockIn())
                    : plugin.sabotage().active() != null ? "<yellow>active"
                    : wait > 0 ? "<yellow>" + Text.time(wait) : "<green>ready");
        }
        return Text.mm(text.toString());
    }

    // ------------------------------------------------------------------ sidebar

    private List<Component> lines(Player viewer) {
        GameManager game = plugin.game();
        PlayerData pd = game.get(viewer);
        List<Component> lines = new ArrayList<>();

        if (game.state() == GameState.STARTING) {
            lines.add(Text.mm("<yellow>Starting in <white><n>", "n", String.valueOf(game.countdown())));
            lines.add(Component.empty());
            lines.add(Text.mm("<gray>Players: <white><n>", "n", String.valueOf(game.participants().size())));
            return lines;
        }

        lines.add(Text.mm(game.impostorsKnownGone() ? "<gray>Impostor: <green>ELIMINATED" : "<gray>Impostor: <red>UNKNOWN"));
        // The sidebar holds 15 lines at most, so the meeting line takes the place of a spacer.
        lines.add(game.state() == GameState.MEETING
                ? Text.mm("<yellow><bold>MEETING</bold> <white><phase> <time>", "phase", Text.pretty(plugin.meetings().phase().name()),
                        "time", Text.time(plugin.meetings().secondsLeft()))
                : Component.empty());
        lines.add(Text.mm("<gray>Time left: <white><time>", "time", Text.time(game.remaining())));
        int dead = game.publicDeadCount();
        lines.add(Text.mm("<gray>Alive: <green><n>", "n", String.valueOf(game.participants().size() - dead)));
        lines.add(Text.mm("<gray>Eliminated: <red><n>", "n", String.valueOf(dead)));
        lines.add(Component.empty());
        if (plugin.settings().tasksEnabled) {
            int[] meter = plugin.tasks().meter();
            lines.add(Text.mm("<gray>Crew tasks: <aqua><done>/<total>" + (plugin.tasks().jammed() ? " <red>JAMMED" : ""),
                    "done", String.valueOf(meter[0]), "total", String.valueOf(meter[1])));
        }
        lines.add(plugin.settings().meetingsPerPlayer > 0
                ? Text.mm("<gray>Your meeting calls: <white><n>", "n", String.valueOf(pd != null && pd.alive ? pd.meetingsLeft : 0))
                : Text.mm("<gray>Meetings left: <white><n>", "n", String.valueOf(game.emergencyLeft())));
        int nextUnlock = plugin.sabotage().nextUnlockIn();
        lines.add(nextUnlock > 0
                ? Text.mm("<gray>New sabotage in: <white><time>", "time", Text.time(nextUnlock))
                : Text.mm("<gray>Phase: <white><phase>", "phase", phaseName()));

        if (pd == null) {
            return lines;
        }
        lines.add(Component.empty());
        if (!pd.alive) {
            lines.add(Text.mm("<dark_gray>You are a ghost"));
            if (plugin.sabotage().ghostMay(pd)) {
                int wait = plugin.sabotage().ghostCooldownLeft();
                lines.add(Text.mm("<gray>Sabotage: " + (plugin.sabotage().unlockedCount() == 0 ? "<dark_gray>LOCKED"
                        : plugin.sabotage().active() != null ? "<yellow>ACTIVE" : wait > 0 ? "<yellow>" + Text.time(wait) : "<green>READY")));
            } else if (!pd.isImpostor() && !pd.tasks.isEmpty() && plugin.settings().tasksEnabled) {
                lines.add(Text.mm("<aqua>Ghost tasks"));
                for (PlayerTask task : pd.tasks) {
                    String progress = task.def.amount > 1 ? " " + task.progress + "/" + task.def.amount : "";
                    lines.add(Text.mm("<white><task><gray><progress>", "task", task.def.name, "progress", progress));
                }
            }
        } else if (pd.isImpostor()) {
            // Private section: this scoreboard belongs to the impostor alone.
            lines.add(Text.mm("<red><bold>YOU ARE THE IMPOSTOR"));
            int killWait = pd.killReadyAt - game.elapsed();
            lines.add(killWait > 0 ? Text.mm("<gray>Kill: <yellow><time>", "time", Text.time(killWait)) : Text.mm("<gray>Kill: <green>READY"));
            int sabotageWait = plugin.sabotage().cooldownLeft();
            int unlocked = plugin.sabotage().unlockedCount();
            String sabotage = unlocked == 0 ? "<dark_gray>LOCKED"
                    : plugin.sabotage().active() != null ? "<yellow>ACTIVE"
                    : sabotageWait > 0 ? "<yellow>" + Text.time(sabotageWait) : "<green>READY";
            lines.add(Text.mm("<gray>Sabotage: " + sabotage + " <dark_gray>(" + unlocked + " unlocked)"));
            if (nextUnlock > 0) {
                lines.add(Text.mm("<gray>Phase: <white><phase>", "phase", phaseName()));
            }
        } else if (!pd.tasks.isEmpty() && plugin.settings().tasksEnabled) {
            lines.add(Text.mm("<aqua>Your tasks"));
            for (PlayerTask task : pd.tasks) {
                String progress = task.def.amount > 1 ? " " + task.progress + "/" + task.def.amount : "";
                // How far its site is, and which way from where the player is looking.
                String way = task.target() == null ? "" : " " + com.eldor.speedrunimpostor.game.Sites.pointer(viewer.getLocation(), task.target());
                lines.add(Text.mm("<white><task><gray><progress><dark_aqua><way>", "task", task.def.brief(), "progress", progress, "way", way));
            }
        }
        return lines;
    }

    /** The match phase, scaled to the configured match length. */
    private String phaseName() {
        double fraction = plugin.game().elapsed() / (double) plugin.settings().durationSeconds;
        if (fraction < 0.125) {
            return "Early game";
        } else if (fraction < 0.25) {
            return "First sabotage";
        } else if (fraction < 0.5) {
            return "Investigation";
        } else if (fraction < 0.75) {
            return "High stakes";
        }
        return "Final showdown";
    }
}
