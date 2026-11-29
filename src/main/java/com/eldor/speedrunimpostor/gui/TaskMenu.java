package com.eldor.speedrunimpostor.gui;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.game.GameManager;
import com.eldor.speedrunimpostor.game.PlayerData;
import com.eldor.speedrunimpostor.game.RoleManager;
import com.eldor.speedrunimpostor.game.Sites;
import com.eldor.speedrunimpostor.game.SplitLocks;
import com.eldor.speedrunimpostor.game.TaskManager;
import com.eldor.speedrunimpostor.game.TaskManager.PlayerTask;
import com.eldor.speedrunimpostor.game.TaskManager.TaskDef;
import com.eldor.speedrunimpostor.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The tasks menu: your own tasks, the crew's progress, the shared objectives and two buttons. */
public final class TaskMenu implements ClickMenu {

    private Inventory inventory;
    private final Map<Integer, Runnable> actions = new HashMap<>();
    /** What a shift-click does where it is not what a click does: swapping the Parkour House task. */
    private final Map<Integer, Runnable> shiftActions = new HashMap<>();

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    @Override
    public Runnable actionAt(int slot) {
        return actions.get(slot);
    }

    @Override
    public Runnable actionAt(int slot, org.bukkit.event.inventory.ClickType click, Player player) {
        Runnable shifted = click.isShiftClick() ? shiftActions.get(slot) : null;
        return shifted != null ? shifted : actions.get(slot);
    }

    public static void open(SpeedrunImpostorPlugin plugin, Player player) {
        GameManager game = plugin.game();
        PlayerData pd = game.get(player);
        if (pd == null || !(game.isRunning() || game.inMeeting())) {
            player.sendMessage(Text.prefixed("<gray>There is no match in progress."));
            return;
        }
        TaskManager tasks = plugin.tasks();
        boolean hasPack = plugin.pack().has(player);
        boolean fake = pd.isImpostor();
        TaskMenu menu = new TaskMenu();

        // ---- the tasks you are working on; a finished one is replaced by a new one ----
        List<PlayerTask> mine = new ArrayList<>(plugin.settings().tasksEnabled ? pd.tasks : List.<PlayerTask>of());
        List<MenuLayouts.TaskRow> rows = new ArrayList<>();
        for (int i = 0; i < mine.size() && i < MenuLayouts.TASK_ROWS; i++) {
            PlayerTask task = mine.get(i);
            boolean overflow = i == MenuLayouts.TASK_ROWS - 1 && mine.size() > MenuLayouts.TASK_ROWS;
            String progress = task.def.amount > 1 ? task.progress + "/" + task.def.amount : null;
            rows.add(overflow
                    ? new MenuLayouts.TaskRow("+ " + (mine.size() - i) + " more (hover)", null, false)
                    : new MenuLayouts.TaskRow(task.def.brief(), progress, false));
        }
        // A task can be traded for another one with a click, every so often.
        boolean swaps = pd.alive && game.isRunning() && tasks.swappingAllowed();
        int swapWait = tasks.swapWait(pd);

        // ---- crew progress and objectives ----
        int[] meter = tasks.meter();
        List<TaskDef> objectives = plugin.settings().tasksEnabled ? tasks.specialTasks() : List.of();
        int objectivesDone = (int) objectives.stream().filter(tasks::specialDone).count();

        // ---- buttons ----
        boolean canVote = pd.alive && plugin.meetings().votingOpen() && !plugin.meetings().hasVoted(player.getUniqueId());
        boolean canSkip = pd.alive && plugin.meetings().canSkipDiscussion(player.getUniqueId());
        boolean canSabotage = pd.alive && pd.isImpostor();
        String rightButton = canVote ? "Vote" : canSkip ? "Skip talk" : canSabotage ? "Sabotage" : null;

        // The bell: an emergency meeting from wherever the player is, after a confirmation.
        boolean bell = pd.alive && game.isRunning() && plugin.meetings().callableAnywhere();
        String bellRefusal = bell ? plugin.meetings().emergencyRefusal(player, true) : null;

        // The checkpoint: where the run has got to. One click takes the player there, on a cooldown.
        boolean travel = pd.alive && game.isRunning() && plugin.checkpoints().buttonShown();
        String travelRefusal = travel ? plugin.checkpoints().travelRefusal(player) : null;

        // Morph: the impostor borrows another player's skin and name for a while.
        boolean morph = game.isRunning() && plugin.disguises().canMorph(player);
        boolean morphed = morph && plugin.disguises().morphed(player);
        String morphRefusal = morph && !morphed ? plugin.disguises().morphRefusal(player) : null;

        // The button of a special role that has something to press: a clean, a walk, a player to pick.
        RoleManager.AbilityButton ability = plugin.roles().button(player);

        // Everyone's numbers for the match, which the clues are about.
        boolean stats = tasks.stats().enabled();
        // Where the tasks are done: every site of this dimension, with its place.
        boolean sites = tasks.sites().enabled();
        // The vote for a new seed, while one is on or can still be called: in the first slot that the
        // buttons of the roles leave free.
        com.eldor.speedrunimpostor.game.SeedVote seedVote = plugin.seedVote();
        int seedCol = !seedVote.offered(player) ? -1 : ability == null ? MenuLayouts.ABILITY_COL : !morph ? MenuLayouts.MORPH_COL
                : !travel ? MenuLayouts.CHECKPOINT_COL : -1;
        String seedRefusal = seedCol < 0 || seedVote.running() ? null : seedVote.refusal(player);

        MenuLayouts.Tasks data = new MenuLayouts.Tasks(fake, rows, meter[0], meter[1], tasks.jammed(),
                objectivesDone, objectives.size(), "My role", rightButton, !canVote && !canSkip && canSabotage,
                !bell ? -1 : bellRefusal == null ? MenuLayouts.YELLOW : MenuLayouts.FAINT,
                !travel ? -1 : travelRefusal == null ? MenuLayouts.AQUA : MenuLayouts.FAINT,
                !morph ? -1 : morphRefusal == null ? MenuLayouts.RED : MenuLayouts.FAINT,
                ability == null ? -1 : !ability.ready() ? MenuLayouts.FAINT : fake ? MenuLayouts.RED : MenuLayouts.GREEN,
                stats ? MenuLayouts.AQUA : -1, sites ? MenuLayouts.YELLOW : -1,
                seedCol < 0 ? -1 : seedVote.running() ? MenuLayouts.GREEN : seedRefusal == null ? MenuLayouts.YELLOW : MenuLayouts.FAINT, seedCol);
        Component title = hasPack
                ? Icons.title(MenuLayouts.tasks(plugin.pack().font(), data))
                : Text.mm(fake ? "<dark_red>Fake tasks" : "<dark_aqua>Tasks");
        menu.inventory = Bukkit.createInventory(menu, 54, title);

        // ---- items: they carry the tooltips, and for players without the pack all of the information ----
        for (int i = 0; i < rows.size(); i++) {
            PlayerTask task = mine.get(i);
            boolean overflow = i == MenuLayouts.TASK_ROWS - 1 && mine.size() > MenuLayouts.TASK_ROWS;
            Component name;
            List<Component> lore = new ArrayList<>();
            if (overflow) {
                name = Icons.line("<white>More tasks");
                for (PlayerTask extra : mine.subList(i, mine.size())) {
                    lore.add(taskLine(extra));
                }
            } else {
                name = taskLine(task);
                lore.add(Icons.line("<gray>Difficulty: " + task.def.difficulty.color + task.def.difficulty.display
                        + (task.def.stage == TaskManager.Stage.ANY ? "" : " <dark_gray>| <gray>" + task.def.stage.display)));
                if (task.site != null) {
                    lore.add(Icons.line("<gray>Where: " + task.site.kind.color + "<site> <gray>at <white><coords>",
                            "site", task.site.name(), "coords", task.site.coords()));
                    if (task.site2 != null) {
                        lore.add(Icons.line("<gray>And: " + task.site2.kind.color + "<site> <gray>at <white><coords>",
                                "site", task.site2.name(), "coords", task.site2.coords()));
                    }
                    lore.add(Icons.line("<dark_gray><away>", "away", Sites.away(player.getLocation(), task.target())));
                    lore.add(Icons.line("<gray>" + (task.site2 != null ? errand(task) : SitesMenu.about(task.site.kind))));
                    if (task.def.visual) {
                        lore.add(Icons.line(fake ? "<red>Visual: a crewmate's sends up a firework; yours will not."
                                : "<aqua>Visual: a firework goes up when you finish it, for all to see."));
                    }
                    if (task.site.kind == Sites.Kind.PARKOUR && tasks.sites().parkour().teleports()) {
                        lore.add(Icons.line("<green><bold>Click to go there</bold> <gray>(stand still for a moment), and you are"));
                        lore.add(Icons.line("<gray>brought back afterwards. <green>/parkour <gray>does the same."));
                    }
                }
                String pays = tasks.rewardAbout(task.def.difficulty);
                if (!pays.isEmpty()) {
                    lore.add(Icons.line("<gray>Reward: <white><pays>", "pays", pays));
                }
                if (task.def.amount > 1) {
                    lore.add(Icons.line((task.def.type == TaskManager.TaskType.DELIVER ? "<gray>Carrying: <aqua>" : "<gray>Progress: <aqua>")
                            + task.progress + "/" + task.def.amount));
                }
                lore.add(Icons.line("<gray>Finishing it gets you a new task."));
                if (swaps) {
                    boolean house = task.site != null && task.site.kind == Sites.Kind.PARKOUR && tasks.sites().parkour().teleports();
                    lore.add(Icons.line(swapWait > 0 ? "<dark_gray>You can swap a task again in " + Text.time(swapWait) + "."
                            : house ? "<green>Shift-click to swap it for another task." : "<green>Click to swap it for another task."));
                }
            }
            if (fake) {
                lore.add(Icons.line("<red>Fake: it never adds to the crew's progress."));
            }
            // Each task shows the thing it is about: the item, the mob's spawn egg, the tool.
            ItemStack icon = Icons.item(overflow ? Material.PAPER : task.def.icon(), name, lore);
            TaskDef def = task.def;
            Runnable swap = overflow || !swaps ? null : () -> {
                plugin.tasks().swap(player, def);
                open(plugin, player);
            };
            boolean house = !overflow && task.site != null && task.site.kind == Sites.Kind.PARKOUR && tasks.sites().parkour().teleports();
            if (house) {
                // The house is a trip away: a click takes them there, and a shift-click is the swap.
                menu.row(i, 0, 9, icon, hasPack, () -> {
                    player.closeInventory();
                    plugin.tasks().sites().parkour().command(player, new String[0]);
                });
                if (swap != null) {
                    for (int col = 0; col < 9; col++) {
                        menu.shiftActions.put(MenuLayouts.slot(i, col), swap);
                    }
                }
            } else {
                menu.row(i, 0, 9, icon, hasPack, swap);
            }
        }

        int percent = meter[1] <= 0 ? 0 : meter[0] * 100 / meter[1];
        List<Component> crewLore = new ArrayList<>();
        if (tasks.jammed()) {
            crewLore.add(Icons.line("<red>Resource Crisis: progress is jammed."));
        }
        crewLore.add(Icons.line("<gray>Every task a crewmate finishes counts."));
        crewLore.add(Icons.line("<gray>The crew's progress pays everyone:"));
        for (int point : tasks.milestonePoints()) {
            String tone = percent >= point ? "<green>" : "<dark_gray>";
            String clue = tasks.milestones().get(point);
            String items = tasks.milestoneRewardLabel(point);
            if (clue != null) {
                crewLore.add(Icons.line(tone + point + "% <gray>- " + rewardLabel(clue)));
            }
            if (!items.isEmpty()) {
                crewLore.add(Icons.line(clue != null ? "<dark_gray>      + <white>" + items : tone + point + "% <gray>- <white>" + items));
            }
        }
        // The optional locks: what the crew's tasks have to open before the run can move on.
        for (String lock : new String[] {SplitLocks.NETHER, SplitLocks.END}) {
            int need = plugin.locks().needed(lock);
            if (need > 0) {
                crewLore.add(Icons.line(plugin.locks().locked(lock)
                        ? "<red>Locked <gray>until " + need + (need == 1 ? " task" : " tasks") + ": <white>" + SplitLocks.what(lock)
                        : "<green>Open: <white>" + SplitLocks.what(lock)));
            }
        }
        int learned = tasks.intel().size();
        crewLore.add(Icons.line(learned == 0 ? "<dark_gray>No intel yet. What the crew learns is kept here."
                : "<yellow>Click to read the intel so far (" + learned + ")."));
        menu.row(MenuLayouts.CREW_ROW, 0, 9, Icons.custom(hasPack, Icons.CLIPBOARD, Material.WRITABLE_BOOK,
                Icons.line("<aqua>Crew tasks <white>" + meter[0] + "/" + meter[1] + " <gray>(" + percent + "%)"), crewLore), hasPack, () -> {
                    player.closeInventory();
                    IntelBook.open(plugin, player);
                });

        int shown = Math.min(MenuLayouts.MAX_OBJECTIVES, objectives.size());
        for (int i = 0; i < shown; i++) {
            TaskDef def = objectives.get(i);
            boolean done = tasks.specialDone(def);
            List<String> about = new ArrayList<>();
            about.add(done ? "<green>Complete" : "<gray>Crew objective: any living crewmate can do it.");
            if (!done && def.id.equals(SplitLocks.NETHER) && plugin.locks().locked(SplitLocks.NETHER)) {
                about.add("<red>Locked: <gray>no portal lights until the crew has");
                about.add("<gray>finished " + plugin.locks().needed(SplitLocks.NETHER) + " tasks (" + meter[0] + " so far).");
            }
            if (!done) {
                if (tasks.objectiveGivesItems(def)) {
                    about.add("<gray>Everyone alive gets an item when it is done.");
                }
                if (tasks.hintFor(def) != null) {
                    about.add("<gray>It also tells which way the nearest " + tasks.hintFor(def) + " is.");
                }
                if (tasks.nextObjectiveClears()) {
                    about.add("<gold>The next objective completed also names three");
                    about.add("<gold>players, at least one of them not an impostor.");
                } else if (tasks.clearsLeft() > 0) {
                    about.add("<gray>A later objective names three players,");
                    about.add("<gray>at least one of them not an impostor.");
                }
            }
            ItemStack icon = Icons.item(def.icon(), Icons.line((done ? "<green>" : "<white>") + "<name>", "name", def.name),
                    Icons.lines(about.toArray(new String[0])));
            menu.inventory.setItem(MenuLayouts.slot(MenuLayouts.OBJECTIVE_ROW, 9 - shown + i), done ? Icons.glint(icon) : icon);
        }

        menu.row(MenuLayouts.BUTTON_ROW, MenuLayouts.LEFT_BUTTON_COL, MenuLayouts.BUTTON_WIDTH,
                Icons.item(Material.NAME_TAG, Icons.line("<yellow>My role"), Icons.lines("<gray>Privately shows your role again, and",
                        "<gray>which roles are in this match.")),
                hasPack, () -> {
                    player.closeInventory();
                    if (plugin.game().get(player) == pd && plugin.game().isActive()) {
                        plugin.game().showRole(player, pd, false);
                    }
                });
        if (stats) {
            int slot = MenuLayouts.slot(MenuLayouts.OBJECTIVE_ROW, MenuLayouts.STATS_COL);
            menu.inventory.setItem(slot, Icons.item(Material.SPYGLASS, Icons.line("<aqua>Player stats"),
                    Icons.lines("<gray>Everyone's numbers for this match: what they",
                            "<gray>collected, killed, opened and traded.",
                            "<gray>The crew's clues are about these numbers.",
                            "<green>Click to compare.")));
            menu.actions.put(slot, () -> StatsMenu.open(plugin, player));
        }
        if (sites) {
            int slot = MenuLayouts.slot(MenuLayouts.OBJECTIVE_ROW, MenuLayouts.SITES_COL);
            menu.inventory.setItem(slot, Icons.item(Material.FILLED_MAP, Icons.line("<yellow>Sites"),
                    Icons.lines("<gray>Where tasks are done: the Depot, the Signal",
                            "<gray>Fire, the Dig Site and the Bounty Den, each",
                            "<gray>with its place. Everyone has the same ones.",
                            "<green>Click for the list.")));
            menu.actions.put(slot, () -> SitesMenu.open(plugin, player));
        }
        if (seedCol >= 0) {
            int slot = MenuLayouts.slot(MenuLayouts.OBJECTIVE_ROW, seedCol);
            List<String> about = new ArrayList<>();
            if (seedVote.running()) {
                Boolean voted = seedVote.voted(player);
                about.add("<gray>A vote for a new seed is on: <white>" + seedVote.agreed() + "</white> of the <white>" + seedVote.needed());
                about.add("<gray>it needs have agreed. <white>" + Text.time(seedVote.left()) + "</white> left.");
                about.add(voted == null ? "<green>Click to vote for a new seed."
                        : voted ? "<green>You voted for it. <gray>Click to vote against." : "<red>You voted against. <gray>Click to vote for it.");
                if (voted == null) {
                    about.add("<gray>To vote against: <white>/seedvote no");
                }
            } else {
                about.add("<gray>A bad spawn? Call a vote for a new seed.");
                about.add("<gray>More than half of the living must agree");
                about.add("<gray>within " + Text.time(seedVote.voteSeconds()) + ". The match then starts again");
                about.add("<gray>in a new world, and everyone keeps their role.");
                if (seedVote.windowLeft() >= 0) {
                    about.add("<gray>Can be called for another <white>" + Text.time(seedVote.windowLeft()) + "</white>.");
                }
                about.add(seedRefusal != null ? "<red>" + seedRefusal : "<green>Click to call the vote.");
            }
            ItemStack seed = Icons.item(Material.WHEAT_SEEDS, Icons.line("<yellow>New seed?"), Icons.lines(about.toArray(new String[0])));
            menu.inventory.setItem(slot, seedVote.running() ? Icons.glint(seed) : seed);
            menu.actions.put(slot, () -> {
                player.closeInventory();
                plugin.seedVote().click(player);
            });
        }
        if (bell) {
            int left = plugin.meetings().callsLeft(player);
            boolean personal = plugin.settings().meetingsPerPlayer > 0;
            List<Component> bellLore = new ArrayList<>();
            bellLore.add(Icons.line("<gray>Pulls everyone alive into a meeting,"));
            bellLore.add(Icons.line("<gray>from wherever you are. Asks first."));
            bellLore.add(Icons.line(bellRefusal != null ? bellRefusal
                    : personal ? "<green>You have " + left + (left == 1 ? " call" : " calls") + " left this match."
                    : "<green>The crew has " + left + " left this match."));
            int slot = MenuLayouts.slot(MenuLayouts.BUTTON_ROW, MenuLayouts.MEETING_COL);
            menu.inventory.setItem(slot, Icons.item(Material.BELL,
                    Icons.line((bellRefusal == null ? "<yellow>" : "<gray>") + "Call an emergency meeting"), bellLore));
            menu.actions.put(slot, () -> ConfirmMenu.openMeeting(plugin, player));
        }
        if (travel) {
            boolean known = plugin.checkpoints().hasCheckpoint();
            List<Component> travelLore = new ArrayList<>();
            travelLore.add(Icons.line(known ? "<gray>Takes you to <white>" + plugin.checkpoints().label() + "<gray>,"
                    : "<gray>Takes you to where the run has got to,"));
            travelLore.add(Icons.line("<gray>which is also where anyone who dies respawns."));
            travelLore.add(Icons.line(travelRefusal != null ? travelRefusal : "<green>Ready. Click to go."));
            int slot = MenuLayouts.slot(MenuLayouts.OBJECTIVE_ROW, MenuLayouts.CHECKPOINT_COL);
            menu.inventory.setItem(slot, Icons.item(Material.RECOVERY_COMPASS,
                    Icons.line((travelRefusal == null ? "<aqua>" : "<gray>") + "Go to the checkpoint"), travelLore));
            menu.actions.put(slot, () -> {
                player.closeInventory();
                plugin.checkpoints().travel(player);
            });
        }
        if (morph) {
            List<Component> morphLore = new ArrayList<>();
            if (morphed) {
                morphLore.add(Icons.line("<gray>You are wearing someone else's skin and name."));
                morphLore.add(Icons.line("<green>Click to look like yourself again."));
            } else {
                morphLore.add(Icons.line("<gray>Everyone sees you with another player's"));
                morphLore.add(Icons.line("<gray>skin and name for " + Text.time(plugin.settings().morphDuration) + "."));
                morphLore.add(Icons.line(morphRefusal != null ? morphRefusal : "<green>Ready. Click to pick a player."));
            }
            int slot = MenuLayouts.slot(MenuLayouts.OBJECTIVE_ROW, MenuLayouts.MORPH_COL);
            menu.inventory.setItem(slot, Icons.item(Material.PLAYER_HEAD,
                    Icons.line((morphed || morphRefusal == null ? "<red>" : "<gray>") + (morphed ? "Change back" : "Morph")), morphLore));
            menu.actions.put(slot, () -> {
                player.closeInventory();
                plugin.disguises().openMenu(player);
            });
        }
        if (ability != null) {
            int slot = MenuLayouts.slot(MenuLayouts.OBJECTIVE_ROW, MenuLayouts.ABILITY_COL);
            menu.inventory.setItem(slot, Icons.item(ability.icon(),
                    Icons.line((!ability.ready() ? "<gray>" : fake ? "<red>" : "<green>") + ability.name()),
                    Icons.lines(ability.lore().toArray(new String[0]))));
            menu.actions.put(slot, () -> {
                player.closeInventory();
                plugin.roles().ability(player, new String[0]);
            });
        }
        if (canVote) {
            menu.row(MenuLayouts.BUTTON_ROW, MenuLayouts.RIGHT_BUTTON_COL, MenuLayouts.BUTTON_WIDTH,
                    Icons.item(Material.WRITABLE_BOOK, Icons.line("<red>Vote"), Icons.lines("<gray>Open the ballot.")),
                    hasPack, () -> plugin.meetings().openVoteMenu(player));
        } else if (canSkip) {
            int needed = plugin.meetings().skipNeeded();
            menu.row(MenuLayouts.BUTTON_ROW, MenuLayouts.RIGHT_BUTTON_COL, MenuLayouts.BUTTON_WIDTH,
                    Icons.item(Material.CLOCK, Icons.line("<yellow>Skip the discussion"), Icons.lines("<gray>Say you are ready to vote.",
                            "<gray>Voting opens early when " + needed + (needed == 1 ? " player is." : " players are."))),
                    hasPack, () -> {
                        player.closeInventory();
                        plugin.meetings().readyToVote(player);
                    });
        } else if (canSabotage) {
            menu.row(MenuLayouts.BUTTON_ROW, MenuLayouts.RIGHT_BUTTON_COL, MenuLayouts.BUTTON_WIDTH,
                    Icons.item(Material.TNT, Icons.line("<red>Sabotage"), Icons.lines("<gray>Open the sabotage menu.")),
                    hasPack, () -> plugin.sabotage().openMenu(player));
        }
        player.openInventory(menu.inventory);
    }

    /**
     * Puts an icon in the first slot of a run of slots. With the resource pack the rest of the
     * run is filled with invisible items, so the whole plate shows the tooltip and can be clicked.
     */
    private void row(int row, int col, int width, ItemStack icon, boolean hasPack, Runnable action) {
        if (icon == null) {
            return;
        }
        int first = MenuLayouts.slot(row, col);
        inventory.setItem(first, icon);
        if (action != null) {
            actions.put(first, action);
        }
        if (!hasPack) {
            return;
        }
        ItemStack filler = Icons.filler(true, icon.getItemMeta().customName(), icon.getItemMeta().lore());
        for (int i = 1; i < width; i++) {
            inventory.setItem(first + i, filler);
            if (action != null) {
                actions.put(first + i, action);
            }
        }
    }

    /** What a task at two sites wants, and how far it has got. */
    private static String errand(PlayerTask task) {
        return switch (task.def.type) {
            case CALIBRATE -> "Stand at one while anyone else stands at the other, for " + com.eldor.speedrunimpostor.game.SiteErrands.HOLD_SECONDS + " seconds.";
            case CARRY -> task.carrying ? "<aqua>You have the disk. <gray>Take it to the second site." : "Pick up the disk at the first site; dying loses it.";
            case ESCORT -> task.escort != null ? "<aqua>It is on your lead. <gray>Take it to the second site." : "Fetch the mob at the first site and lead it on.";
            default -> "";
        };
    }

    private static Component taskLine(PlayerTask task) {
        String progress = task.def.amount > 1 ? " <aqua>" + task.progress + "/" + task.def.amount : "";
        return Icons.line("<white><name>" + progress, "name", task.def.name);
    }

    private static String rewardLabel(String reward) {
        return switch (reward) {
            case "impostor-stat", "stat" -> "a clue about the impostor's stats";
            case "sabotage-count" -> "how many sabotages have been used";
            case "unfound-bodies" -> "how many bodies nobody has found";
            case "impostor-dimension", "vague-clue" -> "the dimension the impostor is in";
            case "impostor-biome" -> "the biome the impostor is in";
            case "impostor-item" -> "what the impostor is holding";
            case "three-names", "suspects", "major-clue" -> "three names, at least one no impostor";
            default -> reward;
        };
    }
}
