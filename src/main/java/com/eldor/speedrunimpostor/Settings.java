package com.eldor.speedrunimpostor;

import com.eldor.speedrunimpostor.game.SabotageManager.SabotageType;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.Material;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Pose;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Typed view of config.yml. Rebuilt on every reload. */
public final class Settings {

    /** Per-sabotage configuration. */
    public static final class Ability {
        public boolean enabled;
        public int unlockSeconds;
        public int durationSeconds;
        public boolean affectImpostor;
    }

    private final SpeedrunImpostorPlugin plugin;

    public int durationSeconds;
    public int minPlayers;
    public int impostorCount;
    /** From this many players on, that many impostors (match.impostors-by-players); empty = always impostorCount. */
    public final java.util.TreeMap<Integer, Integer> impostorSteps = new java.util.TreeMap<>();
    /** Everyone is told at the start how many impostors the match has. */
    public boolean announceImpostors;
    /** How much each earlier turn as impostor cuts a player's chance of the next. 1 = plain chance. */
    public double impostorRepeatWeight;
    public int startCountdown;
    public boolean preparePlayers;
    public boolean teleportToSpawn;
    public boolean resetTime;
    public boolean disablePvp;
    public boolean hideTabList;
    public boolean hideNametags;
    /** Take back every player's advancements when a match starts. */
    public boolean resetAdvancements;
    /** The crew wins the moment no impostor is left in the match, without having to kill the dragon. */
    public boolean crewWinsWhenImpostorsGone;
    /** Morph: the Morphling borrows another player's skin and name. */
    public int morphUnlock;
    public int morphDuration;
    public int morphCooldown;
    public boolean morphEndsOnKill;
    /** An ordinary death (lava, mobs, a fall) keeps the player's items and levels. */
    public boolean keepInventory;

    public double killRange;
    public int killCooldown;
    public int killGrace;
    public int postMeetingKillCooldown;
    public boolean killLineOfSight;
    public boolean killHotkey;
    public boolean killLogAttempts;
    public boolean dropInventory;
    public double reportRange;
    public Pose bodyPose;
    /** Players this close to a body see it outlined and labelled. 0 = never. */
    public double bodyHighlightRange;
    /** A living crewmate this close to a body has found it. 0 = only a report counts. */
    public double bodyFoundRange;

    public int emergencyMeetings;
    /**
     * Emergency meetings each player may call per match, from anywhere. Above zero this replaces
     * the shared pool ({@link #emergencyMeetings}) and the need to stand at the button.
     */
    public int meetingsPerPlayer;
    public int emergencyCooldown;
    public int discussionSeconds;
    /** Who has to ask before the discussion is cut short: "majority", "all" or "off". */
    public String skipDiscussion;
    public int votingSeconds;
    public int resultsSeconds;
    public boolean endVotingEarly;
    /** A vote-out says whether the player was an impostor. */
    public boolean revealRole;
    /** It also names their role (Janitor, Sheriff...). Only with revealRole. */
    public boolean revealSpecialRole;
    public boolean showVotes;
    public boolean callAnywhere;
    public double buttonRadius;
    public boolean pauseTimer;
    public boolean freezeWorld;
    /** A player voted out is shot out of the room (the Jester goes up like a firework) for everyone to see. */
    public boolean ejectAnimation;
    /** How long the winners stand in the meeting room after a crew or impostor win. 0 = no scene. */
    public int winSceneSeconds;
    public int returnProtection;
    /** Eliminated players are brought to the meeting room for the meeting, then put back. */
    public boolean bringSpectators;
    /** Potion effects last as long after a meeting as they had left when it began. */
    public boolean pausePotions;
    /** Seconds of blindness for the players a meeting puts back. 0 = none. */
    public int blindnessAfterMeeting;
    public boolean blindImpostors;

    public boolean checkpointsEnabled;
    public boolean checkpointOverridesBeds;
    /** Seconds a player waits to respawn when deaths cost no items. 0 = no wait. */
    public int respawnCountdown;
    /** Everyone else sees a figure of a player who is waiting to respawn, where they will come back. */
    public boolean showRespawning;
    /** Leaving the Nether after its objectives moves the checkpoint to the portal's overworld side. */
    public boolean blindCheckpoint;
    /** "auto" (only when keep-inventory is off), "true" or "false". */
    /** Show the "Go to the checkpoint" button on the tablet. */
    public boolean checkpointButton;
    public int checkpointCooldown;
    public Location roomLocation;
    public Location buttonLocation;
    public Location fallbackLocation;

    public int sabotageCooldown;
    /** Eliminated impostors can go on sabotaging for the ones still alive, on a cooldown of their own. */
    public boolean ghostSabotage;
    public int ghostSabotageCooldown;
    /** True = an eliminated impostor can only sabotage while another impostor is alive. */
    public boolean ghostNeedsImpostor;
    /** Need for Speed: how long a player may stand still before they explode. */
    public int speedStandStill;
    /** Tag: how long whoever just passed it on cannot be tagged back. */
    public int tagBackSeconds;
    public final Map<SabotageType, Ability> abilities = new EnumMap<>(SabotageType.class);
    public int fatigueLevel;
    /** Earthquake also slows and weakens; 0 leaves that effect out. */
    public int slownessLevel;
    public int weaknessLevel;
    /** What Rust removes from inventories. */
    public final Set<Material> rustItems = EnumSet.noneOf(Material.class);
    /** Spawner mobs that Spawner Lockdown stops; empty means every spawner. */
    public final Set<EntityType> lockdownMobs = EnumSet.noneOf(EntityType.class);
    public double chaosMinDistance;
    public double chaosMaxDistance;

    /** Everything about the personal tasks themselves is in tasks.yml, which TaskManager reads. */
    public boolean tasksEnabled;
    /** Crew objectives name three players, at least one of them no impostor. */
    public boolean exonerateReward;
    /** How many of the crew objectives do that, per match. */
    public int specialClears;

    public int disconnectGrace;
    public final List<String> ghostBlockedCommands = new ArrayList<>();
    public String hudTitle;
    /** The players' faces on the locator bar in place of its coloured dots. */
    public boolean locatorHeads;
    /** When a kill lowers the count everyone sees: "found", "meeting" or "instant". */
    public String aliveCount;
    /** The compact strip at the top of the screen. */
    public boolean hudStrip;
    /** Where intel and task notes go: "screen", "chat" or "both". */
    public String notices;
    /** How long a line of intel stays on the screen. */
    public int noticeSeconds;
    /** Whether the detailed sidebar is open by default; players flip it with /hud. */
    public boolean hudSidebar;

    public boolean tabletEnabled;
    /** Hotbar slot index (0-8) the tablet is placed in when it is free. */
    public int tabletSlot;
    public String tabletName;
    /** The optional compass that points to the nearest structure. */
    public boolean compassEnabled;
    public int compassSlot;
    public String compassName;
    public boolean compassDistance;
    /** A right-click opens a screen to pick from; without it, it moves on to the next kind. */
    public boolean compassMenu;
    /** The compass leaves the stronghold out until the crew has left the Nether for it. */
    public boolean compassStrongholdAfterBlind;

    /** Each match gets a newly generated world, deleted afterwards. */
    public boolean freshWorld;
    /** Seeds to play, as written in the config. Empty means a random seed every match. */
    public final List<String> seeds = new ArrayList<>();
    public boolean seedsRandomOrder;
    /** Width of the world border around the match spawn, in chunks; 0 means no border. */
    public int borderChunks;
    /** Custom world generation: match worlds get the structures of the listed datapacks. Off = exactly what the seed gives. */
    public boolean customGen;
    /** With custom generation: what a match may start next to. One is picked for each match. */
    public java.util.List<com.eldor.speedrunimpostor.world.SeedType> seedTypes = java.util.List.of();
    /** Iron ingots the first chest opened in that structure holds at least. */
    public int seedIron;
    /** Lava pools made within eight chunks of the start. */
    public int lavaPools;
    /** The lava pools are made with custom generation off too. */
    public boolean lavaPoolsWhenOff;
    /** Trees are planted by the start when there are none near. */
    public boolean seedWood;
    /** How far from a village, ruined portal or desert temple the match may start, in blocks; 0 = right beside it. */
    public int structureDistance;
    /** How far from the game's nearest stronghold the seed type's structure stands: nearest and furthest, in blocks. {0, 0} = near the middle of the world. */
    public int[] strongholdDistance = {0, 0};
    /** A fortress and a bastion within twelve chunks of where the players come out in the Nether. */
    public boolean netherStructures;
    /** Half of what lies under rock of those two is opened up. */
    public boolean netherOpen;
    /** Datapack namespaces, besides the plugin's own, whose structures are only built in custom match worlds. */
    public java.util.List<String> customNamespaces = java.util.List.of();
    /** Take the border away once the first eye of ender is crafted, so the stronghold can be reached. */
    public boolean borderOpens;
    public boolean surfacePortals;

    /** Special roles: off as a whole, or one at a time. */
    public boolean rolesEnabled;
    public boolean rolesAnnounce;
    public final Map<com.eldor.speedrunimpostor.game.SpecialRole, Boolean> roleOn = new EnumMap<>(com.eldor.speedrunimpostor.game.SpecialRole.class);
    /** Chance, in percent, that an impostor is dealt a role. */
    public int impostorRoleChance;
    /** How many crewmates are dealt a crew role (the Jester is extra). */
    public int crewRolesPerMatch;
    public int jesterMinPlayers;
    public int janitorCooldown;
    public int sniperCooldown;
    public boolean sniperPierce;
    public int wraithSeconds;
    public double wraithRange;
    public int wraithCooldown;
    public int underdogCooldown;
    public int poisonDelay;
    public int poisonWarning;
    public int sheriffCooldown;
    /** How many votes the Mayor's one vote counts for. */
    public int mayorVotes;
    /** The Engineer's fixes per match, and the wait after one. */
    public int engineerUses;
    public int engineerCooldown;
    /** The Seer's looks per match, and the wait after one. */
    public int seerUses;
    public int seerCooldown;
    /** Blocks within which the Seer feels a death, and which way it was. 0 = never. */
    public int seerSenseRange;
    /** The player's own role on the HUD strip. */
    public boolean hudRole;
    /** Advancements in chat during a match: "vanilla", "all", "progress" or "off". */
    public String advancements;
    /** One-time hints for new players, shown when the thing they are about first comes up. */
    public boolean tips;
    /** The tablet's lower rows with a word on every button ("labelled"), or the icons of before ("classic"). */
    public boolean tabletLabelled;
    public int trackerUpdate;
    public int trackerSwitch;
    /** How long a protection lasts, and how long the Protector waits after casting one, in seconds. */
    public int protectorSeconds;
    public int protectorCooldown;
    /** False = the Protector can only cast once they have been eliminated. */
    public boolean protectorAlive;
    /** Everyone is told when a protection is cast: not by whom, and not on whom. */
    public boolean protectorAnnounce;
    /** Match second after which the impostors being gone no longer makes a Traitor. */
    public int traitorUntil;
    public int traitorMinCrew;
    public int traitorGrace;
    public boolean traitorAnnounce;
    /** How long a match waits with nobody online before it is called off. */
    public int abandonSeconds;

    public boolean packEnabled;
    public boolean packRequired;
    public int packPort;
    public String packHost;
    public String packUrl;
    public String packPrompt;
    /** Put the sound files from the plugin's sounds folder in the pack and play them to players who have it. */
    public boolean packSounds;

    public Settings(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
        load();
    }

    public void load() {
        plugin.reloadConfig();
        FileConfiguration c = plugin.getConfig();

        durationSeconds = Math.max(60, c.getInt("match.duration-seconds", 2400));
        minPlayers = Math.max(2, c.getInt("match.min-players", 4));
        impostorCount = Math.max(1, c.getInt("match.impostor-count", 1));
        impostorSteps.clear();
        impostorSteps.putAll(steps(c.getString("match.impostors-by-players", "")));
        announceImpostors = c.getBoolean("match.announce-impostor-count", true);
        impostorRepeatWeight = Math.max(0.0, Math.min(1.0, c.getDouble("match.impostor-repeat-weight", 0.35)));
        startCountdown = Math.max(0, c.getInt("match.start-countdown-seconds", 10));
        preparePlayers = c.getBoolean("match.prepare-players", true);
        teleportToSpawn = c.getBoolean("match.teleport-to-spawn", true);
        resetTime = c.getBoolean("match.reset-time", true);
        disablePvp = c.getBoolean("match.disable-pvp", true);
        hideTabList = c.getBoolean("match.hide-tab-list", true);
        hideNametags = c.getBoolean("match.hide-nametags", false);
        resetAdvancements = c.getBoolean("match.reset-advancements", true);
        crewWinsWhenImpostorsGone = c.getBoolean("match.crew-wins-when-impostors-gone", false);
        morphUnlock = Math.max(0, c.getInt("morph.unlock-seconds", 300));
        morphDuration = Math.max(1, c.getInt("morph.duration-seconds", 30));
        morphCooldown = Math.max(0, c.getInt("morph.cooldown-seconds", 180));
        morphEndsOnKill = c.getBoolean("morph.ends-on-kill", false);
        keepInventory = c.getBoolean("match.keep-inventory", true);

        killRange = Math.max(1.0, c.getDouble("kill.range", 3.0));
        killCooldown = Math.max(0, c.getInt("kill.cooldown-seconds", 45));
        killGrace = Math.max(0, c.getInt("kill.grace-seconds", 60));
        postMeetingKillCooldown = Math.max(0, c.getInt("kill.post-meeting-cooldown-seconds", 30));
        killLineOfSight = c.getBoolean("kill.require-line-of-sight", true);
        killHotkey = c.getBoolean("kill.sneak-swap-hotkey", true);
        killLogAttempts = c.getBoolean("kill.log-attempts", true);
        dropInventory = c.getBoolean("kill.drop-victim-inventory", true);
        reportRange = Math.max(1.0, c.getDouble("kill.report-range", 4.0));
        bodyPose = parsePose(c.getString("kill.body-pose", "SLEEPING"));
        bodyHighlightRange = Math.max(0.0, c.getDouble("kill.body-highlight-range", 8.0));
        bodyFoundRange = Math.max(0.0, c.getDouble("kill.body-found-range", 8.0));

        emergencyMeetings = Math.max(0, c.getInt("meeting.emergency-meetings", 3));
        meetingsPerPlayer = Math.max(0, c.getInt("meeting.calls-per-player", 1));
        emergencyCooldown = Math.max(0, c.getInt("meeting.emergency-cooldown-seconds", 60));
        discussionSeconds = Math.max(0, c.getInt("meeting.discussion-seconds", 90));
        // An unquoted off in YAML is read as the boolean false, so that spelling counts too.
        skipDiscussion = switch (String.valueOf(c.get("meeting.skip-discussion", "majority")).trim().toLowerCase(Locale.ROOT)) {
            case "all", "everyone", "unanimous" -> "all";
            case "off", "false", "no", "none", "never" -> "off";
            default -> "majority";
        };
        votingSeconds = Math.max(5, c.getInt("meeting.voting-seconds", 20));
        resultsSeconds = Math.max(2, c.getInt("meeting.results-seconds", 6));
        endVotingEarly = c.getBoolean("meeting.end-voting-when-all-voted", true);
        revealRole = c.getBoolean("meeting.reveal-role-on-eject", true);
        revealSpecialRole = revealRole && c.getBoolean("meeting.reveal-special-role-on-eject", false);
        showVotes = c.getBoolean("meeting.show-individual-votes", false);
        callAnywhere = c.getBoolean("meeting.call-anywhere", false);
        buttonRadius = Math.max(1.0, c.getDouble("meeting.button-radius", 5.0));
        pauseTimer = c.getBoolean("meeting.pause-match-timer", true);
        freezeWorld = c.getBoolean("meeting.freeze-world", true);
        ejectAnimation = c.getBoolean("meeting.eject-animation", true);
        winSceneSeconds = Math.max(0, Math.min(60, c.getInt("match.win-scene-seconds", 10)));
        returnProtection = Math.max(0, c.getInt("meeting.return-protection-seconds", 5));
        bringSpectators = c.getBoolean("meeting.bring-spectators", true);
        pausePotions = c.getBoolean("meeting.pause-potion-effects", true);
        blindnessAfterMeeting = Math.max(0, c.getInt("meeting.blindness-after-seconds", 5));
        blindImpostors = c.getBoolean("meeting.blind-impostors", true);

        checkpointsEnabled = c.getBoolean("checkpoints.enabled", true);
        checkpointOverridesBeds = c.getBoolean("checkpoints.override-beds", true);
        respawnCountdown = Math.max(0, c.getInt("checkpoints.respawn-countdown-seconds", 30));
        showRespawning = c.getBoolean("checkpoints.show-respawning", true);
        blindCheckpoint = c.getBoolean("checkpoints.blind", true);
        // Anything but false shows it, including "auto" from configs written when it depended on keep-inventory.
        checkpointButton = !"false".equalsIgnoreCase(String.valueOf(c.get("checkpoints.tablet-button", "true")).trim());
        checkpointCooldown = Math.max(0, c.getInt("checkpoints.teleport-cooldown-seconds", 120));
        roomLocation = readLocation(c.getConfigurationSection("meeting.room-location"));
        buttonLocation = readLocation(c.getConfigurationSection("meeting.button-location"));
        fallbackLocation = readLocation(c.getConfigurationSection("meeting.fallback-location"));

        sabotageCooldown = Math.max(0, c.getInt("sabotage.cooldown-seconds", 120));
        ghostSabotage = c.getBoolean("sabotage.ghost-sabotage", true);
        ghostSabotageCooldown = Math.max(0, c.getInt("sabotage.ghost-cooldown-seconds", 75));
        ghostNeedsImpostor = c.getBoolean("sabotage.ghost-needs-living-impostor", false);
        speedStandStill = Math.max(1, c.getInt("sabotage.abilities.need-for-speed.stand-still-seconds", 3));
        tagBackSeconds = Math.max(0, c.getInt("sabotage.abilities.tag.no-tag-back-seconds", 2));
        abilities.clear();
        for (SabotageType type : SabotageType.values()) {
            String path = "sabotage.abilities." + type.configKey + ".";
            Ability ability = new Ability();
            ability.enabled = c.getBoolean(path + "enabled", type.enabledByDefault);
            ability.unlockSeconds = Math.max(0, c.getInt(path + "unlock-seconds", type.defaultUnlock));
            ability.durationSeconds = Math.max(0, c.getInt(path + "duration-seconds", type.defaultDuration));
            ability.affectImpostor = c.getBoolean(path + "affect-impostor", type.hitsImpostorByDefault);
            abilities.put(type, ability);
        }
        fatigueLevel = Math.max(1, c.getInt("sabotage.abilities.earthquake.fatigue-level", 3));
        slownessLevel = Math.max(0, c.getInt("sabotage.abilities.earthquake.slowness-level", 2));
        weaknessLevel = Math.max(0, c.getInt("sabotage.abilities.earthquake.weakness-level", 1));
        rustItems.clear();
        for (String name : c.getStringList("sabotage.abilities.rust.items")) {
            Material material = Material.matchMaterial(name);
            if (material == null) {
                plugin.getLogger().warning("sabotage.abilities.rust.items: unknown item '" + name + "'.");
            } else {
                rustItems.add(material);
            }
        }
        lockdownMobs.clear();
        for (String name : c.getStringList("sabotage.abilities.spawner-lockdown.mobs")) {
            try {
                lockdownMobs.add(EntityType.valueOf(name.toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException e) {
                plugin.getLogger().warning("sabotage.abilities.spawner-lockdown.mobs: unknown mob '" + name + "'.");
            }
        }
        chaosMinDistance = Math.max(1.0, c.getDouble("sabotage.abilities.chaos.min-distance", 6));
        chaosMaxDistance = Math.max(chaosMinDistance, c.getDouble("sabotage.abilities.chaos.max-distance", 16));

        tasksEnabled = c.getBoolean("tasks.enabled", true);
        // "exonerate" is what it was called when an objective cleared one player outright.
        String objectiveIntel = c.getString("tasks.special-reward", "none");
        exonerateReward = "three-names".equalsIgnoreCase(objectiveIntel) || "exonerate".equalsIgnoreCase(objectiveIntel);
        specialClears = exonerateReward ? Math.max(0, c.getInt("tasks.special-clears", 2)) : 0;
        disconnectGrace = Math.max(0, c.getInt("disconnect.grace-seconds", 120));
        abandonSeconds = Math.max(10, c.getInt("disconnect.abandon-after-seconds", 600));

        freshWorld = c.getBoolean("world.fresh-each-match", true);
        seedsRandomOrder = "random".equalsIgnoreCase(c.getString("world.seed-order", "cycle"));
        borderChunks = Math.max(0, c.getInt("world.border-size-chunks", 0));
        customGen = c.getBoolean("world.custom-generation.enabled", true);
        // "spawn-village" came first and meant the one seed type there was.
        java.util.List<com.eldor.speedrunimpostor.world.SeedType> types = new java.util.ArrayList<>();
        if (c.isList("world.custom-generation.seed-types")) {
            for (String name : c.getStringList("world.custom-generation.seed-types")) {
                com.eldor.speedrunimpostor.world.SeedType type = com.eldor.speedrunimpostor.world.SeedType.byId(name);
                if (type == null) {
                    plugin.getLogger().warning("world.custom-generation.seed-types: '" + name + "' is not a seed type. They are: "
                            + String.join(", ", com.eldor.speedrunimpostor.world.SeedType.ids()) + ".");
                } else if (!types.contains(type)) {
                    types.add(type);
                }
            }
        } else if (c.getBoolean("world.custom-generation.spawn-village", true)) {
            types.addAll(java.util.List.of(com.eldor.speedrunimpostor.world.SeedType.values()));
        }
        seedTypes = java.util.List.copyOf(types);
        seedIron = Math.max(0, c.getInt("world.custom-generation.iron", 4));
        lavaPools = Math.max(0, Math.min(4, c.getInt("world.custom-generation.lava-pools", 1)));
        lavaPoolsWhenOff = c.getBoolean("world.custom-generation.lava-pools-when-off", true);
        seedWood = c.getBoolean("world.custom-generation.wood", true);
        structureDistance = Math.max(0, Math.min(160, c.getInt("world.custom-generation.structure-distance", 100)));
        // Two numbers, nearest and furthest, or one: the furthest, with the nearest two thirds of it.
        // Read as it stands in the file: asked for as a list, a plain 0 there would be passed
        // over for the list the plugin's own file has, and the setting could not be turned off.
        Object hold = c.get("world.custom-generation.stronghold-distance");
        int furthest = 600;
        int nearest = 400;
        if (hold instanceof java.util.List<?> pair && !pair.isEmpty() && pair.get(pair.size() - 1) instanceof Number far) {
            furthest = far.intValue();
            nearest = pair.size() >= 2 && pair.get(0) instanceof Number near ? near.intValue() : furthest * 2 / 3;
        } else if (hold instanceof Number far) {
            furthest = far.intValue();
            nearest = furthest * 2 / 3;
        }
        furthest = furthest <= 0 ? 0 : Math.max(300, Math.min(2000, furthest));
        strongholdDistance = new int[] {furthest == 0 ? 0 : Math.max(250, Math.min(nearest, furthest - 50)), furthest};
        netherStructures = c.getBoolean("world.custom-generation.nether-structures", true);
        netherOpen = c.getBoolean("world.custom-generation.nether-open", true);
        customNamespaces = c.getStringList("world.custom-generation.namespaces").stream()
                .map(name -> name.trim().toLowerCase(java.util.Locale.ROOT)).filter(name -> !name.isEmpty()).toList();
        borderOpens = c.getBoolean("world.border-opens-for-stronghold", true);
        surfacePortals = c.getBoolean("world.surface-portals", true);

        rolesEnabled = c.getBoolean("roles.enabled", true);
        rolesAnnounce = c.getBoolean("roles.announce", true);
        for (com.eldor.speedrunimpostor.game.SpecialRole role : com.eldor.speedrunimpostor.game.SpecialRole.values()) {
            roleOn.put(role, c.getBoolean("roles." + role.id() + ".enabled", true));
        }
        impostorRoleChance = Math.max(0, Math.min(100, c.getInt("roles.impostor-role-chance", 100)));
        crewRolesPerMatch = Math.max(0, c.getInt("roles.crew-roles-per-match", 2));
        jesterMinPlayers = Math.max(1, c.getInt("roles.jester.min-players", 7));
        janitorCooldown = Math.max(0, c.getInt("roles.janitor.cooldown-seconds", 60));
        sniperCooldown = Math.max(1, c.getInt("roles.sniper.cooldown-seconds", 60));
        sniperPierce = c.getBoolean("roles.sniper.two-with-one-bolt", true);
        wraithSeconds = Math.max(3, c.getInt("roles.wraith.seconds", 20));
        wraithRange = Math.max(5.0, c.getDouble("roles.wraith.range", 40.0));
        wraithCooldown = Math.max(0, c.getInt("roles.wraith.cooldown-seconds", 120));
        underdogCooldown = Math.max(0, c.getInt("roles.underdog.cooldown-seconds", 20));
        poisonDelay = Math.max(0, c.getInt("roles.poisoner.delay-seconds", 30));
        poisonWarning = Math.max(0, Math.min(poisonDelay, c.getInt("roles.poisoner.warning-seconds", 10)));
        sheriffCooldown = Math.max(0, c.getInt("roles.sheriff.cooldown-seconds", 45));
        mayorVotes = Math.max(1, Math.min(5, c.getInt("roles.mayor.votes", 2)));
        engineerUses = Math.max(1, c.getInt("roles.engineer.uses", 2));
        engineerCooldown = Math.max(0, c.getInt("roles.engineer.cooldown-seconds", 120));
        seerUses = Math.max(1, c.getInt("roles.seer.uses", 1));
        seerCooldown = Math.max(0, c.getInt("roles.seer.cooldown-seconds", 180));
        seerSenseRange = Math.max(0, c.getInt("roles.seer.sense-range", 40));
        trackerUpdate = Math.max(1, c.getInt("roles.tracker.update-seconds", 5));
        trackerSwitch = Math.max(0, c.getInt("roles.tracker.switch-cooldown-seconds", 60));
        protectorSeconds = Math.max(1, c.getInt("roles.protector.seconds", 300));
        protectorCooldown = Math.max(0, c.getInt("roles.protector.cooldown-seconds", 60));
        protectorAlive = c.getBoolean("roles.protector.while-alive", true);
        protectorAnnounce = c.getBoolean("roles.protector.announce", true);
        traitorUntil = Math.max(0, c.getInt("roles.traitor.until-minute", 25)) * 60;
        traitorMinCrew = Math.max(2, c.getInt("roles.traitor.min-crew", 4));
        traitorGrace = Math.max(0, c.getInt("roles.traitor.grace-seconds", 30));
        traitorAnnounce = c.getBoolean("roles.traitor.announce", true);
        seeds.clear();
        List<?> listed = c.getList("world.seeds");
        if (listed != null) {
            for (Object seed : listed) {
                String text = String.valueOf(seed).trim();
                if (!text.isEmpty() && !seeds.contains(text)) {
                    seeds.add(text);
                }
            }
        }
        ghostBlockedCommands.clear();
        for (String command : c.getStringList("ghosts.blocked-commands")) {
            ghostBlockedCommands.add(command.toLowerCase(Locale.ROOT));
        }
        hudTitle = c.getString("hud.title", "SPEEDRUN IMPOSTOR");
        locatorHeads = c.getBoolean("hud.locator-heads", true);
        // A config from before hud.alive-count existed may still say hide-unreported-deaths: true,
        // which was what "meeting" is now. Only a value the server's own file gives counts here.
        String count = c.contains("hud.alive-count", true) ? String.valueOf(c.get("hud.alive-count"))
                : c.getBoolean("hud.hide-unreported-deaths", false) ? "meeting" : "found";
        count = count.trim().toLowerCase(Locale.ROOT);
        aliveCount = count.equals("meeting") || count.equals("instant") ? count : "found";
        String style = c.getString("hud.style", "strip").toLowerCase(Locale.ROOT);
        hudStrip = !style.equals("sidebar");
        hudRole = c.getBoolean("hud.show-role", true);
        String news = c.getString("hud.advancements", "progress").trim().toLowerCase(Locale.ROOT);
        advancements = news.equals("vanilla") || news.equals("all") || news.equals("off") ? news : "progress";
        tips = c.getBoolean("hud.tips", true);
        tabletLabelled = !c.getString("tablet.layout", "labelled").trim().equalsIgnoreCase("classic");
        hudSidebar = style.equals("sidebar") || style.equals("both");
        String where = c.getString("hud.notices", "screen").trim().toLowerCase(Locale.ROOT);
        notices = where.equals("chat") || where.equals("both") ? where : "screen";
        noticeSeconds = Math.max(3, Math.min(60, c.getInt("hud.notice-seconds", 10)));

        tabletEnabled = c.getBoolean("tablet.enabled", true);
        tabletSlot = Math.max(1, Math.min(9, c.getInt("tablet.hotbar-slot", 9))) - 1;
        tabletName = c.getString("tablet.name", "Crew Tablet");
        compassEnabled = c.getBoolean("structure-compass.enabled", false);
        compassSlot = Math.max(1, Math.min(9, c.getInt("structure-compass.hotbar-slot", 8))) - 1;
        compassName = c.getString("structure-compass.name", "Structure Compass");
        compassDistance = c.getBoolean("structure-compass.show-distance", true);
        compassMenu = c.getBoolean("structure-compass.menu", true);
        compassStrongholdAfterBlind = c.getBoolean("structure-compass.stronghold-after-blind", true);

        packEnabled = c.getBoolean("resource-pack.enabled", true);
        packRequired = c.getBoolean("resource-pack.required", false);
        packPort = Math.max(1, Math.min(65535, c.getInt("resource-pack.port", 8765)));
        packHost = c.getString("resource-pack.host", "").trim();
        packUrl = c.getString("resource-pack.url", "").trim();
        packPrompt = c.getString("resource-pack.prompt",
                "<white>This server uses a small resource pack for its on-screen HUD and sound effects.");
        packSounds = c.getBoolean("resource-pack.sounds", true);
    }

    public Ability ability(SabotageType type) {
        return abilities.get(type);
    }

    private Pose parsePose(String name) {
        try {
            Pose pose = Pose.valueOf(String.valueOf(name).toUpperCase(Locale.ROOT));
            if (org.bukkit.entity.Mannequin.validPoses().contains(pose)) {
                return pose;
            }
        } catch (IllegalArgumentException ignored) {
            // fall through to the warning below
        }
        plugin.getLogger().warning("kill.body-pose '" + name + "' is not a valid mannequin pose; using SLEEPING.");
        return Pose.SLEEPING;
    }

    /** "8=2, 14=3": from 8 players on 2, from 14 on 3. Anything that is not a pair of whole numbers is left out. */
    public static java.util.TreeMap<Integer, Integer> steps(String text) {
        java.util.TreeMap<Integer, Integer> steps = new java.util.TreeMap<>();
        for (String part : (text == null ? "" : text).split("[,;]")) {
            String[] pair = part.trim().split("\\s*[=:]\\s*");
            if (pair.length == 2) {
                try {
                    steps.put(Math.max(1, Integer.parseInt(pair[0].trim())), Math.max(1, Integer.parseInt(pair[1].trim())));
                } catch (NumberFormatException ignored) {
                    // Not a number: this step is not there.
                }
            }
        }
        return steps;
    }

    /** How many impostors a match of this many players has: impostor-count, or what the steps say once there are enough players for one. */
    public int impostorsFor(int players) {
        int count = impostorCount;
        for (java.util.Map.Entry<Integer, Integer> step : impostorSteps.entrySet()) {
            if (players >= step.getKey()) {
                count = step.getValue();
            }
        }
        return count;
    }

    private Location readLocation(ConfigurationSection section) {
        if (section == null || !section.contains("world")) {
            return null;
        }
        World world = Bukkit.getWorld(section.getString("world", ""));
        if (world == null) {
            plugin.getLogger().warning("Configured location uses unknown world '" + section.getString("world") + "'.");
            return null;
        }
        return new Location(world, section.getDouble("x"), section.getDouble("y"), section.getDouble("z"),
                (float) section.getDouble("yaw"), (float) section.getDouble("pitch"));
    }

    /** Stores (or clears, when location is null) one of the meeting locations and reloads. */
    public void saveLocation(String key, Location location) {
        String path = "meeting." + key + "-location";
        // What is on disk first, so that a change made in the settings menu is not written over.
        plugin.reloadConfig();
        FileConfiguration c = plugin.getConfig();
        c.set(path, null);
        if (location == null) {
            c.createSection(path);
        } else {
            c.set(path + ".world", location.getWorld().getName());
            c.set(path + ".x", round(location.getX()));
            c.set(path + ".y", round(location.getY()));
            c.set(path + ".z", round(location.getZ()));
            c.set(path + ".yaw", round(location.getYaw()));
            c.set(path + ".pitch", round(location.getPitch()));
        }
        plugin.saveConfig();
        load();
    }

    /** Replaces the seed list in config.yml and reloads. */
    public void saveSeeds(List<String> updated) {
        List<Object> out = new ArrayList<>();
        for (String seed : updated) {
            // Whole numbers are written as numbers so the file reads naturally.
            try {
                out.add(Long.parseLong(seed));
            } catch (NumberFormatException e) {
                out.add(seed);
            }
        }
        plugin.reloadConfig();
        plugin.getConfig().set("world.seeds", out);
        plugin.saveConfig();
        load();
    }

    private static double round(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
