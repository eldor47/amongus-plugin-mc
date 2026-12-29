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
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

public final class SpeedrunImpostorPlugin extends JavaPlugin {

    private Settings settings;
    private CrashGuard crashGuard;
    private GameManager game;
    private GhostManager ghosts;
    private BodyManager bodies;
    private com.eldor.speedrunimpostor.game.WinScene winScene;
    private KillManager kills;
    private com.eldor.speedrunimpostor.game.Tips tips;
    private SabotageManager sabotage;
    private TaskManager tasks;
    private com.eldor.speedrunimpostor.game.SplitLocks locks;
    private MeetingManager meetings;
    private HudManager hud;
    private HudPack pack;
    private com.eldor.speedrunimpostor.hud.LocatorFaces faces;
    private Tablet tablet;
    private StructureCompass compass;
    private com.eldor.speedrunimpostor.gui.HatStation hats;
    private com.eldor.speedrunimpostor.world.LobbyRules lobbyRules;
    private com.eldor.speedrunimpostor.world.GameRoom room;
    private com.eldor.speedrunimpostor.world.LobbyDatapacks datapacks;
    private com.eldor.speedrunimpostor.game.SeedVote seedVote;
    private com.eldor.speedrunimpostor.world.LobbyCourses courses;
    private MatchWorlds worlds;
    private BarterManager barter;
    private CheckpointManager checkpoints;
    private DisguiseManager disguises;
    private com.eldor.speedrunimpostor.world.CustomGen customGen;
    private com.eldor.speedrunimpostor.game.RoleManager roles;
    private com.eldor.speedrunimpostor.gui.SettingsMenu settingsMenu;
    /** Marks every entity the plugin spawns with the id of the match that created it. */
    private NamespacedKey matchKey;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        com.eldor.speedrunimpostor.world.InvertedWorlds.installFortressHeight();
        matchKey = new NamespacedKey(this, "match");
        settings = new Settings(this);
        crashGuard = new CrashGuard(this);
        game = new GameManager(this);
        seedVote = new com.eldor.speedrunimpostor.game.SeedVote(this);
        ghosts = new GhostManager(this);
        bodies = new BodyManager(this);
        winScene = new com.eldor.speedrunimpostor.game.WinScene(this);
        kills = new KillManager(this);
        tips = new com.eldor.speedrunimpostor.game.Tips(this);
        sabotage = new SabotageManager(this);
        tasks = new TaskManager(this);
        locks = new com.eldor.speedrunimpostor.game.SplitLocks(this);
        meetings = new MeetingManager(this);
        hud = new HudManager(this);
        pack = new HudPack(this);
        pack.enable();
        faces = new com.eldor.speedrunimpostor.hud.LocatorFaces(this);
        faces.enable();
        tablet = new Tablet(this);
        compass = new StructureCompass(this);
        worlds = new MatchWorlds(this);
        new com.eldor.speedrunimpostor.world.InvertedFauna(this);
        hats = new com.eldor.speedrunimpostor.gui.HatStation(this);
        lobbyRules = new com.eldor.speedrunimpostor.world.LobbyRules(this);
        courses = new com.eldor.speedrunimpostor.world.LobbyCourses(this);
        customGen = new com.eldor.speedrunimpostor.world.CustomGen(this);
        customGen.install(getFile());
        datapacks = new com.eldor.speedrunimpostor.world.LobbyDatapacks(this);
        room = new com.eldor.speedrunimpostor.world.GameRoom(this);
        barter = new BarterManager(this);
        checkpoints = new CheckpointManager(this);
        disguises = new DisguiseManager(this);
        roles = new com.eldor.speedrunimpostor.game.RoleManager(this);
        settingsMenu = new com.eldor.speedrunimpostor.gui.SettingsMenu(this);
        settingsMenu.check();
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
        Bukkit.getPluginManager().registerEvents(tasks.stats(), this);
        Bukkit.getPluginManager().registerEvents(tasks.sites(), this);
        Bukkit.getPluginManager().registerEvents(tasks.sites().parkour(), this);
        Bukkit.getPluginManager().registerEvents(tasks.bounties(), this);
        Bukkit.getPluginManager().registerEvents(tasks.errands(), this);
        Bukkit.getPluginManager().registerEvents(locks, this);
        Bukkit.getPluginManager().registerEvents(pack, this);
        Bukkit.getPluginManager().registerEvents(tablet, this);
        Bukkit.getPluginManager().registerEvents(compass, this);
        Bukkit.getPluginManager().registerEvents(hats, this);
        Bukkit.getPluginManager().registerEvents(lobbyRules, this);
        Bukkit.getPluginManager().registerEvents(datapacks, this);
        Bukkit.getPluginManager().registerEvents(room, this);
        Bukkit.getPluginManager().registerEvents(courses, this);
        Bukkit.getPluginManager().registerEvents(worlds, this);
        Bukkit.getPluginManager().registerEvents(customGen, this);
        Bukkit.getPluginManager().registerEvents(barter, this);
        Bukkit.getPluginManager().registerEvents(checkpoints, this);
        Bukkit.getPluginManager().registerEvents(disguises, this);
        Bukkit.getPluginManager().registerEvents(roles, this);
        Bukkit.getPluginManager().registerEvents(sabotage.games(), this);
        Bukkit.getPluginManager().registerEvents(sabotage.crises(), this);
        // Players who are already online (a plugin reload) get the pack too.
        Bukkit.getOnlinePlayers().forEach(pack::send);

        AdminCommand admin = new AdminCommand(this);
        bind("impostor", admin, admin);
        PlayerCommands player = new PlayerCommands(this);
        for (String name : new String[] {"eliminate", "sabotage", "report", "meeting", "vote", "ready", "tasks", "intel", "stats", "sites", "seedvote", "parkour", "role", "roles", "hud", "spectate", "lobby", "morph", "ability", "track", "checkpoint", "eyecopy"}) {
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
        if (courses != null) {
            courses.disable();
        }
        if (room != null) {
            room.disable();
        }
        if (game != null && game.isActive()) {
            game.stop("The server is shutting down.");
        }
        if (winScene != null) {
            winScene.stop();
        }
        if (worlds != null) {
            worlds.markForDeletion();
        }
        if (pack != null) {
            pack.disable();
        }
    }

    /**
     * One of the plugin's files other than config.yml, tasks.yml for instance. Anything the
     * server's copy leaves out is read from the copy in the jar.
     * <p>
     * The file is written out the first time, so that the owner has something to edit. A copy
     * nobody has edited since is replaced when a new version of the plugin brings a newer one,
     * so new tasks arrive by themselves; a copy that was edited is never touched.
     */
    public YamlConfiguration dataFile(String name) {
        File file = new File(getDataFolder(), name);
        YamlConfiguration config = new YamlConfiguration();
        try (InputStream in = getResource(name)) {
            if (in == null) {
                throw new IOException("the plugin's jar has no " + name);
            }
            byte[] shipped = in.readAllBytes();
            String shippedMark = fingerprint(shipped);
            File marks = new File(getDataFolder(), "shipped-files.yml");
            YamlConfiguration known = YamlConfiguration.loadConfiguration(marks);
            String key = name.replace('.', '_');
            if (!file.exists()) {
                getDataFolder().mkdirs();
                Files.write(file.toPath(), shipped);
                known.set(key, shippedMark);
                known.save(marks);
            } else {
                String mine = fingerprint(Files.readAllBytes(file.toPath()));
                boolean untouched = mine.equals(known.getString(key));
                // Changed only in the settings menu: replaced as well, with those changes made again.
                boolean inGameOnly = !untouched && mine.equals(known.getString(key + "-menu"))
                        && !shippedMark.equals(known.getString(key));
                if (!mine.equals(shippedMark) && (untouched || inGameOnly)) {
                    String text = new String(shipped, StandardCharsets.UTF_8);
                    int kept = 0;
                    org.bukkit.configuration.ConfigurationSection edits = known.getConfigurationSection(key + "-edits");
                    if (inGameOnly && edits != null) {
                        for (String path : edits.getKeys(true)) {
                            if (edits.isConfigurationSection(path)) {
                                continue;
                            }
                            try {
                                text = com.eldor.speedrunimpostor.util.YamlLines.set(text, path, edits.get(path));
                                kept++;
                            } catch (IllegalStateException e) {
                                getLogger().warning("The setting " + path + " made in the settings menu could not be carried into the new " + name + ": " + e.getMessage());
                            }
                        }
                    }
                    Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
                    known.set(key, shippedMark);
                    if (kept > 0) {
                        known.set(key + "-menu", fingerprint(text.getBytes(StandardCharsets.UTF_8)));
                    } else {
                        known.set(key + "-menu", null);
                        known.set(key + "-edits", null);
                    }
                    known.save(marks);
                    getLogger().info(name + " had not been edited, so it was replaced by this version's"
                            + (kept == 1 ? ", with the setting changed in the settings menu kept." : kept > 1 ? ", with the " + kept + " settings changed in the settings menu kept." : "."));
                }
            }
            config.setDefaults(YamlConfiguration.loadConfiguration(new InputStreamReader(new ByteArrayInputStream(shipped), StandardCharsets.UTF_8)));
        } catch (IOException e) {
            getLogger().warning("Could not write " + name + ": " + e.getMessage() + ". The settings built into the plugin are used.");
        }
        if (file.exists()) {
            try {
                config.load(file);
            } catch (IOException | InvalidConfigurationException e) {
                getLogger().severe(name + " could not be read, so the settings built into the plugin are used: " + e.getMessage());
            }
        }
        return config;
    }

    /**
     * The settings menu changed a value in one of these files. A file that had not been edited
     * by hand stays one that a new version may replace, and the change is noted so that it can
     * be made again in the new file.
     */
    public void editedInGame(String name, byte[] before, byte[] after, String path, Object value) {
        try {
            File marks = new File(getDataFolder(), "shipped-files.yml");
            YamlConfiguration known = YamlConfiguration.loadConfiguration(marks);
            String key = name.replace('.', '_');
            String was = fingerprint(before);
            if (was.equals(known.getString(key)) || was.equals(known.getString(key + "-menu"))) {
                known.set(key + "-menu", fingerprint(after));
                known.set(key + "-edits." + path, value);
                known.save(marks);
            }
        } catch (IOException e) {
            getLogger().warning("Could not note the change to " + name + ": " + e.getMessage());
        }
    }

    /** A checksum of a text file that does not change when only its line endings do, as an upload can cause. */
    private static String fingerprint(byte[] content) throws IOException {
        try {
            byte[] text = new String(content, StandardCharsets.UTF_8).replace("\r", "").getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text));
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    /**
     * What a preset of the game room changes, laid over config.yml for the length of a match:
     * setting by setting, in memory only. The file is never written with them. Reading the
     * file again lays them back on, and saving it takes them off for the moment of the save.
     */
    private final java.util.Map<String, Object> overlay = new java.util.LinkedHashMap<>();
    /** What config.yml itself says for each of those settings; null where it leaves one to its default. */
    private final java.util.Map<String, Object> under = new java.util.HashMap<>();

    public java.util.Map<String, Object> overlay() {
        return java.util.Collections.unmodifiableMap(overlay);
    }

    /** Takes off what was laid over the settings, and lays these over them. The caller reloads. */
    public void overlay(java.util.Map<String, Object> values) {
        org.bukkit.configuration.file.FileConfiguration config = getConfig();
        for (String path : overlay.keySet()) {
            config.set(path, under.get(path));
        }
        overlay.clear();
        under.clear();
        overlay.putAll(values);
        lay();
    }

    private void lay() {
        org.bukkit.configuration.file.FileConfiguration config = getConfig();
        for (java.util.Map.Entry<String, Object> entry : overlay.entrySet()) {
            under.put(entry.getKey(), config.isSet(entry.getKey()) ? config.get(entry.getKey()) : null);
            config.set(entry.getKey(), entry.getValue());
        }
    }

    @Override
    public void reloadConfig() {
        super.reloadConfig();
        if (!overlay.isEmpty()) {
            under.clear();
            lay();
        }
    }

    @Override
    public void saveConfig() {
        if (overlay.isEmpty()) {
            super.saveConfig();
            return;
        }
        org.bukkit.configuration.file.FileConfiguration config = getConfig();
        for (java.util.Map.Entry<String, Object> entry : overlay.entrySet()) {
            Object now = config.get(entry.getKey());
            if (java.util.Objects.equals(now, entry.getValue())) {
                config.set(entry.getKey(), under.get(entry.getKey()));
            } else {
                // Somebody set it on purpose in the meantime: that is what the file says from now on.
                under.put(entry.getKey(), now);
            }
        }
        try {
            super.saveConfig();
        } finally {
            for (java.util.Map.Entry<String, Object> entry : overlay.entrySet()) {
                config.set(entry.getKey(), entry.getValue());
            }
        }
    }

    public void reload() {
        settings.load();
        customGen.loadSettings();
        faces.refreshAll();
        tasks.loadDefinitions();
        locks.load();
        barter.load();
        compass.load();
        hats.load();
        lobbyRules.load();
        datapacks.load();
        room.load();
        seedVote.load();
        if (settingsMenu != null) {
            settingsMenu.reloaded();
        }
    }

    public com.eldor.speedrunimpostor.gui.SettingsMenu settingsMenu() {
        return settingsMenu;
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

    public com.eldor.speedrunimpostor.game.Tips tips() {
        return tips;
    }

    /** /impostor defaults: config.yml or tasks.yml as this version ships them. */
    public Defaults defaults() {
        return new Defaults(this);
    }

    public SabotageManager sabotage() {
        return sabotage;
    }

    public TaskManager tasks() {
        return tasks;
    }

    /** The optional locks on the Nether and the End that crew tasks open. */
    public com.eldor.speedrunimpostor.game.SplitLocks locks() {
        return locks;
    }

    public MeetingManager meetings() {
        return meetings;
    }

    public com.eldor.speedrunimpostor.game.WinScene winScene() {
        return winScene;
    }

    public HudManager hud() {
        return hud;
    }

    public HudPack pack() {
        return pack;
    }

    public com.eldor.speedrunimpostor.hud.LocatorFaces faces() {
        return faces;
    }

    public Tablet tablet() {
        return tablet;
    }

    public StructureCompass compass() {
        return compass;
    }

    public com.eldor.speedrunimpostor.gui.HatStation hats() {
        return hats;
    }

    public com.eldor.speedrunimpostor.world.LobbyRules lobbyRules() {
        return lobbyRules;
    }

    /** The part of the lobby that says who plays (lobby.game-room). */
    public com.eldor.speedrunimpostor.world.GameRoom room() {
        return room;
    }

    public com.eldor.speedrunimpostor.world.LobbyDatapacks datapacks() {
        return datapacks;
    }

    public com.eldor.speedrunimpostor.game.SeedVote seedVote() {
        return seedVote;
    }

    public com.eldor.speedrunimpostor.world.LobbyCourses courses() {
        return courses;
    }

    public MatchWorlds worlds() {
        return worlds;
    }

    public com.eldor.speedrunimpostor.world.CustomGen customGen() {
        return customGen;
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

    public com.eldor.speedrunimpostor.game.RoleManager roles() {
        return roles;
    }
}
