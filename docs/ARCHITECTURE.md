# How the code is organised

A guide for anyone changing the plugin. It explains where things live, how a match moves
through its states, and the handful of ideas that the rest of the code leans on. The
[README](../README.md) describes what the plugin does for players and server owners.

## Layout of the repository

| Path | What it is |
|---|---|
| `src/main/java/com/eldor/speedrunimpostor` | The plugin |
| `src/main/resources/config.yml` | Default settings, with a comment on every one |
| `src/main/resources/tasks.yml` | The personal tasks, their rewards, the player stats and the clue milestones |
| `src/main/resources/plugin.yml` | Commands and permissions |
| `src/main/resources/pack` | Textures that go into the resource pack |
| `tools/make_hud_textures.py` | Draws those textures from pixel grids |
| `tools/seedfinder` | A separate plugin that searches for good seeds (its own Maven project) |
| `find-seeds.bat`, `found-seeds.txt` | Runs the seed finder; its results |
| `start-server.bat` | Builds the plugin and starts a local test server in `test-server/` |
| `docs` | These guides and the preview images |

`test-server/`, `tools/seedfinder/server/` and every `target/` folder are generated and are
not in the repository.

## Build

```
mvn clean package            -> target/speedrunimpostor-<version>.jar   (the version is in pom.xml)
cd tools/seedfinder && mvn clean package    (only if you change the seed finder)
```

Java 25 and Maven are needed. The only dependency is `paper-api`, which the server provides,
so the jar contains nothing but this project's classes and resources.

## The packages

```
speedrunimpostor
  SpeedrunImpostorPlugin   creates every manager, registers listeners and commands
  Settings                 reads config.yml into plain fields
  CrashGuard               notes that a match is running, so a crash can be cleaned up
  Defaults                 /impostor defaults: config.yml or tasks.yml as shipped, the server's own setup kept
  commands/                /impostor (AdminCommand) and the player commands
  listeners/GameListener   the Bukkit events that are not owned by one manager
  game/                    the rules: one manager per part of the game
  world/MatchWorlds        a fresh overworld, Nether and End for every match
  world/CustomGen          the datapack in the jar, which worlds its structures are built in, the seed types
  world/GameRoom           the part of the lobby that says who plays: its button, copies of the players, presets
  hud/LocatorFaces         the players' faces on the locator bar: a pack made from their skins, and who shows which
  world/PortalSites        where a portal out of the Nether is built: stronghold, else surface
  hooks/                   the only classes that name WorldEdit or WorldGuard, used when those are there
  gui/                     the tablet item and the chest menus
  hud/                     the on-screen strip, the resource pack, the sound effects
  util/                    text formatting, safe teleport spots, loot table lines, Unhurt (a
                           moment kept from harm that a disconnect cannot leave behind)
```

There is one instance of each manager, created in `SpeedrunImpostorPlugin.onEnable` and
reached through the plugin (`plugin.game()`, `plugin.meetings()` and so on). Managers call
each other directly; there is no event bus between them.

### `game/`

| Class | Responsibility |
|---|---|
| `GameManager` | The match itself: who is in it, roles, the clock, win conditions, start, end, reset, players joining and leaving |
| `ImpostorPicker` | Chooses the impostors and remembers who has had the role, so it goes round. Plain Java, no Bukkit |
| `PlayerData`, `Role`, `GameState` | One participant's state; the two roles; the four match states |
| `SabotageGames` | The sabotages that are small games: Halloween, Hot Potato, Sniper, Need for Speed and Tag. `SabotageManager` starts and ends them; a death here is an ordinary one |
| `KillManager` | The impostor's kill and the Sheriff's shot: target choice, range, line of sight, cooldown |
| `Poisons` | The Poisoner's kills that have not taken yet (owned by `RoleManager`): the heartbeat of the last seconds, the fall where the victim is, and at a meeting the fall in the seat (`meetingStarted`, a moment after everyone is seated) with the body cleared when it ends |
| `RoleManager` | The special roles (`SpecialRole`): who is dealt which, what an admin asked for, the Janitor's clean, the Sniper's crossbow, the Wraith's walk, the Tracker's arrow, the Protector's protection (`blocked`, asked before every kill), the Traitor's turn, and the tablet's ability button (`button`, `quickUse`) |
| `BodyManager` | The mannequin left by a kill, its outline for nearby players, noticing when a crewmate finds it, and reporting it |
| `GhostManager` | Eliminated players: spectator mode, the ghost flag, restoring them afterwards |
| `MeetingManager` | Meetings from start to finish: the room, seating, the three phases, votes, ejection, returning everyone |
| `Ejection` | The flight of a player voted out (owned by `MeetingManager`): the cannon shot out of the room, the Jester's firework; the verdict runs when it is over or cut short |
| `WinScene` | After a crew or impostor win: everyone in the meeting room, winners in the middle, fireworks or lightning, then everyone back; the room is kept up until then (`MeetingManager.shutdown(..., keepRoom)`, `releaseRoom`) |
| `TaskManager` | Personal tasks (dealing, rotation, swapping, rewards), shared crew objectives, the crew meter with its clues and items |
| `MatchStats` | Every player's numbers for the match (items collected, mobs killed, chests, trades, distance) and the clues about them: something true of an impostor that at least `stats.suspects-left` living players fit, with the fit of all clues so far kept per impostor so that they never add up to a name. Owned by `TaskManager`; `gui/StatsMenu` shows the table |
| `SeedVote` | The vote for a new seed: `/seedvote` calls it or votes, a timer of its own counts the minute, and when more than half of the living agree it calls `GameManager.reseed`, which ends the match without the summary and starts the next with the impostors and special roles of the old one (`keptImpostors`, `RoleManager.keep`). |
| `SiteSchematics` | The owner's builds for the four kinds of site, in `plugins/SpeedrunImpostor/sites/<kind>`: reads each file once (`hooks/WorldEditHook`, which also says which layer the player stood on), checks it has what the kind needs, and hands `Sites` a `Plan` picked at random. `Sites.paste` finds level ground for it, pastes it, finds the barrel or campfire in it, and makes every block of it the site's. |
| `Sites` | The marked places where tasks are done: a depot, a signal fire, a dig site and a bounty den to a set. Each has an unseen armour stand that puts it on the locator bar (`LocatorFaces.site`), in a chunk kept loaded by a plugin ticket. Places a set around the spawn and around any living player who is out of `sites.reach` of every set, looking at each spot once its chunk has been fetched in the background. Remembers what every block was, protects what it built, lights and puts out the fire, reburies the cache, and hands clicks on a site to `TaskManager` |
| `Parkour` | The Parkour House, a site of `Sites` that is a building (`Sites.addHouse`). Picks a schematic from `plugins/SpeedrunImpostor/parkour` (`hooks/WorldEditHook` reads and pastes it) or builds its own tower (`Tower`, whose course is checked for headroom before it is used), finds level ground for it, and looks after its own blocks. A task of its own every two ticks finds who stands on a start or finish plate (`Visit`); `command` starts the wait of a player with a `PARKOUR` task (`Warmup`, ended by a step or a hit), `go` takes them there and leaves a figure where they stood (`stand`, a mannequin in a chunk kept loaded), and `back` returns them. `hooks/WorldGuardHook` lays a region over the house and tidies WorldGuard's folders of old match worlds. |
| `Bounties` | The mobs of `BOUNTY` tasks and of open bounties: brought out at the den while a player who is after one is within 40 blocks, put back when they stray, brought back when they die uncounted, removed when nobody is after them. Calls out an open bounty on a clock |
| `SplitLocks` | Optional: cancels the lighting of Nether portals and the placing of eyes in the End portal until the crew meter has reached `tasks.locks.*`. A lock that has opened stays open |
| `GhostTasks` | What an eliminated crewmate can still do: tasks done by being somewhere (WATCH, TOUCH, FIND_STRUCTURE), each worth part of a task on the crew meter. Owned by `TaskManager` |
| `SabotageManager` | The sabotages: unlock times, the shared cooldown, effects, the menu (only enabled ones, up to 18 cards) |
| `SiteErrands` | The tasks at two sites (CALIBRATE, CARRY, ESCORT) one second at a time, the data disk (locked like the tablet), the escorted mobs (tagged `sri_escort`, swept when their task is gone) and the firework of a visual task, which only a crewmate's completion sends up |
| `Crises` | Build Up and Reactor Meltdown (once a match each; whoever fails is eliminated with `Cause.SABOTAGED`; they block the emergency button) and the clean-ups (junk and two mobs at a site from `Sites.busiestSet`; portals locked and Slowness until cleared; outlive meetings, cleared at match end) |
| `DisguiseManager` | Making a player look like another: the Morphling's Morph and the Identity Scramble sabotage |
| `CheckpointManager` | Where a death respawns (the objectives, the blind, the End portal), the respawn wait, the tablet's teleport button |
| `BarterManager` | Replaces piglin trades with the table from `config.yml` |
| `Tips` | The tips for new players: a line under the strip the first time something comes up, each once per player (kept on the player as `tips_seen`). `GameManager.tick` asks it once a second; the tablet and a report tell it that a tip is no longer needed |

### `gui/`

`Tablet` is the item every living player carries; it decides which menu a right-click opens.
`StructureCompass` is the optional second item, with a `ClickMenu` of its own to pick the kind
of structure from (drawn by `MenuLayouts.compass` for players with the pack): a compass given a lodestone position, which is
what lets its needle point at a structure in any dimension. The tablet's rules against dropping
and storing cover both items.
`IntelBook` is the tablet's log of what the crew has learned, opened as a book.
`world/LobbyRules` holds what is true of the lobby only: peaceful difficulty (and with it the
difficulty match worlds are made on, which `MatchWorlds.create` asks it for), no fighting, a
gravity modifier that is on a player only while they are "in the lobby", and the rescue from
the void. A lobby map's datapack that sets the base of every player's gravity each tick has
its turn after the scheduler, so setting the base back never holds: outside the lobby the
player gets a second modifier that makes up the difference (`weigh`), and the base is set
back only once per change of world, to tell a value left behind from one still being set
(`arrive`). `world/LobbyDatapacks` switches the lobby map's datapacks off before a match world
is made and on again when none is left: `GameManager.start` goes on from its callback, which
waits for the server's `ServerResourcesReloadedEvent`, and the names of what is off are kept
on the lobby world so that a restart puts them right. `world/LobbyCourses` times parkour runs between pressure plates an admin has named
with `/impostor course`; it watches where the lobby's players stand every tick rather than
listening for plates being pressed, which the game only reports for the first player on a
plate. Checkpoints are spots, not plates: a run keeps the set it has come within a block of, the
end plate gives a time only when that set is complete, and the item a runner is given (marked, and
locked like the tablet) or `/checkpoint` takes them back to the last one. A player also keeps a home (the course of the
last start plate stepped on and a starting point behind it) that outlives the run, so the item can
start them over. A COMMAND teleport (the lobby datapack's fall catch) of a runner with a fall
distance, from below the course's lowest plate or checkpoint, is redirected to the checkpoint; the
void rescue asks the same question first. Courses, their checkpoints,
an optional shown name and best times live in `courses.yml`. `HatStation` is the lobby's too: it keeps a hat on the head of everyone in the lobby world who is
not in a match, and opens a `ClickMenu` of the hats in `hats.list` when the station's blocks
are right-clicked. It has nothing to do with a match beyond taking the hats off for one.
`world/GameRoom` is the lobby's game room (`lobby.game-room`): a WorldGuard region or a box,
and whoever stands in it is who `GameManager.candidates` takes. Once a second it counts the
players in it, runs the countdown its button started, writes the floating text and the line
over their hotbars, and during a meeting hides the players of the lobby from the living. As a
match takes its players (`matchStarting`, called from `launch` before anyone is moved) it
leaves a copy of each in the room, a mannequin from `BodyManager.spawnDecoy`: on a seat when
there is one free, which is the copy riding an item display nobody sees, else where the
player stood. A click on a copy makes a player of the lobby an observer of the match
(`watch`), and `/lobby` undoes that (`leave`). The presets are here too: `applyPreset`, called
from `GameManager.start`, hands the chosen preset's settings to
`SpeedrunImpostorPlugin.overlay` and reloads, and the tick takes them off when no match is on
or being made. `PresetMenu` is the lectern's screen, a `ClickMenu` drawn by
`MenuLayouts.modes` for players with the pack.
`TaskMenu`, `ConfirmMenu` and the vote menu inside `MeetingManager` are ordinary chest
inventories that implement `ClickMenu`, so `GameListener` can hand clicks to them. A menu
that needs to tell a left-click from a right-click or the drop key overrides the
three-argument `actionAt`, which `GameListener` calls with the click type.
`SettingsMenu` is `/impostor settings`: a tree of pages built in `catalog()`, each setting a
path in `config.yml` or `tasks.yml` with its kind and its steps (the pages for each sabotage
and each role are generated from the keys of their section in the shipped config). What a
setting is for comes from the comment beside it in the shipped file unless the catalogue has
a note. A click writes the file at once through `util/YamlLines`, which changes the one line
as text (or adds the key under its section) and reads the result back before it is saved,
so comments and layout survive; `Bukkit`'s own save would lay the whole file out anew. The
plugin is reloaded 2 seconds after the last click, or, during a match, from
`GameManager.end`; `GameManager.start` applies a reload still waiting first. The other
places that write `config.yml` (`/impostor roles`, the meeting locations, the seeds and the
piglin table) read the file again before they save, so they cannot write over a change
from the menu that is waiting for the end of a match.
`MenuLayouts` holds nothing but positions, and is used twice: by `MenuCanvas` to paint the
artwork, and by the menu classes to place the clickable items on top of it. Keeping the
numbers in one place is what keeps picture and click area lined up.

### `hud/`

| Class | Responsibility |
|---|---|
| `HudManager` | Builds the strip (a boss bar title) and the optional sidebar for each player, and shows the short notices under the strip |
| `HudFont` | The fonts in the pack: which character is which icon, and how wide each one is |
| `HudPack` | Assembles the resource pack at startup, serves it over HTTP, tracks who has it loaded |
| `Sfx` | The moments that make a sound, each with its vanilla fallback |

## A match from start to end

`GameManager` holds a `GameState`:

```
IDLE --/impostor start--> STARTING --countdown--> RUNNING <--> MEETING
  ^                                                  |
  +----------- end(result) / stop / reset -----------+
```

1. **Start.** `start` lays the game room's preset over the settings and finds who plays
   (`candidates`: everyone who is not in spectator mode, or with the game room whoever stands
   in it). `launch` checks the player count, asks `MatchWorlds` for a new world (when
   `world.fresh-each-match` is on), gathers the players there and starts the countdown.
2. **Roles.** When the countdown ends, impostors are picked (or taken from
   `/impostor assign`), tasks are dealt, tablets are handed out and the state becomes
   `RUNNING`.
3. **The clock.** `GameManager.tick` runs once a second. It advances the match time, lets
   the sabotage and task managers do their timed work, refreshes the HUD and checks whether
   the time has run out. Nearly everything timed in the game counts in these match seconds,
   not in wall-clock time, so pausing the clock for a meeting pauses cooldowns with it.
4. **Meetings.** A report or an emergency call moves the state to `MEETING`.
   `MeetingManager` remembers where everyone stood, seats them, runs discussion (which the
   players can cut short with `/ready`), voting and results, ejects whoever the vote names, then puts everyone back and returns the state to
   `RUNNING`.
5. **Eliminations.** A kill or an ejection goes through `GameManager.eliminate`, which hands
   the player to `GhostManager` and calls `checkWin`.
6. **End.** `end(result, reason)` announces the result, reveals roles, and tells every
   manager to clean up. Players stay in the match world until `/impostor reset` or the next
   start, which sends them to the lobby and deletes the world. With the game room that reset
   comes by itself (`planReturn`), `lobby.game-room.return-seconds` after the result.

## Ideas the code relies on

**A match has an audience, and it is not always the whole server.** With the game room on,
some players play and the rest stay in the lobby. `GameManager.concerns(player)` says whose
business the match is: whoever plays in it, died in it or watches it, and anyone standing in
a match world. `audience()` is everyone online it concerns. What a match tells or shows goes
to the audience (`broadcast`, `broadcastTitle`, the sounds, the HUD, the boss bars), never to
`Bukkit.getOnlinePlayers()`; chat is cut along the same line in `GameListener.onChat`.
Without the game room `concerns` is true for everyone, which is how it always was.

**A preset never touches the file.** `SpeedrunImpostorPlugin.overlay` sets a preset's
values on the config in memory and remembers what the file said. `reloadConfig` lays them on
again after every read, and `saveConfig` takes them off for the moment of the save, so
anything that writes `config.yml` during a match (a seed, a location) writes the owner's
values and the match still plays by the preset.

**Another plugin does not get to refuse what this one spawns.** WorldGuard with
`mob-spawning deny` cancels the spawn of every living entity, a mannequin included.
`GameListener.onOwnSpawn` runs last and lets through anything carrying the plugin's mark.

**The plugin marks everything it creates.** Entities it spawns (bodies, labels, meeting
seats) carry the match id in their persistent data, players carry flags for "is a ghost",
"was moved to a meeting from here" and "is waiting to respawn", and the tablet item carries
its own tag. That is how the plugin recognises its own things after a restart and never
touches anything else.

**A crash must not leave a mess.** While a match runs, `CrashGuard` keeps
`active-match.yml` with the blocks the match changed. On the next start `onEnable` restores
those blocks, removes marked entities, restores ghosts to survival and deletes leftover
match worlds. A match is never resumed.

**Settings always have a default in code.** `Settings` reads every key with a fallback, and
Bukkit also uses the jar's `config.yml` for keys the server's file lacks. A server that
keeps an old `config.yml` therefore gets new features with default values, and any value it
does have wins. When you add a setting, add it in three places: `config.yml` with a comment,
`Settings`, and the README. Anything a player or server owner would notice also gets a line
in `CHANGELOG.md`.

**`tasks.yml` follows the plugin until the owner edits it.** A list in a server's file
replaces the default list as a whole, so a task list in `config.yml` would never gain the
tasks a later version adds. `SpeedrunImpostorPlugin.dataFile` therefore keeps a checksum of
the copy it wrote (`shipped-files.yml`): a file that still matches it is replaced by the new
version's, a file the owner has changed is left alone, and keys it lacks fall back to the
jar's copy. A file changed only in the settings menu counts as unchanged: the menu notes the
checksum of the file it wrote and the values it set (`tasks_yml-menu`, `tasks_yml-edits`),
and the new version's file gets those values again.

**A personal task is only dealt when it can be done.** `TaskManager.choose` filters the pool
by the player's dimension, by the crew objective a task waits for, by whether its mob or
structure is close (`nearby`), and drops anything the player holds, has had this match, or
would finish on the spot. What is left is picked by the weight of its difficulty.

**Players without the resource pack must lose nothing.** Every screen has two forms. With
the pack, the strip and the menus are drawn with custom font glyphs; without it the same
information is plain text and the menus are ordinary chests with the same items.
`HudPack.has(player)` is the switch, and it is true only after the player's game reports the
pack as loaded.

**The pack is built, not stored.** `HudPack.build` assembles the zip in memory at startup
from the textures in the jar plus any sound files in the server's `sounds` folder, in a
fixed order with fixed timestamps, so the same inputs give the same file and the same
checksum. Players only download it again when it really changed.

**How the drawn menus work.** A chest menu's title is drawn before its items. `MenuCanvas`
writes a title made of pack glyphs: negative-width "space" characters move the cursor back,
so a full background picture, plates and text can be layered at exact pixel positions over
the chest. Invisible items in the slots carry the tooltips and take the clicks.

**Sounds follow the player.** `Sfx.play` sends a custom sound attached to the player
instead of to a position, so a sound that starts as someone is teleported to a meeting is
not left behind. The plugin ships no audio; a custom sound exists only if the server owner
supplied the file, and otherwise the vanilla fallback plays.

**Disguises swap the profile and always keep the real one.** `DisguiseManager` gives a
player another player's name and skin with `Player.setPlayerProfile`, which makes every
client draw them again. The real profile is held until it is put back: when the disguise
runs out, at the start of every meeting, when the player is eliminated, when they quit (in
the quit event, before the server removes them from its lists, which go by the name they
carry), and at match end. Everything the plugin says or records uses `PlayerData.name` or
`DisguiseManager.realName`, never `Player.getName()`, which returns the borrowed name while
a disguise is on.

**What players may know is kept apart from what is true.** `PlayerData.alive` is the truth;
`PlayerData.deathPublic` is whether the others may know yet. A kill only becomes public when a
living crewmate comes near the body or a meeting starts (`hud.alive-count`). Everything a
living player can see, the HUD count and `/impostor status` included, goes by
`GameManager.publicDeadCount()`.

**Intel goes to the screen and into a log, not into chat.** What the whole crew is told
(clues, pointers to a structure) goes through `TaskManager.tellCrew`, which
keeps it in a list for the match and hands it to `HudManager.notice`. A notice is a second
boss bar under the strip, blue like the strip because that is the bar the pack makes
invisible. `IntelBook` shows the list as a book. `hud.notices` can send the same lines to
chat instead.

**Who hears whom follows from who sees whom.** Proximity voice mods play a voice to the
players whose game has the speaker's entity. The game never sends a spectator to a
non-spectator, which is why the living do not hear ghosts. A player waiting to respawn is a
spectator too, so `CheckpointManager` hides waiting players and non-living players from each
other with `hidePlayer` for the length of the wait.

**Teleports go through `SafeLocations`.** Returning from a meeting, respawning at a
checkpoint and Chaos all ask it for a spot with solid ground, room to stand and nothing
harmful underfoot, and fall back to a nearby spot when the exact one is no longer safe.

**Main thread only.** Game state is changed on the server thread. The pack's web server and
some resource pack status events run on other threads; they touch only the pack's own
thread-safe fields and schedule anything else back onto the server thread.

## Adding things

- **A task:** add a line to `pool` in `tasks.yml`. The types are listed in that file and in
  the README; a new type needs a constant in `TaskManager.TaskType`, an event handler that
  calls `progress`, and an icon in `TaskDef.icon`.
- **A sabotage:** add a constant to `SabotageManager.SabotageType` (with a short name for
  its card in the menu), its effect in `apply`, what has to be put back in `finish`, and its
  block under `sabotage.abilities` in `config.yml`. The drawn menu holds 18 cards and shows
  only the enabled sabotages; above 15 its status line moves into the heading. One that lasts
  past meetings or eliminates goes in `Crises`.
- **A sound moment:** add a constant to `Sfx` with its file name, description and vanilla
  fallback, and call `Sfx.X.play(plugin, player)` where it happens. The sounds folder note
  and the pack pick the new name up by themselves.
- **A menu icon:** add the image to `src/main/resources/pack/items`, its name to
  `Icons.MODELS`, and use it through `Icons`.

## Testing

There are no unit tests in the repository. Changes have been checked by running a real
server with scripted protocol clients that play through matches (kept outside the
repository; give that server WorldEdit and WorldGuard, and a region with `mob-spawning deny`,
or a lobby like a real one hides its own kind of bug), and by hand on the local
test server (`start-server.bat`, then `/impostor start force` to play alone; see "Testing
alone" in the README).
