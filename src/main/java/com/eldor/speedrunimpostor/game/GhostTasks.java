package com.eldor.speedrunimpostor.game;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.game.TaskManager.PlayerTask;
import com.eldor.speedrunimpostor.game.TaskManager.TaskDef;
import com.eldor.speedrunimpostor.game.TaskManager.TaskType;
import com.eldor.speedrunimpostor.hud.Sfx;
import com.eldor.speedrunimpostor.util.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * What an eliminated crewmate can still do for the crew. A ghost is in spectator mode: it flies
 * and cannot touch, pick up or click anything, so its tasks are done by being somewhere (next
 * to a living player, inside a structure, at a block). A finished one counts for part of a task
 * on the crew meter. Eliminated impostors get none; theirs is the sabotage.
 */
public final class GhostTasks {
    /** A ghost task its ghost cannot do where it is, or cannot do any more, makes way after this long. */
    private static final int OUT_OF_PLACE = 20;

    private final SpeedrunImpostorPlugin plugin;
    private final TaskManager tasks;
    private final List<TaskDef> pool = new ArrayList<>();
    private boolean enabled;
    private int active;
    private double value;
    private double watchRange;

    GhostTasks(SpeedrunImpostorPlugin plugin, TaskManager tasks) {
        this.plugin = plugin;
        this.tasks = tasks;
    }

    void load(YamlConfiguration file) {
        enabled = file.getBoolean("ghosts.enabled", true);
        active = Math.max(0, Math.min(4, file.getInt("ghosts.active", 2)));
        value = Math.max(0, Math.min(1, file.getDouble("ghosts.value", 0.5)));
        watchRange = Math.max(2, file.getDouble("ghosts.watch-range", 12));
        pool.clear();
        Set<String> ids = new HashSet<>();
        for (Map<?, ?> raw : file.getMapList("ghosts.pool")) {
            TaskDef def = tasks.parse(raw, "tasks.yml ghosts.pool");
            if (def == null) {
                continue;
            }
            if (def.type != TaskType.WATCH && def.type != TaskType.TOUCH && def.type != TaskType.FIND_STRUCTURE) {
                plugin.getLogger().warning("tasks.yml ghosts.pool: task '" + def.id + "': a ghost can only do WATCH, TOUCH and FIND_STRUCTURE tasks; skipped.");
            } else if (!ids.add(def.id)) {
                plugin.getLogger().warning("tasks.yml ghosts.pool: there are two tasks with the id '" + def.id + "'; the second one is skipped.");
            } else {
                pool.add(def);
            }
        }
    }

    private boolean on() {
        return enabled && active > 0 && !pool.isEmpty();
    }

    /** What the ghosts' finished tasks add to the crew meter, in whole tasks. */
    int credit() {
        int done = 0;
        for (PlayerData pd : plugin.game().participants()) {
            if (!pd.isImpostor()) {
                done += pd.ghostTasksDone;
            }
        }
        return (int) Math.floor(done * value + 1e-9);
    }

    /** A player has just left the living: the tasks they held are no longer theirs to do. */
    void begin(PlayerData pd) {
        pd.tasks.clear();
    }

    /** Once per match second, while the run is on and tasks are not jammed. */
    void tick(boolean checkStructures) {
        if (!on()) {
            return;
        }
        for (PlayerData pd : plugin.game().participants()) {
            Player ghost = pd.player();
            if (pd.alive || pd.isImpostor() || ghost == null || ghost.getGameMode() != GameMode.SPECTATOR) {
                continue;
            }
            List<Player> living = plugin.game().onlineLiving();
            boolean first = pd.tasks.isEmpty() && pd.ghostTasksDone == 0 && !pd.ghostTasksShown;
            while (pd.tasks.size() < active) {
                TaskDef next = choose(pd, ghost, living, null);
                if (next == null) {
                    break;
                }
                pd.tasks.add(new PlayerTask(next));
                pd.taskHistory.add(next.id);
                if (!first) {
                    tasks.taskNote(ghost, "<gray>New ghost task: <white><task></white>", "task", next.name);
                }
            }
            if (first && !pd.tasks.isEmpty()) {
                pd.ghostTasksShown = true;
                ghost.sendMessage(Text.prefixed("<aqua>You can still help the crew. <gray>Ghost tasks are done by flying somewhere, and each one "
                        + "counts <white><value></white> of a task on the crew meter. They are shown above your hotbar; <white>/tasks</white> lists them.",
                        "value", share()));
            }
            World.Environment where = ghost.getWorld().getEnvironment();
            for (PlayerTask task : List.copyOf(pd.tasks)) {
                if (work(pd, ghost, task, living, checkStructures)) {
                    finish(pd, ghost, task);
                    continue;
                }
                task.away = task.def.stage.fits(where) && possible(task, living) ? 0 : task.away + 1;
                if (task.away >= OUT_OF_PLACE) {
                    TaskDef other = choose(pd, ghost, living, task.def.id);
                    if (other != null) {
                        pd.tasks.set(pd.tasks.indexOf(task), new PlayerTask(other));
                        pd.taskHistory.add(other.id);
                        tasks.taskNote(ghost, "<gray>Out of reach from here: <white><old></white>. New ghost task: <white><task></white>",
                                "old", task.def.name, "task", other.name);
                    } else {
                        task.away = 0;
                    }
                }
            }
            ghost.sendActionBar(summary(pd));
        }
    }

    /** "half" for 0.5, otherwise a percentage. */
    private String share() {
        return Math.abs(value - 0.5) < 1e-6 ? "half" : Math.round(value * 100) + "%";
    }

    /** One second of this task for this ghost. True when that finished it. */
    private boolean work(PlayerData pd, Player ghost, PlayerTask task, List<Player> living, boolean checkStructures) {
        TaskDef def = task.def;
        Location here = ghost.getLocation();
        switch (def.type) {
            case WATCH: {
                // One player at a time, the nearest who still counts, so a group is not three at once.
                Player nearest = null;
                double best = watchRange * watchRange;
                for (Player other : living) {
                    if (other.getWorld() != here.getWorld() || task.watched.getOrDefault(other.getUniqueId(), 0) >= def.seconds) {
                        continue;
                    }
                    double distance = other.getLocation().distanceSquared(here);
                    if (distance <= best) {
                        best = distance;
                        nearest = other;
                    }
                }
                if (nearest != null) {
                    int seconds = task.watched.merge(nearest.getUniqueId(), 1, Integer::sum);
                    task.watching = seconds >= def.seconds ? 0 : seconds;
                    if (seconds >= def.seconds) {
                        task.progress++;
                    }
                } else {
                    task.watching = 0;
                }
                return task.progress >= def.amount;
            }
            case TOUCH:
                return touching(ghost, def);
            case FIND_STRUCTURE:
                return checkStructures && tasks.insideStructure(here, def);
            default:
                return false;
        }
    }

    /** True while the ghost's head is in, or right next to, one of the task's blocks. */
    private boolean touching(Player ghost, TaskDef def) {
        Location eye = ghost.getEyeLocation();
        World world = eye.getWorld();
        int bx = eye.getBlockX();
        int by = eye.getBlockY();
        int bz = eye.getBlockZ();
        for (int x = -1; x <= 1; x++) {
            for (int y = -1; y <= 1; y++) {
                for (int z = -1; z <= 1; z++) {
                    int height = by + y;
                    if (height >= world.getMinHeight() && height < world.getMaxHeight()
                            && world.isChunkLoaded((bx + x) >> 4, (bz + z) >> 4)
                            && def.matches(world.getBlockAt(bx + x, height, bz + z).getType())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** False for a WATCH task that needs more players than are left to watch. */
    private boolean possible(PlayerTask task, List<Player> living) {
        if (task.def.type != TaskType.WATCH) {
            return true;
        }
        int open = 0;
        for (Player other : living) {
            if (task.watched.getOrDefault(other.getUniqueId(), 0) < task.def.seconds) {
                open++;
            }
        }
        return open >= task.def.amount - task.progress;
    }

    private TaskDef choose(PlayerData pd, Player ghost, List<Player> living, String except) {
        World.Environment where = ghost.getWorld().getEnvironment();
        for (int pass = 0; pass < 2; pass++) {
            List<TaskDef> fitting = new ArrayList<>();
            for (TaskDef def : pool) {
                if (def.id.equals(except) || !def.stage.fits(where)
                        || (pass == 0 && pd.taskHistory.contains(def.id))
                        || pd.tasks.stream().anyMatch(task -> task.def.id.equals(def.id))
                        || (def.type == TaskType.WATCH && living.size() < def.amount)
                        || (def.type == TaskType.TOUCH && touching(ghost, def))
                        || (def.type == TaskType.FIND_STRUCTURE && tasks.insideStructure(ghost.getLocation(), def))) {
                    continue;
                }
                fitting.add(def);
            }
            if (!fitting.isEmpty()) {
                return fitting.get(ThreadLocalRandom.current().nextInt(fitting.size()));
            }
        }
        return null;
    }

    private void finish(PlayerData pd, Player ghost, PlayerTask task) {
        pd.tasks.remove(task);
        pd.ghostTasksDone++;
        ghost.sendMessage(Text.prefixed("<green>Ghost task complete: <white><task></white>. <gray>That is <value> of a task for the crew.",
                "task", task.def.name, "value", share()));
        Sfx.TASK.play(plugin, ghost);
        tasks.checkMilestones();
    }

    /** The ghost's tasks on one line, for above the hotbar. */
    private Component summary(PlayerData pd) {
        if (pd.tasks.isEmpty()) {
            return Component.text("No ghost task fits here right now", NamedTextColor.DARK_GRAY);
        }
        Component text = Component.text("Ghost tasks: ", NamedTextColor.AQUA);
        for (int i = 0; i < pd.tasks.size(); i++) {
            PlayerTask task = pd.tasks.get(i);
            if (i > 0) {
                text = text.append(Component.text(" | ", NamedTextColor.DARK_GRAY));
            }
            text = text.append(Component.text(task.def.name, NamedTextColor.WHITE));
            if (task.def.type == TaskType.WATCH) {
                if (task.def.amount > 1) {
                    text = text.append(Component.text(" " + task.progress + "/" + task.def.amount, NamedTextColor.GRAY));
                }
                if (task.watching > 0) {
                    text = text.append(Component.text(" " + task.watching + "s", NamedTextColor.GREEN));
                }
            }
        }
        return text;
    }
}
