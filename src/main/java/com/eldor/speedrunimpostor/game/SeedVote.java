package com.eldor.speedrunimpostor.game;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.util.Text;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * The vote for a new seed (seed-vote in the config): a living player calls it early in a match,
 * everyone alive has a minute, and when more than half of them agree the match starts again in
 * a new world, with the roles everyone had.
 *
 * <p>Who has not voted counts as against, so the vote is over the moment enough have agreed, or
 * the moment so many are against that it cannot pass any more.
 */
public final class SeedVote {

    private final SpeedrunImpostorPlugin plugin;
    private boolean enabled;
    /** A vote can be called in the first this many seconds of a match; 0 = at any time. */
    private int window;
    private int seconds;

    private boolean running;
    private int left;
    private final Set<UUID> yes = new HashSet<>();
    private final Set<UUID> no = new HashSet<>();
    /** Who has called a vote in this match: one each. */
    private final Set<UUID> called = new HashSet<>();
    private BossBar bar;
    private BukkitTask ticker;

    public SeedVote(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
        load();
    }

    public void load() {
        ConfigurationSection c = plugin.getConfig();
        enabled = c.getBoolean("seed-vote.enabled", true);
        window = Math.max(0, c.getInt("seed-vote.window-seconds", 300));
        seconds = Math.max(10, Math.min(600, c.getInt("seed-vote.vote-seconds", 60)));
    }

    public boolean running() {
        return running;
    }

    /** /seedvote, /seedvote yes, /seedvote no: calls the vote when there is none, and votes when there is one. */
    public void command(Player player, String[] args) {
        String word = args.length == 0 ? "" : args[0].toLowerCase(java.util.Locale.ROOT);
        boolean against = word.equals("no") || word.equals("n");
        if (running) {
            vote(player, !against);
        } else if (against) {
            player.sendMessage(Text.prefixed("<gray>There is no vote for a new seed right now."));
        } else {
            call(player);
        }
    }

    /** Why this player cannot call a vote right now, or null when they can. */
    public String refusal(Player player) {
        GameManager game = plugin.game();
        return !enabled ? "Votes for a new seed are switched off on this server."
                : !game.isActive() ? "There is no match to vote a new seed for."
                : !plugin.settings().freshWorld ? "Every match is played in the same world here: there is no seed to change."
                : !game.isLiving(player.getUniqueId()) ? "Only players who are alive in the match can call a vote."
                : game.bloodshed() ? "Someone has already been eliminated in this match: a new world would bring them back."
                : game.inMeeting() ? "Not during a meeting."
                : window > 0 && game.elapsed() > window ? "A new seed can only be voted for in the first " + Text.time(window) + " of a match."
                : called.contains(player.getUniqueId()) ? "You have already called a vote in this match."
                : null;
    }

    /**
     * True while the tablet has the tile for this player: someone alive in a match, while a vote
     * is on or one can still be called.
     */
    public boolean offered(Player player) {
        GameManager game = plugin.game();
        return enabled && plugin.settings().freshWorld && game.isActive() && game.isLiving(player.getUniqueId())
                && !game.bloodshed() && (running || window == 0 || game.elapsed() <= window);
    }

    /** The tile on the tablet: calls the vote, votes for it, or turns a vote already given around. */
    public void click(Player player) {
        if (!running) {
            call(player);
        } else {
            vote(player, !yes.contains(player.getUniqueId()));
        }
    }

    /** True for a vote for it, false for one against, null for none yet. */
    public Boolean voted(Player player) {
        return yes.contains(player.getUniqueId()) ? Boolean.TRUE : no.contains(player.getUniqueId()) ? Boolean.FALSE : null;
    }

    public int agreed() {
        return count(yes);
    }

    /** How many must agree: more than half of the living who are online. */
    public int needed() {
        return plugin.game().onlineLiving().size() / 2 + 1;
    }

    /** Seconds the running vote has left. */
    public int left() {
        return Math.max(0, left);
    }

    public int voteSeconds() {
        return seconds;
    }

    /** Seconds for which a vote can still be called in this match, or -1 when there is no limit. */
    public int windowLeft() {
        return window == 0 ? -1 : Math.max(0, window - plugin.game().elapsed());
    }

    private void call(Player player) {
        GameManager game = plugin.game();
        String refusal = refusal(player);
        if (refusal != null) {
            player.sendMessage(Text.prefixed("<red>" + refusal));
            return;
        }
        called.add(player.getUniqueId());
        running = true;
        left = seconds;
        yes.clear();
        no.clear();
        yes.add(player.getUniqueId());

        int needed = needed();
        Component buttons = Text.mm("<green><bold>[Yes]").clickEvent(ClickEvent.runCommand("/seedvote yes"))
                .hoverEvent(HoverEvent.showText(Text.mm("<green>Vote for a new seed")))
                .append(Text.mm(" "))
                .append(Text.mm("<red><bold>[No]").clickEvent(ClickEvent.runCommand("/seedvote no"))
                        .hoverEvent(HoverEvent.showText(Text.mm("<red>Vote to keep this seed"))));
        game.broadcast(Text.prefixed("<yellow><name></yellow> <gray>wants a <white>new seed</white>. <white><n></white> of the living must agree within <white><time></white>: ",
                "name", player.getName(), "n", String.valueOf(needed), "time", Text.time(seconds)).append(buttons));
        bar = BossBar.bossBar(title(1, needed), 1f, BossBar.Color.YELLOW, BossBar.Overlay.PROGRESS);
        for (Player online : plugin.game().audience()) {
            online.showBossBar(bar);
            online.playSound(online.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.6f, 1.2f);
        }
        ticker = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
        check();
    }

    private void vote(Player player, boolean agree) {
        if (!plugin.game().isLiving(player.getUniqueId())) {
            player.sendMessage(Text.prefixed("<red>Only players who are alive in the match have a vote."));
            return;
        }
        UUID id = player.getUniqueId();
        (agree ? no : yes).remove(id);
        (agree ? yes : no).add(id);
        player.sendActionBar(Text.mm(agree ? "<green>You voted for a new seed." : "<red>You voted to keep this seed."));
        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, agree ? 1.6f : 1.0f);
        check();
    }

    private int count(Set<UUID> votes) {
        int count = 0;
        for (Player player : plugin.game().onlineLiving()) {
            if (votes.contains(player.getUniqueId())) {
                count++;
            }
        }
        return count;
    }

    private Component title(int agreed, int needed) {
        return Text.mm("<yellow>New seed? <white><yes></white> of <white><need></white> votes <dark_gray>|</dark_gray> <white><time></white> <dark_gray>|</dark_gray> <gray>/seedvote yes <dark_gray>or</dark_gray> no",
                "yes", String.valueOf(agreed), "need", String.valueOf(needed), "time", Text.time(Math.max(0, left)));
    }

    /** Passes, fails, or shows where the vote stands. */
    private void check() {
        if (!running) {
            return;
        }
        List<Player> living = plugin.game().onlineLiving();
        int needed = living.size() / 2 + 1;
        int agreed = count(yes);
        int against = count(no);
        if (plugin.game().bloodshed()) {
            // Belt and braces: markBloodshed() ends the vote already.
            stop();
        } else if (!living.isEmpty() && agreed >= needed) {
            stop();
            plugin.game().reseed();
        } else if (left <= 0 || living.size() - against < needed) {
            stop();
            plugin.game().broadcast(Text.prefixed("<gray>The vote for a new seed did not pass: <white><yes></white> of the <white><need></white> it needed.",
                    "yes", String.valueOf(agreed), "need", String.valueOf(needed)));
        } else if (bar != null) {
            bar.name(title(agreed, needed));
            bar.progress(Math.max(0f, Math.min(1f, left / (float) seconds)));
        }
    }

    private void tick() {
        if (!plugin.game().isActive()) {
            stop();
            return;
        }
        left--;
        check();
    }

    private void stop() {
        running = false;
        if (ticker != null) {
            ticker.cancel();
            ticker = null;
        }
        if (bar != null) {
            for (Player online : Bukkit.getOnlinePlayers()) {
                online.hideBossBar(bar);
            }
            bar = null;
        }
    }

    /** Ends a running vote without a result, telling everyone why. */
    public void cancel(String why) {
        if (!running) {
            return;
        }
        stop();
        plugin.game().broadcast(Text.prefixed(why));
    }

    /** The match is over: a vote that was running ends with it, and everyone may call one again in the next. */
    public void matchOver() {
        stop();
        called.clear();
    }
}
