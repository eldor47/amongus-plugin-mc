package com.eldor.speedrunimpostor;

import com.eldor.speedrunimpostor.commands.AdminCommand;
import com.eldor.speedrunimpostor.commands.PlayerCommands;
import com.eldor.speedrunimpostor.game.BarterManager;
import com.eldor.speedrunimpostor.game.BodyManager;
import com.eldor.speedrunimpostor.game.CheckpointManager;
import com.eldor.speedrunimpostor.game.DisguiseManager;
import com.eldor.speedrunimpostor.game.GameManager;
import com.eldor.speedrunimpostor.game.GhostManager;
import com.eldor.speedrunimpostor.game.KillManager;
import com.eldor.speedrunimpostor.game.MeetingManager;
import com.eldor.speedrunimpostor.game.SabotageManager;
import com.eldor.speedrunimpostor.game.TaskManager;
import com.eldor.speedrunimpostor.gui.StructureCompass;
import com.eldor.speedrunimpostor.gui.Tablet;
import com.eldor.speedrunimpostor.hud.HudManager;
import com.eldor.speedrunimpostor.hud.HudPack;
import com.eldor.speedrunimpostor.listeners.GameListener;
import com.eldor.speedrunimpostor.world.MatchWorlds;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Entity;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

public final class SpeedrunImpostorPlugin extends JavaPlugin {

    private Settings settings;
    private CrashGuard crashGuard;
    private GameManager game;
    private GhostManager ghosts;
    private BodyManager bodies;
    private KillManager kills;
    private SabotageManager sabotage;
    private TaskManager tasks;
    private MeetingManager meetings;
    private HudManager hud;
    private HudPack pack;
    private Tablet tablet;
    private StructureCompass compass;
    private MatchWorlds worlds;
    private BarterManager barter;
    private CheckpointManager checkpoints;
    private DisguiseManager disguises;
    /** Marks every entity the plugin spawns with the id of the match that created it. */
    private NamespacedKey matchKey;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        matchKey = new NamespacedKey(this, "match");
        settings = new Settings(this);
        crashGuard = new CrashGuard(this);
        game = new GameManager(this);
        ghosts = new GhostManager(this);
        bodies = new BodyManager(this);
        kills = new KillManager(this);
        sabotage = new SabotageManager(this);
        tasks = new TaskManager(this);
        meetings = new MeetingManager(this);
        hud = new HudManager(this);
        pack = new HudPack(this);
        pack.enable();
        tablet = new Tablet(this);
        compass = new StructureCompass(this);
        worlds = new MatchWorlds(this);
        barter = new BarterManager(this);
        checkpoints = new CheckpointManager(this);
        disguises = new DisguiseManager(this);
        // Match worlds from before a restart are never loaded again; remove their folders.
        worlds.cleanup();

        // Clean up after a match that was interrupted by a crash or restart.
        crashGuard.recover();
        for (World world : Bukkit.getWorlds()) {
            for (Entity entity : world.getEntities()) {
                if (isOurs(entity)) {
                    entity.remove();
                }
            }
        }

        Bukkit.getPluginManager().registerEvents(new GameListener(this), this);
        Bukkit.getPluginManager().registerEvents(tasks, this);
        Bukkit.getPluginManager().registerEvents(pack, this);
        Bukkit.getPluginManager().registerEvents(tablet, this);
        Bukkit.getPluginManager().registerEvents(compass, this);
        Bukkit.getPluginManager().registerEvents(worlds, this);
        Bukkit.getPluginManager().registerEvents(barter, this);
        Bukkit.getPluginManager().registerEvents(checkpoints, this);
        Bukkit.getPluginManager().registerEvents(disguises, this);
        // Players who are already online (a plugin reload) get the pack too.
        Bukkit.getOnlinePlayers().forEach(pack::send);

        AdminCommand admin = new AdminCommand(this);
        bind("impostor", admin, admin);
        PlayerCommands player = new PlayerCommands(this);
        for (String name : new String[] {"eliminate", "sabotage", "report", "meeting", "vote", "tasks", "role", "hud", "spectate", "morph"}) {
            bind(name, player, player);
        }
        getLogger().info("SpeedrunImpostor enabled. Use /impostor start to begin a match.");
    }

    private void bind(String name, org.bukkit.command.CommandExecutor executor, org.bukkit.command.TabCompleter completer) {
        PluginCommand command = getCommand(name);
        if (command == null) {
            getLogger().severe("Command '" + name + "' is missing from plugin.yml.");
            return;
        }
        command.setExecutor(executor);
        command.setTabCompleter(completer);
    }

    @Override
    public void onDisable() {
        if (game != null && game.isActive()) {
            game.stop("The server is shutting down.");
        }
        if (worlds != null) {
            worlds.markForDeletion();
        }
        if (pack != null) {
            pack.disable();
        }
    }

    public void reload() {
        settings.load();
        tasks.loadDefinitions();
        barter.load();
        compass.load();
    }

    public void tag(Entity entity) {
        entity.getPersistentDataContainer().set(matchKey, PersistentDataType.STRING, game.matchId());
    }

    /** True for bodies, the emergency button and anything else this plugin spawned. */
    public boolean isOurs(Entity entity) {
        return entity.getPersistentDataContainer().has(matchKey, PersistentDataType.STRING);
    }

    /** True for a plugin entity that belongs to a match which is no longer running. */
    public boolean isStale(Entity entity) {
        String id = entity.getPersistentDataContainer().get(matchKey, PersistentDataType.STRING);
        return id != null && (!game.isActive() || !id.equals(game.matchId()));
    }

    public Settings settings() {
        return settings;
    }

    public CrashGuard crashGuard() {
        return crashGuard;
    }

    public GameManager game() {
        return game;
    }

    public GhostManager ghosts() {
        return ghosts;
    }

    public BodyManager bodies() {
        return bodies;
    }

    public KillManager kills() {
        return kills;
    }

    public SabotageManager sabotage() {
        return sabotage;
    }

    public TaskManager tasks() {
        return tasks;
    }

    public MeetingManager meetings() {
        return meetings;
    }

    public HudManager hud() {
        return hud;
    }

    public HudPack pack() {
        return pack;
    }

    public Tablet tablet() {
        return tablet;
    }

    public StructureCompass compass() {
        return compass;
    }

    public MatchWorlds worlds() {
        return worlds;
    }

    public BarterManager barter() {
        return barter;
    }

    public CheckpointManager checkpoints() {
        return checkpoints;
    }

    public DisguiseManager disguises() {
        return disguises;
    }
}
