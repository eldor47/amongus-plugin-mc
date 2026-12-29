# Changelog

What changed in the plugin, newest first. Each entry is one day of work. Settings named here
are explained in the [README](README.md) and in the comments of
[`config.yml`](src/main/resources/config.yml).

## 2026-12-29: version 1.9.4

Version 1.9.3.2 is tagged and its jar kept; this one is `speedrunimpostor-1.9.4.jar`. Remove
the older jar from `plugins` when you upload it. The bundled datapack changed: after the first
start with this jar, restart once more so the server loads it. New settings, all off or
harmless by default.

This is the first outside contribution, by jjeastside (pull request #4).

### Added
- **Inverted Realms, an optional game mode.** The starting world gets Nether blocks, biomes,
  mobs, bastions and fortresses. Through the portal is an Overworld underground with ores,
  water, animals, cave villages and the strongholds. The End stays normal.
  - **Turning it on:** `/impostor inverted on|off|status`, or **/impostor settings → World →
    Inverted World Mode**. It needs `world.fresh-each-match: true` and applies to the next
    match. It runs on Minecraft 26.3 only; on any other version it says so and stays off.
  - **Generation:** the plugin's own custom generation is skipped in these matches. The saved
    settings are left alone.
  - **Seeds:** the plugin looks for a safe start near trees, and tries another seed up to
    three times when one lacks the structures the mode needs.
  - **Gameplay:** tasks, the compass and the blind checkpoint follow the swapped route. The
    world border widens to cover the needed structures.
  - **New settings:** `world.inverted-world-mode` (default `false`) and
    `world.inverted-cavern-fauna`. The mode's own rewards are in `tasks.yml` under
    `inverted-rewards`; a `tasks.yml` without them uses the built-in ones.
  - See [Inverted Realms](README.md#inverted-realms-optional) and
    [`docs/INVERTED_REALMS.md`](docs/INVERTED_REALMS.md).
- **`/eyecopy`** in the mode's stronghold world copies an eye-of-ender reading for Ninjabrain
  Bot.

### Fixed
- **The compass and the tablet could eat offhand food.** A right-click with either in the main
  hand no longer also uses what is in the offhand.

### Changed
- If the area around a new match world's spawn fails to load, the match now does not start,
  instead of going on.

### Website
These changes need no new jar.
- **The wiki did not build after the merge.** A link in the README was split across two lines,
  so the generator did not rewrite it, and the site build stopped on the dead link. Links to
  other files of the repository, such as `config.yml`, now lead to the file's page on GitHub
  instead of being dropped.
- **Security alerts fixed.** The site's build tools are updated to Vite 6.4.6 and esbuild
  0.25: the ten Dependabot alerts were all in Vite's and esbuild's local development server,
  which the published site never runs. `npm audit` finds nothing.

### Tested
- Tested by the contributor on Paper 26.3, with normal and inverted matches on several seeds.
  That includes a rejected seed that was retried, and a fresh server with both generation
  options off.
- Reviewed here and built; the review checked that a match world in use is never deleted.
  Not yet played here with several players.

## 2026-12-19: open source, no new version

The plugin is the same as 1.9.3.2; nothing to upload.

### Changed
- **The code is public, under the GPL-3.0.** The source is on
  [GitHub](https://github.com/eldor47/amongus-plugin-mc), with the license in `LICENSE`. Bug
  reports and ideas go in its issues, which have a form for each.
- **Every push and pull request is built** by GitHub Actions, and the jar is kept with the run.

## 2026-12-12: version 1.9.3.2

Version 1.9.3.1 is tagged and its jar kept; this one is `speedrunimpostor-1.9.3.2.jar`. Remove
the older jar from `plugins` when you upload it. One restart, no new settings.

### Fixed
- **No checkpoints with tasks switched off.** The checkpoint moves when a crew objective is
  done (the Nether, the fortress, the bastion, the stronghold, and the blind after those), and
  with `tasks.enabled: false` the objectives were not looked at at all, so only the End portal
  ever set one. They are now watched for quietly when tasks are off: the checkpoint moves as
  before, with its "Checkpoint:" line, but there is no objective line in chat, no reward and no
  intel.

### Tested
- Built and checked by reading the change only; the test bots are not set up again yet.

## 2026-12-12: version 1.9.3.1

Version 1.9.3 is tagged and its jar kept; this one is `speedrunimpostor-1.9.3.1.jar`. Remove the
older jar from `plugins` when you upload it. One restart, no new settings.

### Fixed
- **Role text ran off the screen.** The second card at the start (the special role's name and
  what to do with it) had lines too wide for the subtitle at the usual GUI scale on a 1080p
  screen; the Seer's was nearly twice too long. Every role's line is shorter now, and so are
  the Sniper's "Crossbow loaded" line, the Janitor's clean-up line, the Traitor's card and the
  side card's line under IMPOSTOR or CREWMATE for a player with a special role. The full
  description is still in chat.
- **A player could be sent to spawn after a meeting.** When the spot a player came from did
  not count as safe to stand on and there was nowhere safe within 8 blocks, they went to the
  Overworld spawn, from the Nether and the End too. The search now looks 16 blocks around and
  24 up and down, then for the ground in that column. Only then is the fallback used, and in
  the Nether or the End it is that dimension's spawn. The console logs a line each time it
  happens ("Meeting return: no safe place near ...").

### Not yet found
- A player put back after a meeting near where someone had died, not where they had been.
  Nothing in the code was found that does it. The new console line, and the "Could not move"
  warning a refused teleport already writes, are the places to look in the host's log.

## 2026-12-10: version 1.9.3

Version 1.9.2.2 is tagged and its jar kept; this one is `speedrunimpostor-1.9.3.jar`. Remove the
older jar from `plugins` when you upload it. One restart. The new setting has its default also
for a host `config.yml` that does not have it.

### Added
- **The Seer feels deaths.** Always on, on top of the one look a match: when someone is killed
  within 40 blocks of the Seer, the Seer alone is told which way it was ("You felt a death to
  the north-west"), with a chime. Never who, and not at a meeting.
  `roles.seer.sense-range` (40; 0 = off).

### Changed
- **Any site of the right kind will do for a task.** A task used to belong to one site, and
  with a few sets of sites around, the players had to check the coordinates to find the right
  Signal Fire. Now a fire task is done at any Signal Fire, a delivery at any Depot, a dig at
  any Dig Site, and a bounty's mob waits at the nearest Bounty Den. The tablet shows the
  nearest site of the kind and says that any will do. A carry, an escort or a calibration
  that is under way keeps the sites it started with.
- **An impostor asks before reporting a body.** A right-click on a body, which can land
  through a wall, opens "Report the body? / Cancel" for an impostor. Crewmates report at once
  as before, and nobody can see the question. `/report` is typed on purpose and asks nothing.

### Fixed
- **A player could stay unable to take damage.** The ejection flight and the win scene keep
  players from harm for a moment. A player who left or lost the connection during one of them
  kept it, because the game saves it with the player. It is now undone when they join again,
  and every player can be hurt again when a match starts.

### Tested
- Built and checked by reading the changes only. The test bots could not run this time: the
  scratch copy of the test rig is gone. Worth a look in the next match: a fire task done at a
  fire other than the nearest, an impostor's right-click on a body, and the Seer's message.

## 2026-12-02: version 1.9.2.2

Version 1.9.2.1 is tagged and its jar kept; this one is `speedrunimpostor-1.9.2.2.jar`. Remove
the older jar from `plugins` when you upload it. One restart.

### Fixed
- **A vote that won the match left everyone blind.** The blindness after a meeting
  (`meeting.blindness-after-seconds`) was given before the match checked for a win, so the crew
  or the impostors won by a vote and then watched the win scene blind. It is now given only
  when the match goes on after the meeting.

### Tested
- With bots: after a crew win and after an impostor win by a vote, nobody in the win scene is
  blind; after a vote that does not end the match, the living are blind as before.

## 2026-12-01: version 1.9.2.1

Version 1.9.2 is tagged and its jar kept; this one is `speedrunimpostor-1.9.2.1.jar`. Remove the
older jar from `plugins` when you upload it. One restart.

### Fixed
- **Everyone fell at the win scene.** The scene took the meeting room down as it began (while
  clearing up any scene before it), so the players it brought up landed on nothing and fell.
  The room now stays up until the scene is over.

### Tested
- With bots, after a crew win and after an impostor win: the winners and the other living
  players stand in the meeting room with its floor under them, glowing and unhurt; afterwards
  they are back on the ground and the room is gone. The earlier test did not see the fall,
  because a test bot does not fall: it now checks the floor under them.

## 2026-12-01: version 1.9.2

Version 1.9.1 is tagged and its jar kept; this one is `speedrunimpostor-1.9.2.jar`. Remove the
older jar from `plugins` when you upload it. One restart. Both new settings are on by default,
also for a host `config.yml` that does not have them.

### Added
- **The ejected player is shot out of the room.** When the vote is counted, a blast lifts the
  player voted out out of their seat and fires them over the wall; they fall away below the
  platform, with a trail of smoke left hanging in the frozen air. Everyone watches, and they
  see it from their own eyes. The verdict and the ghost come when they are gone, about three
  and a half seconds later, and the results are shown that much longer. Nothing hurts them on
  the way. `meeting.eject-animation: false` leaves it out.
- **The Jester's firework.** A Jester voted out goes straight up with a fuse trail and bursts
  in purple and green with a witch's laugh; then the Jester wins. The world is unfrozen for
  it, since the match is over.
- **The win scene.** After a crew or an impostor win, everyone is brought up to the meeting
  room for 10 seconds (`match.win-scene-seconds`, 0 = none). The winners still standing glow
  in a row in the middle under a big "CREW WINS" or "IMPOSTORS WIN", the living who lost
  stand in front of them and the ghosts look on from above. Fireworks for the crew; lightning,
  red fireworks and the wither's cry for the impostors. Nobody can be hurt there. Then
  everyone is put back where they were, and the room is taken down; the return to the lobby
  waits for it.

### Tested
- With bots, in newly made match worlds: the player voted out is pushed by the server again
  and again, stays alive and unhurt while they fly, with the world still frozen, and is a
  ghost with the verdict told about four seconds later; the meeting ends and the match goes
  on. A Jester voted out is pushed straight up, the world runs again, and the Jester wins a
  moment later, with no win scene. When the last impostor is voted out and the crew wins, a
  winner stands glowing in the meeting room, unhurt, with a ghost looking on from above;
  afterwards they are back on the ground, no longer glowing, and the room is gone. The
  ejection test passes as before.

## 2026-12-01: version 1.9.1

Version 1.9.0 is tagged and its jar kept; this one is `speedrunimpostor-1.9.1.jar`. Remove the
older jar from `plugins` when you upload it. One restart.

### Changed
- **A Sheriff who shoots a crewmate kills them both.** Before, only the Sheriff died and the
  crewmate was unharmed; now the crewmate falls too, and two bodies are left. A Protector's
  protection on the crewmate saves the crewmate, but not the Sheriff. The match is judged
  once both are down, so it cannot end between the two.

### Tested
- With bots, on a flat world: the Sheriff is told a wrong shot kills them both; a shot at a
  crewmate leaves both out with two bodies and the match going on; a shot at a protected
  crewmate saves the crewmate, who is told someone tried, and the Sheriff is out; a misfire
  on the last crewmate besides the Sheriff ends the match once, with the impostor winning.

## 2026-11-30: version 1.9.0

Presets for the game room, chosen at a lectern, and more impostors in a bigger match. The jar
is `speedrunimpostor-1.9.0.jar`; remove the older one. One restart.

**One thing changes without anything being set:** a match of 8 or more players now has two
impostors, and one of 14 or more has three (`match.impostors-by-players`, new). Set it to `""`
to have `match.impostor-count` whatever the size, as before.

### Added
- **Presets** (`lobby.game-room.presets`). What kind of match the next one is: **Beginner**
  (no special roles, slower kills, fewer sabotages), **Balanced** (the match as `config.yml`
  has it) and **Chaos** (more roles, more impostors, quick kills, sabotage after sabotage). A
  preset is a name, a line about it, an icon and a list of settings of `config.yml` with the
  values they have in that kind of match; change them or write your own.
- **They hold for one match.** The preset's settings are laid over `config.yml` as the match
  starts and taken off when it is over. Nothing is written into the file: whatever is saved
  to it in the meantime, a seed, a location, a change in the settings menu, is saved without
  them.
- **The lectern** (`/impostor gameroom lectern`, looking at a block). A right-click opens a
  screen with a row for each preset and one for the Jester. Anyone in the room chooses, until
  the countdown starts, and the room is told who chose what. The floating text and the line
  over the hotbar say "Next match: Chaos", and the players of the match are told what kind it
  is as it starts. `presets-by-players: false` leaves it to admins, and
  `/impostor gameroom preset <name>` sets it from the console.
- **The Jester's switch** is the last row of that screen: `roles.jester.enabled`, as
  `/impostor roles jester on|off` sets it. In a preset with no special roles it does nothing
  and says so.
- **More impostors in a bigger match** (`match.impostors-by-players`, `"8=2, 14=3"`): from
  this many players on, that many impostors, in as many steps as you like. It holds with or
  without the game room, and a preset can have steps of its own: Chaos has two from 6 players
  and three from 10, Beginner two from 10.

- **The wiki** has a page for each of the three crew roles of 1.7.3 (Mayor, Engineer, Seer)
  and one for the game room, and describes the tablet as it is now.

### Fixed
- **The copies of the players were missing in a lobby that WorldGuard guards against mobs.**
  With `mob-spawning deny` on the lobby's region, or on `__global__`, WorldGuard refused the
  copies of the players as it refuses any mob, and the game room stood empty during a match:
  nobody on the seats, nobody standing. The plugin now lets what it spawns itself through,
  whatever another plugin says about mobs. The same goes for a body, should a meeting room
  that is guarded this way ever hold one. Nothing has to be set: seats and copies need no
  WorldGuard flag.

### Tested
- With bots, five players, the room made with `gameroom pos1` and `pos2`: 25 checks.
  - The lectern is set and names what can be chosen; the floating text and the line over the
    hotbar say "Next match: Balanced".
  - A right-click opens the screen. A player in the room chooses Chaos: the room is told, the
    lobby is not, the choice is written to `lobby.game-room.preset`, and the text says Chaos.
    From outside the room the click is refused. The Jester is switched off and on again, and
    `roles.jester.enabled` in the file follows.
  - A match of Chaos on a server whose `config.yml` has special roles off: the players are
    told "This match is Chaos", special roles are on, all four have a role, and there are
    two impostors (this test's Chaos has two from four players on). `config.yml` is byte for
    byte what it was. A seed is added during the match, which saves the file: the seed is in
    it, the preset's settings are not, and the match still plays by the preset. The lectern
    refuses a change until the match is over.
  - When the match is over, special roles are off again. The console sets Balanced: the next
    match has one impostor and no roles. With Beginner chosen, a click on the Jester's row
    changes nothing.
- The 86 checks of the game room (1.8.1) were run again with the presets in: all pass.
- With bots, on a server where WorldGuard has `mob-spawning deny` on the whole world (a
  summoned pig does not appear): 8 checks. Before the fix a match of three left no copy in
  the lobby at all. With it the three copies are there, each riding its seat, and the seats
  hold Alice, Bob and Carol in the order the seats were made. This fix was the last change:
  the 25 and the 86 checks above were run on the build just before it.
- **Seen in a real client**, after the build, a Minecraft 26.3 client with the HUD pack in
  matches against four bots: the tablet of a crewmate, of a Tracker, of an impostor and of an
  impostor with a role (the last two rows as the layout code places them, every word inside
  its button); the role on the strip, and a new player's tip under it; and the lectern's
  screen with Balanced chosen and the Jester on. These are the pictures on the wiki now. Not
  seen there: the game room's floating text, and the copies of the players on their seats.

## 2026-11-30: version 1.8.2

One fix. The jar is `speedrunimpostor-1.8.2.jar`; remove the older one. One restart.

### Fixed
- **A course's clock and the game room wrote over each other.** A player with a run on a
  lobby course who walked into the game room had two lines fighting over the hotbar: the
  course's clock, written many times a second, and the room's ("3 players inside"), written
  once. In the game room the line is the room's now, and the course says nothing there. The
  clock runs on unseen and is back on the line when the player steps out.

### Tested
- With bots: a course with a start and an end plate, and a game room made with
  `gameroom pos1` and `pos2` (the way without WorldEdit, which had not been run before) on
  the way between them. 8 checks: on the course every line over the hotbar is the clock; in
  the room every line is the room's; out of the room the clock is back and has kept running;
  the run is finished and timed.

## 2026-11-30: version 1.8.1

The lobby sees who is away playing, and can go and watch. The jar is
`speedrunimpostor-1.8.1.jar`; remove the older one. One restart. It needs the game room of
1.8.0 to be on.

### Added
- **Copies of those who play.** While a match is on, a copy of each of its players stays in
  the game room, with their skin, their name and their hat, and "In the match. Click to
  watch" under the name (`lobby.game-room.stand-ins`). They are gone when the match is over.
  The players of the match do not see their own copies.
- **They sit on the lobby's cushions.** `/impostor gameroom seat`, standing on a cushion,
  makes it a seat; once for each. The copies take the seats in that order, facing as you
  faced, and with more players than seats the rest stand where they stood when the match took
  them. `lobby.game-room.seat-offset` raises or lowers the seated ones, and
  `/impostor gameroom clear seats` takes the seats away.
- **A click on a copy takes you to watch** (`lobby.game-room.spectate`). A player of the
  lobby who hits or right-clicks one is a spectator of the match from then on, beside the
  player they clicked: with the match's HUD and chat, heard by the ghosts and not by the
  living, and with `/spectate` to jump from player to player. The floating text says "Click
  a player to watch".
- **`/lobby`** brings a watcher back to where they stood in the lobby, in the game mode they
  had. The end of the match does the same.
- Both switches are in `/impostor settings`, on the lobby page.

### Changed
- **The start button and the copies get along with WorldGuard.** In a guarded lobby a click by
  somebody who is not a member of the region was answered with WorldGuard's "Hey! Sorry, but
  you can't use that here." as well as with what the click does. The plugin now takes the
  click before WorldGuard sees it. A real button used as the start button no longer moves, for
  the same reason; it clicks, so the press is heard.

### Tested
- With bots, on a server with WorldEdit 7.4.6 and WorldGuard 7.0.21, the room a WorldGuard
  region: the 66 checks of 1.8.0 and 20 more, 86 in all.
  - Two seats made with `gameroom seat`. A match of four: four copies in the room, two of them
    on the seats and riding what they sit on (the copy's feet are 0.6 under the seat, as a
    player's are in a minecart), two standing where those players stood.
  - The floating text says "Click a player to watch". A hit on a copy by a player of the
    lobby: a spectator in the match world, at that player's place, with the match's HUD, and
    not heard by the living. `/lobby`: back where he stood, in survival, without the HUD; in
    the lobby it says there is nothing to leave, and to a player of the match that they stay.
  - A right-click does the same, from creative, with no word from WorldGuard, and `/lobby`
    then gives creative back.
  - At a meeting in the room the living do not see the copies, standing or seated, and the
    lobby does. After the vote for a new seed the copies are there again; after the match
    they and their seats are gone.
- **Not seen in a real client.** That a copy on a seat looks seated, and sits on the cushion
  and not in it or over it, is for you to look at: the bots cannot see it. The height is the
  one a player sitting in a minecart has, and `seat-offset` moves it.

## 2026-11-30: version 1.8.0

A game room: the players in it start a match themselves, and everyone else stays in the lobby.
The jar is `speedrunimpostor-1.8.0.jar`; remove the older one. One restart. Nothing changes
until a room is made, but for one thing: a match now takes players in creative too.

### Added
- **The game room** (`lobby.game-room`, `/impostor gameroom`). A part of the lobby that says
  who plays: whoever stands in it when a match starts. It is a WorldGuard region
  (`gameroom region <name>`), your WorldEdit selection (`gameroom box`), or the box between two
  corners you stand in (`gameroom pos1`, `pos2`). Everyone else stays in the lobby and gets
  nothing of the match: no chat, titles, sounds or HUD, and they keep their hats and courses.
- **The players start the match.** `gameroom button` makes the block you look at the start
  button. A right-click by a player in the room starts a countdown (15 seconds) once
  `match.min-players` are in it, and everyone on the server is told: "Eldor is starting a
  match in 15 seconds. Step into the game room to play." (`lobby.game-room.message`). Pressed
  again by the same player or an admin, the start is called off; it is called off too when too
  many step out. `/impostor start` still starts at once, with whoever is in the room.
- **How many are in it.** `gameroom display` puts a floating text where you stand: "3 players
  inside, a match needs 4", "Press the button to start", "Starting in 12", "Match in progress,
  12:40 played, 9 players". Everyone in the room reads the same over their hotbar.
- **Back to the lobby by itself.** With the room on, everyone is brought back and the match
  world is deleted 30 seconds after the result (`lobby.game-room.return-seconds`), which is
  what `/impostor reset` does. No admin is needed between two matches.
- **The lobby and the match are kept apart** while a match is on: neither gets the other's
  chat, a ghost's chat does not reach the lobby, whoever joins the server arrives in the lobby
  and not as a spectator of the match, the two cannot hurt each other, and during a meeting
  the living do not see the players of the lobby (`lobby.game-room.hide-from-meetings`).
- The four numbers and switches are in `/impostor settings`, on the lobby page.

### Changed
- **A match takes players in creative.** Only spectator mode is for watching now; before,
  creative was left out as well. A match is played in survival as ever, and a player who was
  in creative or adventure in the lobby is that again when they are back in it.
- **The lobby map's float holds for those who stay behind.** The map's datapack is switched
  off during a match for the whole server. The plugin now gives the players in the lobby the
  gravity that datapack gave them, until it is on again.

### Tested
- With bots, on a server with WorldEdit 7.4.6 and WorldGuard 7.0.21: 66 checks, six players.
  - Making the room: the WorldEdit selection (and the refusal without one), a WorldGuard
    region (and the refusal of one that does not exist, with the names of those that do), the
    button, the floating text, and who `/impostor gameroom` says is in it.
  - The button: refused from outside the room and with too few in it; the countdown, the
    message to the whole server and the count on the screens of the room only; "starts in N
    seconds" for somebody else who presses it; called off by whoever started it, and by too
    many stepping out.
  - A match from the room, one of the four in creative: the four are in the match world and
    in survival, the one outside stands where he stood with no message, title, HUD strip or
    sidebar of it; the text says a match is on, and so does the button.
  - Chat: the lobby is not heard by the living, the living not by the lobby, a ghost by
    neither, and the lobby hears the lobby. Somebody who joins during the match is in the
    lobby and not a spectator, and reads "Next match: 1 player inside" when she steps into
    the room.
  - A vote for a new seed: the same four go on in a new world, with nobody in the room.
  - A meeting with the meeting room inside the game room: the living are brought there and
    see each other, do not see the two of the lobby who stand beside the table, and those two
    see the meeting and are told nothing of it.
  - The way back: "back in the lobby in 8 seconds", the button waits until then, everyone is
    in the lobby with no admin, the ghost is a player again, and who was in creative is in
    creative. `/impostor start` with the room on counts the room ("have 2 in the game room")
    and `force` takes those two only.
  - The room switched off: a match takes everyone but the one in spectator mode, the creative
    player too, nobody is brought back until `/impostor reset`, and then she is in creative.
- **Not tested.** How any of it looks in a real client: the bots speak an older version of
  the game and see no floating text, so what was checked is what the server holds and sends.
  The lobby and the match hurting each other (the living are untouchable in a meeting
  anyway). The lobby map's float for those who stay behind: the test server has no such
  datapack. A chat plugin such as LPC beside it.

## 2026-11-30: version 1.7.5

The tablet's buttons have their icons back, beside the words. The jar is
`speedrunimpostor-1.7.5.jar`; remove the older one. One restart, nothing to set.

### Changed
- **Each button of the tablet is its icon and its word.** 1.7.4 gave every button a word and
  took the icons away; they are back, in the first slot of each button: the name tag by
  "My role", the spyglass by "Stats", the map by "Sites", the bell by "Meeting", the compass by
  "Travel", a role's own item by its button, the TNT by "Sabotage".
- **The buttons are laid out again to make the room.** A button is three slots wide, or four
  for a long word (My role, Meeting, Sabotage, Protect, Skip talk). A crewmate has Stats, Sites
  and Travel on one row and My role and Meeting on the last, as the two buttons of the last row
  always were. Somebody with more buttons than fit (a role with a button, an impostor) keeps
  the words of what they act with, and Stats and Sites, then Travel, stand as their icons
  alone, as they did on the tablet of before. The vote for a new seed is an icon in the first
  minutes. [The picture](docs/tablet-labelled-preview.png) shows the tablet of before, then a
  crewmate, a crew role, an impostor with a role, an impostor, and everything at once.
- `tablet.layout: classic` is unchanged.

### Tested
- Built; the plugin enables on the local Paper 26.3 test server. The layout was drawn from the
  plugin's own layout code with the pack's textures and the game's item textures and looked at
  (the picture) for the six cases above. Not yet seen in the game itself.

## 2026-11-29: version 1.7.4

Less to read. New players said a match was a lot of information to take in; this version cuts
what is said, and says the rest when it matters. Nothing about how the game plays changes.
The jar is `speedrunimpostor-1.7.4.jar`; remove the older one. One restart. A host `config.yml`
without the new settings gets their defaults.

### Changed
- **Chat.** In the 15-player match of 2026-11-29 (41 minutes) everyone was sent 308 lines of
  chat; the same match would now be about 126.
  - **Advancements** were 167 of them, the game's own line for every player and every
    advancement. They say where the others have got to, so they stay, but as one short line
    (`We Need to Go Deeper: Aodahn_, logsbtw`), only those that say where somebody is (the Nether
    and End tabs, entering the Nether, the stronghold, the End: no more Stone Age), and one line
    for several players making the same one within three seconds. `hud.advancements`:
    `progress` (default), `all`, `vanilla` or `off`. The console is told every one, as before.
  - **"A vote was cast (3/14)"** was 68 lines. The count is on the meeting's bar now:
    "VOTING 0:45  Voted 3/14".
  - **A meeting opens with one line**: who called it or whose body it was, and "Out so far:".
    "Discuss!" no longer repeats the timer that is on the bar, and "Enough players are ready"
    is part of the line that opens the vote.
  - The match begins with one line (the seed type is in it), the roles line has lost its
    list of commands, and what a checkpoint is for is said with the first of a match only.
- **Your role at the start is a line or two**, not eight under the role card: who you are and
  the one thing to do first ("Right-click your tablet for your tasks", or for an impostor the
  kill key, where to sabotage and who is with you), and for a special role its one line. The
  cards on the screen and the badge on the HUD say the rest. The full text is still behind
  "My role" on the tablet and `/role`.
- **The tablet has a word on every button**: My role, Stats, Sites, Meeting, Travel, the
  role's own (Clean, Protect, Fix, Look ...), Morph, Vote / Skip talk / Sabotage, New seed. They
  were icons: a spyglass, a map, a bell, a compass. To make room the crew meter and the goals
  share a row ("Crew 3/12" and "Goals 1/4"; hover Goals for the list, where four block icons
  stood before). There are six places; a player with more buttons (an impostor with a role)
  has Stats and Sites as two icons in one. `tablet.layout: classic` is the layout of before.

### Added
- **Tips for new players** (`hud.tips`): a line under the HUD strip the first time something
  comes up, once per player, kept across matches: the tablet, reporting a body (when they first
  stand near one), the kill key (when the first kill is ready), the Sheriff's shot, the role's
  button, calling a meeting. `/impostor tips` shows them all again to everyone online.
- All three in `/impostor settings`, on the HUD page.
- **`/impostor defaults`**: the settings back as they ship, without losing the server's setup.
  `defaults config` resets the rules of the game and keeps the lobby, hats and resource-pack
  sections, the meeting room, button and fallback spot, and the seed list. `defaults config
  roles sabotage` resets only the sections named. `defaults tasks` resets `tasks.yml`,
  `defaults all` both. The old file is copied to `plugins/SpeedrunImpostor/backups` first, and
  the command alone only says what it would do. Courses, sounds, sites, parkour houses and
  worlds are files of their own and are not touched.

### Tested
- Built; the plugin enables on the local Paper 26.3 test server with the new config. The
  tablet's new layout was drawn from the plugin's own layout code and the pack's textures and
  looked at (the picture above) for a crewmate, a crew role, an impostor with a role and the
  case with every button at once. Not yet played: nobody has seen the tips, the vote bar or the
  advancement lines in a real match.

## 2026-11-29: version 1.7.3

Version 1.7.2.1's jar is kept; this one is `speedrunimpostor-1.7.3.jar`. Remove the older jar
from `plugins` when you upload it. One restart. Players get the HUD pack again once (its font
changed). A host `config.yml` without the new settings gets their defaults.

### Fixed
- **A seed vote brought the dead back.** A vote for a new seed that passed after someone was
  killed started the new world with everyone, the dead included. Now no vote can be called once
  anyone has been killed, poisoned, ejected or taken by a sabotage (a disconnect does not
  count), and a vote that is running ends the moment that happens, or when a meeting is called.
- **Leaving during a meeting threw a WorldGuard error, and moved the player between worlds
  while the server was taking them out.** Whoever left mid-meeting, alive or watching, was
  teleported back to where they came from inside the quit, a teleport the server is not made
  for (WorldGuard failed on it every time). They are not moved on the way out any more: where
  they go back to is saved with them, and they are put there when they join again. When the
  whole server timed out at 17:12 on 2026-11-29 it was busy doing this for ten players at once;
  the stall itself was not the plugin's (see below).
- **Sneak + F told crewmates apart from impostors.** A crewmate's items swapped hands while an
  impostor's stayed put, so a player could prove they were crew by pressing it in front of the
  others. Now the swap is held back for every living player while they sneak, so it looks the
  same whoever presses it; only an impostor or the Sheriff gets a kill out of it.

### Not the plugin
- **The server stalls for 20 to 30 seconds every four hours**, at about 01:12, 05:13, 09:13,
  13:12, 17:12 and 21:13: the logs show the server thread idle, waiting for its next tick, the
  whole time, so the host's machine itself stopped (most likely a scheduled backup or
  snapshot). At 17:12 on 2026-11-29 it was long enough for every player to time out in the
  middle of a meeting. Moving the host's backup schedule away from play times avoids it.

### Added
- **Your role on the HUD.** The left end of the strip at the top of the screen says your role:
  SHERIFF, TRACKER, JANITOR..., or else CREWMATE or IMPOSTOR (crew roles gold, impostor red,
  the Jester pink, dimmed once you are out). Only you are sent your strip. Without the HUD pack
  it is the first word of the text strip. `hud.show-role: false` leaves it out.
- **A second card at the start for a special role**: after CREWMATE or IMPOSTOR, the role's own
  name big, with one line on what to do with it ("Sneak + F beside someone to shoot. Wrong one?
  You die.").
- **Three crew roles**, dealt like the Sheriff and the Tracker (after the Protector, as many as
  `roles.crew-roles-per-match` allows), each with its page in `/impostor settings`:
  - **Mayor**: their vote counts twice, a skip too (`roles.mayor.votes`). The tally shows the
    total; nobody is told whose vote weighed more. "did not vote" still counts heads.
  - **Engineer**: the tablet's ability button ends the running sabotage from anywhere, as a
    meeting would; everyone is told an engineer fixed it. `uses: 2`, `cooldown-seconds: 120`.
  - **Seer**: facing a player within `kill.range` and in sight, the button tells the Seer alone
    whether they are an impostor. `uses: 1`, `cooldown-seconds: 180`.

### Tested
- Built, and the plugin enables on the local Paper 26.3 test server with the new config; the
  HUD pack's font file has the letters for the role name. Not yet played with bots or players.

## 2026-11-29: version 1.7.2.1

Version 1.7.2 is tagged and its jar kept; this one is `speedrunimpostor-1.7.2.1.jar`. Remove the
older jar from `plugins` when you upload it. One restart.

### Fixed
- **A poisoned player's body at a meeting wore the default skin.** The world is frozen during a
  meeting (`meeting.freeze-world`), and a player's game only puts the skin on a body while it
  moves the body on, so the body that fell in its seat looked like Alex or Steve. When a body
  is left in a frozen world, the world now runs for one second and is frozen again, and the
  body wears the player's own skin.

### Tested
- With bots: when the poisoned player falls in their seat, the world takes one short step and
  is frozen again afterwards; the rest of the Poisoner's checks pass as before.

## 2026-11-29: version 1.7.2

Version 1.7.1 is tagged and its jar kept; this one is `speedrunimpostor-1.7.2.jar`. Remove the
older jar from `plugins` when you upload it. One restart; the datapack is the same.

### Added
- **Lava pools without a seed type.** A match that starts with no seed type (`seed-types: []`,
  or none of them found near the start) gets its lava lake all the same, around the spawn the
  seed gives, and so does a match with custom generation switched off: there the lake is the
  only thing added, and `world.custom-generation.lava-pools-when-off: false` leaves it out.
  Chat says "A lava pool is within ... blocks." as it does with a seed type.

### Tested
- With bots, in newly made match worlds: with custom generation off, the log says there is no
  seed type and where the lake is, there is lava there, no trees or Nether structures are
  added, and the players are told the lake is near; with `lava-pools-when-off: false`, none;
  with custom generation on and `seed-types: []`, the lake is made and the players told.

## 2026-11-29: version 1.7.1

Version 1.7.0 is tagged and its jar kept; this one is `speedrunimpostor-1.7.1.jar`. Remove the
older jar from `plugins` when you upload it. One restart.

### Added
- **The Poisoner**, a new impostor role. Their kill poisons instead: the victim falls 30
  seconds later, wherever they are by then, and leaves a body as after any kill. For the last
  10 seconds the victim hears their heart and is told they are poisoned, never by whom. A
  meeting does not save them: they collapse in their seat a moment after it opens, everyone is
  told they were poisoned, and the body lies in the meeting room until the meeting ends. What
  they carried falls where they stood before it. A crewmate already poisoned cannot be
  poisoned again; a protection on the victim at the touch stops it; the poison works on after
  the Poisoner is out. It is on by default. A host `config.yml` without it deals it all the
  same, with these times; to change them, add:

```yaml
roles:
  poisoner:
    enabled: true
    delay-seconds: 30
    warning-seconds: 10
```

### Tested
- With bots, on a flat world, with the poison set to 12 seconds: the victim stays standing
  and is told nothing at first; the heartbeat is sent to the victim only, from the warning on;
  a second kill on them does nothing and says why; they fall on time with a body where they
  stood; poisoned and then called to a meeting, they sit down alive and fall in their seat a
  moment later, with the body in the meeting room and their things where they stood; the body
  is gone when the meeting ends and the match goes on.

## 2026-11-28: version 1.7.0

Version 1.6.19.1 is tagged and its jar kept; this one is `speedrunimpostor-1.7.0.jar` (it was numbered 1.6.20 for a day; the two are the same).
Remove the older jar from `plugins` when you upload it. One restart. **The new tasks are in
the shipped `tasks.yml`**: a server whose `tasks.yml` was never edited gets the new one by
itself; one that was edited keeps its own list, and the lines below can be copied into its
`pool:`.

### Added
- **Tasks at two sites.** Calibrate the Dig Site and the Signal Fire: stand at one while
  anybody else stands at the other, for 3 seconds. Carry a data disk from the Dig Site to the
  Depot: dying loses it. Lead a pig (a strider in the Nether) from the Signal Fire to the
  Depot on a lead: a snapped lead ties itself again when you come back to it, and a mob that
  dies has to be fetched again. The tablet names both sites, and the sidebar points to the
  one to go to next. New task types `CALIBRATE`, `CARRY` and `ESCORT`, with `from` and `to`.
- **Visual tasks** (`visual: true`): a crewmate who finishes one sends a firework up over the
  site; an impostor's fake one never does. "Send up a flare from the Signal Fire" and the
  data disk are visual.

```yaml
  - {id: flare, name: "Send up a flare from the Signal Fire", type: LIGHT, visual: true, stage: any, difficulty: medium}
  - {id: calibrate, name: "Calibrate the Dig Site and the Signal Fire", type: CALIBRATE, from: dig, to: fire, stage: any, difficulty: medium}
  - {id: data_disk, name: "Carry a data disk from the Dig Site to the Depot", type: CARRY, from: dig, to: depot, visual: true, stage: any, difficulty: hard}
  - {id: escort_pig, name: "Lead a pig from the Signal Fire to the Depot", type: ESCORT, mob: PIG, from: fire, to: depot, stage: overworld, difficulty: hard}
  - {id: escort_strider, name: "Lead a strider from the Signal Fire to the Depot", type: ESCORT, mob: STRIDER, from: fire, to: depot, stage: nether, difficulty: extreme}
```

### Fixed
- **The mobs of a clean-up sabotage** were put back, when they strayed, on the spot a player
  stands at a site, which for the Signal Fire is inside its hay bale; they are now put beside
  the site, and spawned there too.
- **A site that a task only ends at** is built too (a list whose only Depot tasks end there
  had no Depot).

### Tested
- With bots, on a flat world: the calibration does nothing alone and is done 3 seconds after
  someone stands at the other site; the impostor's flare is done with no firework, a
  crewmate's with one, and it hurts nobody; the disk is given at the Dig Site, lost on death
  (not dropped), fetched again and handed in at the Depot; the pig is put on the lead, the
  lead snaps on a teleport and drops nothing, ties itself again, and the pig is gone when it
  reaches the Depot; a pig that dies is replaced at the Signal Fire. The sabotage test still
  passes (on its second run; on the first, a test bot's chat stopped working midway).

## 2026-11-28: version 1.6.19.1

Version 1.6.19 is tagged and its jar kept; this one is `speedrunimpostor-1.6.19.1.jar`.
Remove the older jar from `plugins` when you upload it. One restart, nothing to change in
your files.

### Changed
- **The heading of the sabotage menu** reads "Sabotage - Ready: pick one" instead of
  "Sabotage: Ready: pick one".

### Wiki
- **Two new pages for players**: [Playing the impostor](https://amongus-plugin-mc.vercel.app/impostor)
  (killing, every kind of sabotage, the impostor roles, fake tasks, sabotaging as a ghost) and
  [Menus and tools](https://amongus-plugin-mc.vercel.app/menus) (every button on the tablet,
  the intel log, the stats table, the structure compass, the `/hud` sidebar, the bars at the
  top of the screen, and the commands).
- **"Your first match"** has a new section on what to do when a sabotage hits (the clean-ups,
  Build Up, Reactor Meltdown), the checkpoint and role buttons on the tablet, the new way to
  the Parkour House, and links to the two new pages.
- **Ten new screenshots** from a real client, and the sabotage menu shown with its 18 cards.

### Tested
- The drawn sabotage menu with all the sabotages, seen in a real Minecraft 26.3 client for the
  first time: every card shows, red when usable, dim when locked.

## 2026-11-28: version 1.6.19

Version 1.6.18.2 is tagged and its jar kept; this one is `speedrunimpostor-1.6.19.jar`.
Remove the older jar from `plugins` when you upload it. One restart. The new sabotages are
on with their defaults even when your `config.yml` does not mention them; to change their
times, use `/impostor settings` (Sabotages) or add them to the file as in the shipped one.

### Added
- **Build Up**, a sabotage that eliminates: every crewmate has 2 minutes to get 100 blocks
  higher than where they stood (in the Nether never above Y 120), or is out. A bar gives each
  player the height to reach. Once a match, unlocks at 15:00. The impostors see a height too
  but are not hurt.
- **Reactor Meltdown**, the other one that eliminates: two players must stand at the Depot
  and the Signal Fire at the same time within 90 seconds, or every crewmate at neither is
  out. Once a match, unlocks at 20:00. No emergency meeting can be called while either runs.
- **Clean-ups**: Spill at the Depot (4:30), Smothered Signal Fire (6:30) and Cave-in at the
  Dig Site (7:30). The site fills with junk and two mobs; until the crew has cleared it all,
  no portal works and everyone is slowed. A meeting does not end it.
- **The Parkour House is easier to get to.** A click on the parkour task in the tablet takes
  you there (shift-click swaps it), and whoever is given the task gets a green **[Take me
  there]** in chat. `/parkour` still works.

### Changed
- **One line when sabotage begins**, not one per sabotage: impostors were told about each of
  a dozen unlocks, about one a minute. The later ones simply appear in the menu.
- **The sabotage menu shows only the sabotages that are switched on**, with up to 18 cards,
  and what they share in the heading. The drawn menu with 18 cards has not been seen in a
  real client yet.

### Tested
- With bots: the single unlock line; a Spill fills the Depot with 10 to 12 cobwebs and two
  spiders, slows everyone, keeps a player in a portal from going through, and is clean only
  once the cobwebs and the spiders are both gone; Build Up shows the height to reach, refuses
  an emergency meeting, eliminates the player who stayed down and nobody who got up (even
  after coming down), and cannot be used twice; Reactor Meltdown is not fixed by one spot,
  is fixed by both, eliminates nobody then, and cannot be used twice; an admin's test that
  runs out names who would have been out and eliminates nobody.
- Not tested with bots: the click on the parkour task and the chat button.

## 2026-11-28: version 1.6.18.2

Version 1.6.18.1 is tagged and its jar kept; this one is `speedrunimpostor-1.6.18.2.jar`.
Remove the older jar from `plugins` when you upload it. One restart, nothing to change in
your files.

### Fixed
- **The blind came out on a bounty den, and players died there again and again.** The
  portal out of the Nether was built on the den, the checkpoint moved to it, and the den's
  mob was there for everyone who respawned. Now:
  - a new portal the game would build within 64 blocks of a den is aimed that far away from
    it (a portal that already stands where the game looks is still the one used);
  - a den is never placed within 64 blocks of a portal of the match or of the checkpoint,
    and other sites keep a few blocks off portals;
  - a bounty mob does not go after, or hurt, anyone within 16 blocks of the checkpoint.

### Tested
- With bots: a Nether portal built where its way out lands on the den. The plugin aimed it
  64 blocks off ("would have come out near a bounty den at 172, -116; it is aimed at 233,
  -120 instead") and the player came out well away from the den. A portal lit far out, then
  a player beside it: the new set's den is more than 64 blocks from it.
- The sites test fails two checks where its sets land on ground with nowhere to build; the
  1.6.18.1 jar fails the same way on that test world, so it is the world, not this change.
- The bounty mob leaving players at the checkpoint alone was not tested with bots.

## 2026-11-28: version 1.6.18.1

Version 1.6.18 is tagged and its jar kept; this one is `speedrunimpostor-1.6.18.1.jar`.
Remove the older jar from `plugins` when you upload it. One restart, nothing to change in
your files.

### Changed
- **The plugin's chat lines start with `[Match]` in gold**, not a red `[Impostor]`, which
  read like a message about the impostor (or from one).

## 2026-11-28: version 1.6.18

Version 1.6.17 is tagged and its jar kept; this one is `speedrunimpostor-1.6.18.jar`.
Remove the older jar from `plugins` when you upload it. One restart, nothing to change in
your files.

### Added
- **A fall on a course lands on your checkpoint.** When a runner falls off a lobby course and
  the lobby map's datapack (or a command block, or the plugin's void rescue) teleports them
  up, they land on their last checkpoint instead, or on the starting point when none was
  reached. The clock keeps running. Only a teleport of somebody who has fallen from below the
  course's lowest plate or checkpoint is changed, so teleport pads still work.
- **Starting over.** Sneak and right-click the item, or `/checkpoint start`, to go back to
  the course's starting point with the clock stopped. The starting point is two blocks behind
  the start plate, facing the course; `/impostor course <name> spawn` sets it somewhere else.
- **The course stays yours after the run.** The item stays after the end plate, and a
  right-click then starts the course over, until you step on another course's start plate.

### Tested
- With bots: `/checkpoint start` puts the runner two blocks behind the plate, facing the
  course, and stops the clock. A runner who fell off the side and was teleported up the way
  the datapack does lands on their checkpoint; a teleport of a runner who did not fall is left
  alone. Another course's start plate gives a new starting point, and one set with `spawn` is
  used. The course and checkpoint tests still pass.

## 2026-11-28: version 1.6.17

Version 1.6.16.1 is tagged and its jar kept; this one is `speedrunimpostor-1.6.17.jar`.
Remove the older jar from `plugins` when you upload it. One restart, nothing to change in
your files: courses made before keep working, with no checkpoints.

### Added
- **Checkpoints on lobby courses.** `/impostor course <name> checkpoint`, standing on a spot,
  makes that spot a checkpoint; the same command there again takes it off, and `checkpoint
  list` and `checkpoint clear` show them or take them all off. A run's time counts only when
  every checkpoint was reached, in any order. On the end plate with one missed, the runner is
  told which, and the clock keeps running. The checkpoints still to reach sparkle for the
  runner, and the clock shows how many are done.
- **Going back to a checkpoint.** A runner gets an item on the start plate (in the last hotbar
  slot, when it is free). Right-clicking it, or `/checkpoint` (`/cp`), takes them back to the
  last checkpoint they reached, or to the start plate. The clock keeps running. The item can't
  be dropped or put away and is gone when the run ends.
- **Renaming a course.** `/impostor course <name> rename <new name>`. The new name can have
  spaces and capitals, shown as typed on the board; commands use it in lower case with
  underscores. Plates, checkpoints, board and times stay.

### Tested
- With bots: checkpoints set, taken off and listed; the item given on the start plate; the end
  plate with a checkpoint missed gives no time and says which; `/checkpoint` goes back to the
  last one reached; with all of them reached the time counts and the item is taken away. A
  rename shows on the board and in the list, keeps the time, and is saved under the new name.
  The earlier course test still passes.

## 2026-11-27: version 1.6.16.1

Version 1.6.16 is tagged and its jar kept; this one is `speedrunimpostor-1.6.16.1.jar`.
Remove the older jar from `plugins` when you upload it. One restart, nothing to change in
your files.

### Fixed
- **Back in the lobby on the spawn you set, not on the roof over it.** After `/impostor
  reset`, and when a ghost is put back into survival, the plugin took the lobby's spawn
  column and put players on its highest block, a rule meant for the open ground of a match
  world. A lobby spawn set indoors with `/setworldspawn` sent everyone onto the roof. The
  lobby's spawn is now used as it is: the block itself, or, when something stands in it, the
  nearest place to stand around it. Match worlds keep the old rule.

### Tested
- With bots, a room with a roof built round the lobby spawn: after a match and a reset both
  players stand on the spawn inside the room. With the spawn block itself filled in, they are
  put on the nearest place to stand, which in the test was on top of what was in the way,
  still under the roof.
- Dying in the lobby is the game's own respawn, not the plugin's: it takes the spawn as it is
  only with `/gamerule respawn_radius 0` in the lobby world. See "Players come back on a
  roof" in [HOSTING](docs/HOSTING.md).

## 2026-11-27: version 1.6.16

Version 1.6.15 is tagged and its jar kept; this one is `speedrunimpostor-1.6.16.jar`.
Remove the older jar from `plugins` when you upload it. One restart, nothing to change in
your files.

### Added
- **A settings menu: `/impostor settings`.** Admins change the plugin's settings in game, on
  ten pages: Match, Kills and bodies, Meetings, Sabotages, Roles, Tasks, Sites, Extras, World
  and Lobby. Each sabotage and each special role has a page of its own, and so do the task
  mix, the Parkour House and the open bounties. About 240 settings in all, the structure
  compass among them.
- **Clicks.** A switch changes with a click. A number goes up with a left-click and down with
  a right-click, by more with shift, and stops at a sensible lowest and highest. A word (the
  HUD style, the body pose) goes to the next one. Q puts the default back. Every item shows
  the value, the default, what the setting does and where it is in the file.
- **Saved at once, applied between matches.** A change is written straight into `config.yml`
  or `tasks.yml`, on its own line: the comments and the rest of the file stay as they are.
  Outside a match it takes effect two seconds later. During a match it waits until the match
  is over, and the admins are told when it does.
- **Admins only.** The new permission `speedrunimpostor.settings` comes with
  `speedrunimpostor.admin` and with being an operator. With LuckPerms it can be taken from a
  group that runs matches: `/lp group host permission set speedrunimpostor.settings false`.
- **Updates keep your `tasks.yml` up to date.** A `tasks.yml` changed only in the menu is still
  replaced by a new version's, with those changes made again in it.

### Changed
- `/impostor roles <name> on|off` writes its line into `config.yml` the same way, so the file
  keeps its comments. The meeting locations, the seeds and `/impostor trades reset` read the
  file again before they save, so they never write over a change from the menu.

### Tested
- The line editor on its own, over both shipped files: 286 settings, each changed on its own,
  every time exactly one line different and every other value the same. Adding a setting
  that is missing, and a section with it, keeps the comment column and the line endings.
- With bots, 30 checks: no menu for a player who is not an admin; the ten pages; a left-click,
  a right-click, a shift-click and Q on the match length, each one line of `config.yml` with
  its comment kept, and the file as it was after Q; a number that stops at its lowest; a
  switch; the Janitor switched off from its page and off for `/impostor roles` two seconds
  later; a change in `tasks.yml` and its note; during a match, the change saved at once,
  marked as waiting, and the admin told when the match is stopped; and a new version of
  `tasks.yml` replacing the old one with the change from the menu kept.
- Not seen in a real client: the menu with the plugin's resource pack. It is a plain chest
  menu with the game's items.

## 2026-11-27: version 1.6.15

Version 1.6.14.1 is tagged and its jar kept; this one is `speedrunimpostor-1.6.15.jar`.
Remove the older jar from `plugins` when you upload it. One restart, nothing to change in
your files.

### Added
- **Your own sites, from WorldEdit schematics.** The Depot, the Signal Fire, the Dig Site and
  the Bounty Den can each be a build of your own. Put `.schem` files in
  `plugins/SpeedrunImpostor/sites/depot`, `fire`, `dig` or `den`; a site of that kind is
  pasted from one of them, picked at random. With none, the plugin builds its own as before.
- **What players use is found in your build:** the barrel of the Depot, the campfire of the
  Signal Fire (put out when it is pasted, with the signal smoke), the barrel under the
  ground of the Dig Site. The Bounty Den's mob comes out near the middle.
- **Stand on the ground of the build when you `//copy`.** That layer is laid level with the
  ground and what is under it goes into the ground, which is how a cache is buried.
- **The Dig Site** is dug through everything over the cache, three across, and that comes
  back as it was in your build.
- Your builds are protected like the plugin's own, kept away from the other sites by their
  size, and in a world that is kept the ground comes back after the match. A build that
  finds no room gives way to the plugin's own for that site.
- `/impostor schematics` lists every folder and says which files can be used and why not
  for the others. `/impostor sites` names the file each site came from.
- `sites.schematics: false` in `tasks.yml` builds the plugin's own sites whatever is in the
  folders.

### Tested
- With bots, on a server with WorldEdit 7.4.6, 19 checks: a build of each kind made with commands and
  saved by a player with `//schem save`; a depot without a barrel and a dig site copied
  while standing in the air refused, with the reason; a match pasting all four; the depot's
  barrel taking a delivery, its blocks against a pickaxe, the campfire lit with flint and
  steel, the shaft dug and the cache opened, the shaft filled again with what the build
  had, the bounty's mob at the den. The same in a world that is kept (23 checks), where
  nothing of the builds is left after the match.
- The suite for the plugin's own sites, without WorldEdit on the server, still passes (56
  checks), and so does the Parkour House with WorldEdit and WorldGuard (16).

## 2026-11-27: version 1.6.14.1

Version 1.6.14 is tagged and its jar kept; this one is `speedrunimpostor-1.6.14.1.jar`.
Remove the older jar from `plugins` when you upload it. One restart, nothing to change in
your files.

### Changed
- **The trip to the Parkour House is not at once.** After `/parkour`, or the click on the
  tablet, the player stands still for three seconds, counted down above the hotbar, and only
  then is taken there. A step, a jump or a hit calls it off, so it is no way out of a fight.
  The same goes for `/parkour` to be taken back. Walking out of the house and finishing the
  course take a player back as before. `sites.parkour.teleport-warmup-seconds`, 0 = at once.
- **A figure stands where they left.** While a player is in the house, everyone else sees a
  figure of them at the spot they were taken from, in their armour, with their name and "At
  the Parkour House" over it. It cannot be hurt and is nobody's body. It goes when the player
  is back, dies, leaves the server or is moved somewhere else. `sites.parkour.figure: false`
  leaves it out.

### Fixed
- **The house is no longer put at the bottom of a pit.** A wide cave mouth open to the sky
  counted as level ground, and a test match got its house 30 blocks down, beside an
  underground lake. The ground has to be near sea level or above it now.

### Tested
- With bots, 35 checks on the tower: the wait and its countdown, a step and a hit calling it
  off, the figure and its line while the player is away, gone when they are back and after
  they left the server from the house; and what 1.6.14 tested, with the wait in it. With
  WorldEdit and WorldGuard on the server, 16 checks.
- Not tested: how the figure looks in a real client.

## 2026-11-27: version 1.6.14

Version 1.6.13.2 is tagged and its jar kept; this one is `speedrunimpostor-1.6.14.jar`.
Remove the older jar from `plugins` when you upload it. One restart. Nothing has to change
in your files, with one exception: a `tasks.yml` you have edited needs the parkour task added
to its `pool` (the line is below), or no house is built.

### Added
- **The Parkour House**, a new kind of site and a new kind of task: "Finish the course at the
  Parkour House". One stands in the Overworld of a match, near the spawn, with its name over
  the roof, a column of light and golden boots on the locator bar.
- **The course** starts at a gold pressure plate and ends at an iron one. Step on the start,
  reach the finish: the task is done and the time is shown. Leaving the house, a pearl, an
  elytra or a mount ends the attempt.
- **There and back.** `/parkour`, or a click on the house in the tablet's list of sites, takes
  a player who holds the task to the start plate. Two seconds after the finish they are back
  where they were. `/parkour` again, or walking out of the house, takes them back sooner, and
  then the next trip waits 30 seconds. From the Overworld only; the task is not dealt in the
  Nether or the End.
- **Your own house, from a WorldEdit schematic.** Build it, select it, `//copy`,
  `//schem save <name>`, and copy the file to `plugins/SpeedrunImpostor/parkour`. A match
  pastes one of the files there, picked at random. It needs a start plate and a finish plate.
  `/impostor parkour` lists the files, says which can be used and why not for the others, and
  where the house of the match in progress is.
- **With no schematic** the plugin builds a tower of its own, nine blocks across, with a
  course of twelve jumps round the inside of its walls that is laid out anew for every match.
- **A WorldGuard region** over the house while it stands (`sri_parkour_1`), with flags you
  can change: plates and doors work, no mobs, no explosions, no fire. The plugin also removes
  the folders WorldGuard keeps for match worlds that no longer exist.
- **Neither plugin is needed.** Both are optional (`softdepend`): without WorldEdit the house
  is the plugin's tower, and the plugin protects the house itself with or without WorldGuard.
  Nothing in it can be broken, built on or blown up, no mob spawns in it and a fall does not
  hurt.
- `sites.parkour` in `tasks.yml` has all of it: `enabled`, `schematics`, `built-in`, `jumps`,
  the two plates (`start`, `finish`), `fall-damage`, `teleport`, the wait and the return, and
  the WorldGuard flags. `mix.parkour` is how often a new task is a parkour task (2 in 13).
- For a `tasks.yml` of your own, the task to add under `pool`:
  `- {id: parkour, name: "Finish the course at the Parkour House", type: PARKOUR, stage: overworld, difficulty: medium}`

### Tested
- With bots, on the plugin's own tower, 28 checks: the house and its plates, there and back, the finish
  without the start, coming in without the teleport, leaving the house (by a pearl through
  the door), the wait, `/parkour leave`, a meeting while a player is in the house, a block of
  the house against a player in creative mode, fall damage, and leaving the server from the
  house.
- With WorldEdit 7.4.6 and WorldGuard 7.0.21 on the server, 16 checks: a house built with commands,
  saved with `//schem save` by a player and pasted by a match; a schematic without a finish
  plate refused; the region and its flags; the folders of old match worlds removed.
- In a world that is kept, the ground is back after the match. The suite for the other
  sites still passes (56 checks).
- Not tested: the jumps of the tower by a person. The bots are set down on the plates; they
  cannot jump. The course is laid out from three jumps that are known to be possible.

## 2026-11-27: version 1.6.13.2

Version 1.6.13.1 is tagged and its jar kept; this one is `speedrunimpostor-1.6.13.2.jar`.
Remove the older jar from `plugins` when you upload it. One restart, nothing to change in
your files.

### Changed
- **Back in the lobby with empty hands.** A player who took part in a match has the
  inventory, the armour and the other hand emptied when they are back in the lobby: after
  `/impostor reset`, and when they join again after a restart that ended their match. Until
  then, in the match world after the match is over, they keep everything.
- Players who only watched keep what they had, and what a player picks up in the lobby
  afterwards stays. Experience and the ender chest are not touched.
- `lobby.clear-inventory: false` lets everyone keep what they carried. It applies with
  `world.fresh-each-match`, where the lobby is a world of its own.

### Tested
- With bots: 12 checks. Things carried in the match and after it; empty inventory, armour
  and other hand back in the lobby; a watcher keeps theirs; what is given in the lobby
  afterwards stays; a player who joins again after the server stopped in the middle of a
  match has nothing; and with the setting off everyone keeps what they carried.

## 2026-11-27: version 1.6.13.1

Version 1.6.13 is tagged and its jar kept; this one is `speedrunimpostor-1.6.13.1.jar`.
Remove the older jar from `plugins` when you upload it. One restart, nothing to change in
your files.

### Added
- **The vote for a new seed is on the tablet**: a **New seed?** tile, the wheat seeds, beside
  the stats and the sites. It is there for the first five minutes of a match, the time in
  which a vote can be called, and for as long as a vote is on.
- A click on it calls the vote. While a vote is on, the tile says how many have agreed and
  how long is left; a click votes for it, and a second click turns that around.
- A player with a role button in that place has the tile one slot further on.

### Tested
- With bots: 10 checks. Where the tile is and what it says; its place for a player with a
  role button; a click calls the vote, votes for it and turns the vote around; the tile
  counts the votes; and it is gone after the window, with the row as it was before.
- Not seen in a real client: the tile on the drawn tablet screen.

## 2026-11-27: version 1.6.13

Version 1.6.12.1 is tagged and its jar kept; this one is `speedrunimpostor-1.6.13.jar`.
Remove the older jar from `plugins` when you upload it. One restart, nothing to change in
your files.

### Added
- **A vote for a new seed.** In the first five minutes of a match any living player can call
  one with `/seedvote`. Everyone alive has one minute and votes with a click on **[Yes]** or
  **[No]** in the chat, or with `/seedvote yes` and `/seedvote no`. A bar at the top of the
  screen shows how many have agreed and how long is left.
- **More than half of the living must agree**: 4 of 6, 3 of 5, 3 of 4. Whoever does not vote
  counts as against, and the caller has voted yes. It is over the moment it is decided:
  when enough have agreed, or when so many are against that it cannot pass.
- **When it passes, the match starts again in a new world** on the next seed. **Everyone
  keeps their role**, special roles included, nothing is said about who was what, and the
  impostor's turn is not counted twice. Players who had died are alive again.
- Each player can call one vote in a match. A vote makes one line in the chat when it is
  called and one when it fails; single votes are only told to the voter.
- `seed-vote` in `config.yml`: `enabled`, `window-seconds` (300; 0 = at any time) and
  `vote-seconds` (60). It needs `world.fresh-each-match`.

### Tested
- With bots: 21 checks. No vote without a match; the call with its two buttons and the bar;
  a vote against told to the voter only; two of four against end it at once; one call per
  player; two of four in favour are not enough and three pass it at once; the match begins
  again in a new world with nobody told who the impostor was, the same impostor and the
  same special roles, and all four players there; a vote nobody answers fails after its
  time; none can be called after the window; and the next match an admin starts draws its
  roles anew.
- Not tried: a vote while a meeting is on, a vote with dead players, and a vote that passes
  with several impostors. The buttons were checked as text, not clicked in a real client.

## 2026-11-27: version 1.6.12.1

Version 1.6.12 is tagged and its jar kept; this one is `speedrunimpostor-1.6.12.1.jar`.
Remove the older jar from `plugins` when you upload it. One restart.

### Changed
- **The sites on the locator bar are shown with the game's own textures.** 1.6.12 had four
  small pictures drawn for it; those are gone. The Depot is the side of a barrel, the Signal
  Fire the campfire, the Dig Site the iron shovel and the Bounty Den a bone.
- **The plugin's pack has no picture for a site in it.** It tells the game which of its own
  textures to draw on the bar, so a player sees them as their own resource pack has them.
- `sites.locator-icons` in `tasks.yml` names another texture for a kind, as it is called in
  the game's files under `assets/minecraft/textures`, for example `den: item/iron_sword`. A
  `tasks.yml` you edited does not have the lines and gets the four above.

### Tested
- With bots: 15 checks, the ones of 1.6.12 and that the pack names a texture of the game for
  each kind, has a style for each that asks for it, holds no picture of its own for a site,
  and is built again when `tasks.yml` names another texture.
- That the game takes such a pack was read out of the game's own code: it reads the list of
  the bar's pictures from every pack and adds them up, and a line in it can name any one
  texture. **It was not seen in a real client.** If it does not work there, a site shows as
  a black and purple square on the bar: tell me, and `hud.locator-heads: false` makes them
  coloured dots meanwhile.

## 2026-11-27: version 1.6.12

Version 1.6.11.2 is tagged and its jar kept; this one is `speedrunimpostor-1.6.12.jar`.
Remove the older jar from `plugins` when you upload it. One restart. Players load the faces
pack once more when they join, because it has four new pictures in it.

### Added
- **The sites are on the locator bar**, the strip above the hotbar, beside the other
  players. Turn towards one and walk. (This version drew four small pictures for them;
  1.6.12.1 uses the game's own textures instead.)
- A site is on the bar from as far as a task for it is kept, 370 blocks with the distances
  as they ship. The sites of a set that was left behind drop off it, and those of a new set
  come onto it.
- Without the faces pack (`hud.locator-heads: false`, or a `resource-pack.url` of your own)
  a site is a dot in the colour of its column of light: yellow, orange, brown, red.
- `sites.locator-bar: false` in `tasks.yml` takes the sites off the bar. A `tasks.yml` you
  edited does not have the line and has them on it.

### How it is done
- The bar shows living things only, so each site has an armour stand in its middle that
  cannot be seen, touched or hurt. The bar also shows only what is in a loaded chunk, so the
  chunk of each site stays loaded while the site is there: at most 24 chunks in a dimension.

### Tested
- With bots: 12 checks. Each of the four sites has its marker with the picture of its kind
  and the range of 370 blocks, and the server lists all four as waypoints; the pack holds a
  style and three pictures for each kind; a site stays on the server's list with every
  player 1500 blocks away, and a new set there comes onto it; nothing is left when the
  match ends; without the faces pack each is a dot in its colour; and with
  `sites.locator-bar: false` the sites are built and none is on the bar.
- **Not seen in a real client.** The test bots speak an older version of the game that has
  no locator bar, so what was checked is what the server holds and sends, and the pictures
  were looked at as files. How they sit on the bar next to the faces is for you to see.

## 2026-11-27: version 1.6.11.2

Version 1.6.11.1 is tagged and its jar kept; this one is `speedrunimpostor-1.6.11.2.jar`.
Remove the older jar from `plugins` when you upload it. One restart, nothing to change in
your files.

### Fixed
- **A lobby map's datapack is switched off while a match is on.** Such a datapack acts on
  every player in every world: 1.6.11.1 cancelled out its gravity, but its hat still went
  onto every head in a match and took the place of a helmet. The plugin now switches the
  datapack off when a match is started, before the match world is made, and on again when
  no match is on and no match world is left, which is after `/impostor reset`. In a match
  there is no float, no hat, and a helmet stays a helmet.
- **It finds the datapack by itself** (`lobby.datapacks-off-in-match: auto`): every datapack
  in the world's `datapacks` folder with a function that sets gravity. A list of folder
  names (`[among_us_space]`) names them yourself, and `[]` leaves all datapacks on. The
  console says at the start which ones it found.
- Each switch makes the server read its datapacks again, as `/datapack disable` does; in the
  test that took under a second. A second `/impostor start` in that moment is turned away.
- **A server that stops in the middle of a match** has the datapack on again a few seconds
  after the next start.
- A gravity set by a datapack that is left on is still cancelled out in a match, as in
  1.6.11.1.

### Tested
- With bots and a stand-in datapack that sets the gravity and puts a hat on every head with
  the same two commands as a lobby map's own: 26 checks. Float and hat in the lobby; the
  datapack off before the world is made; in the match the game's own gravity for all four
  players, no hat, and a helmet that stays; the datapack still off after the match and on
  again after the reset, with float and hat; on again after a server stop in the middle of a
  match; and with `[]` the datapack on and the gravity cancelled out.
- Not tried with the lobby map's own datapack, and not in a real client.

## 2026-11-27: version 1.6.11.1

Version 1.6.11 is tagged and its jar kept; this one is `speedrunimpostor-1.6.11.1.jar`.
Remove the older jar from `plugins` when you upload it. One restart, nothing to change in
your files.

### Fixed
- **A lobby map's low gravity no longer goes into a match.** A datapack that came with the
  lobby map sets every player's gravity every tick, in every world, and has its turn in a
  tick after the plugin: setting the gravity back, which is what the plugin did, never held,
  and the speedrun was played floating. The plugin now puts a change of its own on the
  player that makes up the difference, and that holds whatever the datapack sets. Everyone
  who is in a match has the game's own gravity, from the first moment, through portals and
  after a respawn.
- **The lobby keeps its float.** With `lobby.gravity` left at 1.0 the datapack's gravity is
  left alone in the lobby; with a gravity set there the lobby has that one, and not the two
  on top of each other.
- The console says once that something is setting the players' gravity, with the names of
  the datapacks that are on, instead of telling you the plugin cannot stop it.

### Still the datapack's doing
- A datapack that puts a hat on every head does that in a match too, and puts the hat in
  place of whatever is worn there: **a helmet put on in a match is replaced by the hat**. The
  plugin does not stop that. Switching the datapack off does
  (`datapack disable "file/<its folder name>"`), with the plugin doing the lobby instead:
  see [Lobby](README.md#lobby).

### Tested
- With bots and a stand-in datapack that sets the gravity every tick: 18 checks. The float
  stays in the lobby; all four players have the game's own gravity in a match, reading after
  reading, through a portal and after a death; the float is back after the match; with
  `lobby.gravity` set the lobby has the plugin's float once and not twice; and with the
  datapack switched off, what it left on the players is gone at their next change of world.
- Not tried with the lobby map's own datapack, and not in a real client: the checks read the
  gravity the server has for each player, they do not watch anyone fall.

## 2026-11-26: version 1.6.11

Version 1.6.10 is tagged and its jar kept; this one is `speedrunimpostor-1.6.11.jar`. Remove
the older jar from `plugins` when you upload it. One restart.

**`tasks.yml`** is replaced by the new one by itself if you never edited it. If you did, it
is left alone and you keep the collect and kill tasks of 1.6.10: delete it (or move it away)
and restart to get the sites and the bounties, then make your changes again.

### Added
- **Sites.** Tasks are done at marked places the plugin builds near the players: the
  **Depot** (a barrel), the **Signal Fire** (a campfire on a hay bale), the **Dig Site**
  (marked ground over a buried cache) and the **Bounty Den**. Each has its name floating
  over it and a column of light. A set goes up around the spawn when the match starts, 50
  to 120 blocks out, and a new set wherever a player gets more than 250 blocks from every
  set there is: in the Nether, on the way to the stronghold, on the main island of the End.
  Everyone has the same sites. Their blocks cannot be broken, and in a world that is kept
  after the match the ground is put back.
- **Four kinds of task, one for each site.** A delivery ("Bring 16 logs to the Depot") is
  handed in with a right-click on the barrel, which takes the items. The Signal Fire is lit
  with flint and steel, and its smoke shows from far off. The cache of the Dig Site is dug
  up, six blocks down, and opened. A bounty is killed at its den.
- **Bounties.** Thirteen named mobs that are tougher than their kind and glow: The Butcher,
  The Marksman, The Hag, The Beast, Cinder, The Warden, The Enforcer, The Tall One and more.
  One that comes up as a task is its player's alone and appears when they get near the den.
- **Open bounties.** Every few minutes one is called out to everyone with the den's
  coordinates. The first to kill it is named and paid two rewards from the extreme list.
- **Where a task is.** The tablet says which site a task belongs to, its coordinates and how
  far it is in which direction, and the sidebar shows the distance and an arrow beside each
  task. A map tile on the tablet, or `/sites`, lists every site of the dimension.
- `/impostor sites` prints where the sites are; `/impostor bounty` calls out an open bounty.

### Changed
- **No task is finished by wandering any more.** The plugin's list is 43 deliveries, 13
  bounties, the fire and the dig. The plain collect and kill tasks are gone from it; a list
  of your own can still use them (`mix.plain`).
- A delivery never asks for something the run needs: logs, cobblestone, bread, gold and
  netherrack, not blaze rods, pearls or eyes of ender.
- A player holds one task at a time for the fire, the dig and the den, and up to two for
  the Depot, so three tasks are at least two places.
- What kind a new task is, is decided by `mix` in `tasks.yml` before the difficulty: 4 in 11
  are deliveries, 3 bounties, 2 fires, 2 digs.
- A task whose site has been left far behind is replaced, the way a task for another
  dimension already was.

### Tested
- With bots, in a world of the server's own: 56 checks on where the sites are placed and
  what they are made of, each kind of task from start to finish, the protection of the
  blocks, bounties and open bounties, the tablet, a second set 600 blocks on, and the ground
  being put back when the match ends.
- With bots, in a fresh match world with the shipped list: 9 checks that the Overworld, the
  Nether and the End each get their set and that tasks move to the sites of the dimension a
  player is in.
- Not seen in a real client: the column of light, the floating names, the smoke of the fire
  and the new tile on the drawn tablet screen.

## 2026-11-26: version 1.6.10

Version 1.6.9 is tagged and its jar kept; this one is `speedrunimpostor-1.6.10.jar`. Remove
the older jar from `plugins` when you upload it. One restart.

Two things in your own files decide how much of this you get, so look at both:

- **`tasks.yml`** is replaced by the new one by itself if you never edited it. If you did,
  it is left alone, and you keep your old tasks and clues: delete it (or move it away) and
  restart to get the new list, then make your changes again.
- **`config.yml`** still says `tasks.special-reward: three-names` if it is from an earlier
  version. Change it to `none` to have the stat clues only. The locks are off until you add
  `tasks.locks.enabled: true`.

### Added
- **Player stats.** The plugin counts what every player does in a match: hay bales, beds,
  food, iron, gold, obsidian, ender pearls, blaze rods and eyes of ender collected; monsters,
  animals, blazes, endermen and piglins killed; chests opened, piglin and villager trades;
  blocks travelled, deaths and minutes in the Nether. Anyone can look them up: the spyglass
  on the tablet, or `/stats`. `/impostor stats` prints the table for an admin.
- **Clues about those stats.** "The impostor has grabbed 2 or more beds." A clue is true of
  the impostor and always fits several players, and the intel log keeps everyone's number at
  that moment beside it. Clues add up to a short list, never to a name: at least three living
  players fit all of them (`stats.suspects-left`).
- **Split locks (optional).** With `tasks.locks.enabled: true`, no Nether portal lights until
  the crew meter has reached `tasks.locks.nether` ("25%") and no eye of ender goes into the
  End portal until it has reached `tasks.locks.end` ("75%"). A share of the meter or a number
  of tasks. What an impostor finishes opens nothing.
- `near: village` on a task: it is only dealt while a structure of that kind is close.

### Changed
- **Every task is something to collect or something to kill.** The crafting, smelting,
  mining, shearing, riding, breeding, trading and "reach a place" tasks are gone from the
  plugin's list; a list of your own can still use them. New ones: hay bales, beds in three
  sizes, bread, bones, gunpowder, arrows and more.
- **The crew meter is shorter:** 3 tasks for each crewmate, where it was 5. Twelve tasks
  with four crewmates, so a clue for every three.
- **The meter's clues are stat clues**, where they were three names.
- **Crew objectives give no clue any more**, only their item and the pointer to the next
  structure. `tasks.special-reward: three-names` brings the three names back.

## 2026-11-26: version 1.6.9

Version 1.6.8.1 is tagged and its jar kept; this one is `speedrunimpostor-1.6.9.jar`. Remove
the older jar from `plugins` when you upload it. One restart.

### Added
- **Timed parkour courses in the lobby.** Stand on a pressure plate and use
  `/impostor course <name> start`; on the last plate, `/impostor course <name> end`. A course
  can have several start plates, and there can be any number of courses. The clock shows above
  the hotbar while you run and stops on the end plate, where you are told your time, your
  best and your place.
- **A board with the three best times** of a course, hung where you stand with
  `/impostor course <name> board`. A new time among the best three is announced to the lobby.
- `/impostor course <name> top` lists the ten best, `reset` wipes the times, `remove` takes
  the course away, and `/impostor course` lists the courses. Everything is kept in
  `plugins/SpeedrunImpostor/courses.yml`.

## 2026-11-26: version 1.6.8.1

Version 1.6.8 is tagged and its jar kept; this one is `speedrunimpostor-1.6.8.1.jar`. Remove
the older jar from `plugins` when you upload it. One restart.

### Changed
- **No hunger in the lobby.** The food bar does not go down there, and a player who comes
  back from a match hungry is fed at once. It holds whether or not the lobby is on peaceful.
  `lobby.hunger: true` brings hunger back.

## 2026-11-26: version 1.6.8

Version 1.6.7.1 is tagged and its jar kept; this one is `speedrunimpostor-1.6.8.jar`. Remove
the older jar from `plugins` when you upload it. One restart.

**Two things change by themselves with this version**, on a server that gives each match its
own worlds: the lobby world goes to peaceful, and players in the lobby can no longer hurt each
other. `lobby.peaceful: false` and `lobby.pvp: true` bring back how it was. Match worlds keep
the difficulty they had.

### Added
- **Rules for the lobby only** (the new `lobby` section): peaceful difficulty, no fighting
  between players, a gravity of its own (`lobby.gravity`, for a space lobby) and a rescue for
  whoever falls out of a lobby that hangs in the void (`lobby.void-rescue`). They hold for
  players in the server's own world who are not in a match.
- **Nothing of the lobby goes into a match.** A player taken into a match has the game's own
  gravity and no hat, and the match worlds are made on the difficulty the server's world had
  before it was made peaceful, or on the new `world.difficulty`.
- **A gravity that something else left on a player is put right.** A lobby map's datapack
  that lowers gravity leaves it on the player for good, into every match. The plugin sets it
  back to the game's own, and where something keeps changing it the console says so and names
  the datapacks that are on: such a datapack has to be switched off
  (`datapack disable "file/<name>"`), the plugin cannot stop it.

## 2026-11-25: version 1.6.7.1

Version 1.6.7 is tagged and its jar kept; this one is `speedrunimpostor-1.6.7.1.jar`. Remove
the older jar from `plugins` when you upload it. One restart.

### Changed
- **The console says what became of a pack from the `packs` folder, player by player**:
  loaded, turned down, could not be downloaded (with the address and the port to check), or
  downloaded but not loadable by the game. Until now a pack that did not show up left no
  trace on the server.

## 2026-11-25: version 1.6.7

Version 1.6.6 is tagged and its jar kept; this one is `speedrunimpostor-1.6.7.jar`. Remove
the older jar from `plugins` when you upload it. One restart.

### Added
- **Lobby hats, and a station to pick one at.** With `hats.enabled: true` everyone in the lobby
  world who is not in a match wears a hat, and a right-click on the hat station (a box of
  blocks of your lobby build, `hats.station`) opens a screen with every hat to pick from.
  The list that ships is twelve crewmate hats from a lobby map's resource pack and a frog as
  a stand-in for more to come; `hats.list` takes any item model of a pack, so a new hat is a
  model and one line.
- **A hat cannot be taken off or dropped**: it has the curse of binding, without the shimmer.
- **No hats in a match.** They come off when it starts and are back in the lobby afterwards,
  each player with the one they picked.

## 2026-11-25: version 1.6.6

Version 1.6.5.1 is tagged and its jar kept; this one is `speedrunimpostor-1.6.6.jar`. Remove
the older jar from `plugins` when you upload it. One restart.

### Added
- **Resource packs of your own, without a download link.** Put a pack's `.zip` in the new
  folder `plugins/SpeedrunImpostor/packs` and restart: the plugin's pack server hands it to
  every player together with its own pack. Made for a pack that comes with a lobby map. The
  console lists the packs it found, and says why one was left out (no `pack.mcmeta` at the top
  of the zip, or larger than the 250 MB the game accepts).

## 2026-11-25: version 1.6.5.1

Version 1.6.5 is tagged and its jar kept; this one is `speedrunimpostor-1.6.5.1.jar`. Remove
the older jar from `plugins` when you upload it. One restart.

### Fixed
- **The Sniper's first shot was announced.** Firing the crossbow earned the game's "Ol' Betsy"
  advancement, and the game told everyone who had made it: the Sniper, by name. A Sniper no
  longer earns that one, or any other advancement a crossbow or its bolt can earn (Take Aim,
  Two Birds One Arrow, Arbalistic, Who's the Pillager Now?, Sniper Duel, Bullseye), while the
  match is on.

## 2026-11-25: version 1.6.5

Version 1.6.4 is tagged and its jar kept; this one is `speedrunimpostor-1.6.5.jar`. Remove
the older jar from `plugins` when you upload it. The datapack did not change: one restart.

### Added
- **A screen for the structure compass.** A right-click with the compass opens a small screen
  with an item for each kind of structure in your dimension: a bell for a village, crying
  obsidian for a ruined portal, a boat for a shipwreck, a chest for buried treasure, sandstone
  for a desert temple, a crossbow for an outpost, an eye of ender for the stronghold, gilded
  blackstone for a bastion, nether bricks for a fortress. Click one and the compass is on it.
  The one it is on now glows, and the screen says how far it is. The stronghold is greyed out
  until the blind.
- **Sneak and right-click moves on to the next kind**, as a right-click did before, for when
  the screen is not wanted.
- `structure-compass.menu: false` brings the old right-click back and takes the screen away.
- A line in `structure-compass.targets` can name its own `icon`, as in
  `{name: Village, structure: village, icon: EMERALD}`.

## 2026-11-25: version 1.6.4

Version 1.6.3.1 is tagged and its jar kept; this one is `speedrunimpostor-1.6.4.jar`. Remove
the older jar from `plugins` when you upload it. The datapack changed, so **restart the server
twice**: the first start replaces the datapack, the second one loads it.

### Added
- **The match starts near a stronghold.** The seed type's structure stands 400 to 600 blocks
  from the nearest of the game's strongholds, so the whole run fits in a small world. The
  stronghold is the game's own, where the game put it: eyes of ender and Ninjabrain Bot work
  as in any world. `world.custom-generation.stronghold-distance` sets the two distances;
  `0` starts near the middle of the world as before.
- **A world border round the start and the stronghold.** `world.border-size-chunks` is now
  `64` (1024 blocks) in a new `config.yml`. With the start near a stronghold the border is
  drawn round both, is made wider where they would not fit with 160 blocks to spare, and
  stays up all match. **A `config.yml` you already have keeps its own value**, which was `0`
  (no border) unless you changed it: set it there.
- **A shipwreck or a buried treasure near a stronghold.** Strongholds lie inland, so all
  three of the first ring are tried and the coast may be up to twice the distance out.
- **A lava basin as the very last resort.** On a rock in the sea, where no lake and no pool
  fits, a basin of stone is built on whatever is there, the nearest place first.

### Changed
- **The datapack's village, ruined portal and desert temple can stand anywhere**, not only
  near the middle of the world: the datapack offers a place in every 12 by 12 chunks, and the
  plugin lets the first one through inside the area it has picked.
- **The compass, the hints and the tasks know where the plugin's structure stands** and no
  longer ask the game for it.

### Fixed
- Nothing that was released: but a search for one of the plugin's own structures over a wide
  area would have brought the server to a standstill with the new datapack, and the compass
  made such searches. They are gone.

## 2026-11-25: version 1.6.3.1

The jar is `speedrunimpostor-1.6.3.1.jar`; remove the older one from `plugins`. The datapack
is the same as in 1.6.3, so one restart is enough if 1.6.3 was already running.

### Changed
- **The seed type is shown on screen.** While the match counts down it stands in the middle
  of everyone's screen ("VILLAGE", with "Seed type" under it). Chat still says it when the
  match begins.
- **A village, a ruined portal or a desert temple is no longer right beside the start.** The
  match starts somewhere between beside it and 100 blocks away, a different distance in
  every seed, facing it. `world.custom-generation.structure-distance` sets how far at most;
  `0` is as before. A shipwreck and a buried treasure stay close.

## 2026-11-25: version 1.6.3

Version 1.6.2 is tagged and its jar kept; this one is `speedrunimpostor-1.6.3.jar`. Remove the
older jar from `plugins` when you upload it. The datapack grew, so **restart the server
twice**: the first start replaces the datapack, the second one loads it.

### Added
- **A fortress and a bastion near where you come out in the Nether.** Both are built within
  12 chunks of where a portal made at the start comes out, at least five chunks apart and
  never in the basalt deltas. The seed's own fortresses and bastions are there as well.
  `world.custom-generation.nether-structures: false` leaves them out.
- **They are not swallowed by rock.** Half of the parts of those two that lie inside solid
  netherrack get the rock around them taken away, so that they show from a distance. It
  happens in the background after the match has started. `nether-open: false` leaves it out.

### Changed
- **A shipwreck or a buried treasure in the ice is passed over.** A wreck under an ice sheet
  or a chest under a frozen beach is no start for a run: the next nearest one is taken.
- **A buried treasure that lies deep is brought up.** Under more than four blocks of ground,
  the chest is moved, with what is in it, to two blocks under the ground.
- **When a seed has nothing of the type that was picked**, the match starts at the nearest
  structure of another type, not at whichever came up. It used to be able to pick a desert
  temple four thousand blocks out over a village a few hundred away.
- **A lava pool on a small island.** Where neither a lake nor a pool fits on level ground, a
  pool is dug into uneven ground as a last resort, and more places are tried than before.

### Worth knowing
- The plugin's fortress and bastion are copies of the game's under the plugin's own name, so
  that it can tell them from the seed's. The compass, the tasks and the objectives count
  them. The game's two advancements for entering a fortress and a bastion look for the
  game's own and will most likely not be given in these two.

## 2026-11-25: version 1.6.2

Version 1.6.1.1 is tagged and its jar kept; this one is `speedrunimpostor-1.6.2.jar`. Remove
the older jar from `plugins` when you upload it. The datapack is unchanged: one restart.

### Added
- **Faces on the locator bar.** The bar above the hotbar shows each player's face in place of
  a coloured dot. The plugin makes a second small resource pack from the players' skins and
  sends it along with the HUD pack; the server fetches each skin once from
  `textures.minecraft.net`. `hud.locator-heads: false` turns it off.
- **The face is that of the look.** A Morphling shows the face of the player they copied, and
  Identity Scramble swaps the faces along with the skins.
- **While name tags are hidden**, by the sabotage or by `match.hide-nametags`, everyone is
  the same white dot.

### Changed
- **Ghosts are not on the locator bar**, for anyone.
- **A Wraith out of their body is not on the bar either**; the body they left is. Until now
  the bar showed where the Wraith really was.

### Worth knowing
- When somebody joins whose face the server does not have yet, everyone loads the faces pack
  again, a pause of a second or two. During a match that waits until `/impostor reset`.
- It needs the plugin's own pack server. With `resource-pack.url` set the bar keeps its dots.

## 2026-11-25: version 1.6.1.1

A small one: from here on fixes and adjustments count up the fourth number, and the third
only moves for something new. The jar is `speedrunimpostor-1.6.1.1.jar`; remove the older one
from `plugins`. The datapack is the same as in 1.6.1, so one restart is enough if 1.6.1 was
already running.

### Changed
- **The lava pool looks like one of the game's lava lakes.** It was a tidy oval level with
  the ground. It is now made the way the game makes them: an uneven hollow up to sixteen
  blocks across, lined with stone, holding 50 to 130 blocks of lava. Nothing that burns is
  left within five blocks, so it does not set the woods on fire.

### Fixed
- **A ruined portal's chest could be buried.** The portal sinks into the ground until it
  stands firm and takes its chest with it. The chest is now dug out, three blocks wide up to
  the open air.
- **A ruined portal's chest was sometimes not found at all**, so that it was only given its
  iron when somebody opened it. A piece of the world that was made early, put away and
  fetched again does not list its chests for a moment. The chests are now looked into three
  seconds after the world is made.

## 2026-11-25: version 1.6.1

Version 1.6.0 is tagged and its jar kept; this one is `speedrunimpostor-1.6.1.jar`. Remove the
older jar from `plugins` when you upload it. The datapack changed, so **restart the server
twice** again: the first start replaces the datapack, the second one loads it.

### Changed
- **The chests are checked for iron when the world is made.** Until now the first chest
  anyone opened was given the iron, whatever the others held. Now the structure's chests are
  looked into: a village's, the four of a desert temple, a shipwreck's, the one of a ruined
  portal or a buried treasure. Where one of them has 4 iron ingots nothing is changed; where
  none has, the one with the most is given the rest, in a village a smith's chest first. The
  console says which chest and what it holds.
- **The desert temple is built by the datapack**, like the village and the ruined portal,
  near the middle of the world. It no longer needs a desert, which one seed in three did not
  have within 4000 blocks, and it is no longer thousands of blocks out. It stands on whatever
  land is there, mostly not a desert.
- **The datapack's structures are built in seeds whose middle is open sea too.** That is
  about one seed in three, and they used to fall back to an ordinary structure far away. The
  datapack now offers twelve places within about 500 blocks of the middle, and exactly one,
  the first on land, is built.

### Fixed
- **Iron went into a mineshaft chest under a village.** Chests were told apart by where they
  stand only. They are now told apart by their loot as well.
- **A ruined portal could be picked on the sea floor**, with no land to start on beside it.
  The datapack's portals stand on land only.

## 2026-11-25: version 1.6.0

Version 1.5.1 is tagged and its jar kept; this one is `speedrunimpostor-1.6.0.jar`. Remove the
older jar from `plugins` when you upload it. The datapack grew, so **restart the server
twice** again: the first start replaces the datapack, the second one loads it.

### Added
- **Seed types.** Each match starts next to one of five structures, picked at random:
  **village, shipwreck, buried treasure, ruined portal or desert temple**. Everyone is told
  which when the match begins. The village and the ruined portal are built by the datapack
  near the middle of the world, so every seed has them, and the portal always stands above
  the ground. The other three are the nearest ones the seed has, and the match spawn is moved
  to them; a seed without one in reach gets another type instead.
- **Iron for a bucket and a flint and steel.** The first chest opened in that structure
  holds at least 4 iron ingots. A village without a chest gets a barrel beside its bell.
- **A pool of lava near the start.** One is dug into level ground six chunks from the start,
  never more than eight, with 31 blocks of lava. The start line says within how many blocks.
- **Wood.** Four oaks are planted by the start where hardly a tree stands within 40 blocks:
  on a bare beach, a small island, in a desert.
- **`/impostor seedtype <type>`** picks the seed type of the next match.
- Settings, all under `world.custom-generation`: `seed-types` (the list to pick from), `iron`
  (4), `lava-pools` (1) and `wood` (true).

### Changed
- **`spawn-village` has become `seed-types`.** A `config.yml` that still has
  `spawn-village: false` and no `seed-types` gets no seed type, as before.

### Worth knowing
- A shipwreck, a buried treasure and above all a desert temple can be far from the middle of
  the world, the temple often 3000 blocks or more. The strongholds are where they always are,
  so the way to one is longer or shorter than usual from there.

## 2026-11-25: version 1.5.1

Version 1.5.0 is tagged and its jar kept; this one is `speedrunimpostor-1.5.1.jar`. Remove the
older jar from `plugins` when you upload it. The datapack changed, so **restart the server
twice** again: the first start replaces the datapack, the second one loads it.

### Fixed
- **The village at spawn was missing in some seeds.** Where the village's first building
  came to stand on a river, the village was not built at all, and the match started at an
  ordinary village that could be more than a thousand blocks away. A river counts as ground
  for it now, as it does for the game's own villages once they have started.

### Changed
- **The log says which village the spawn was moved to**, and how far it is from the middle of
  the world: "Spawn village: speedrunimpostor:village_plains at 32, 48, 58 blocks from the
  middle of the world". When it is an ordinary village instead, the line begins with why:
  "the datapack's village could not be built in this seed" or "the datapack is not loaded
  yet".

## 2026-11-25: version 1.5.0

Version 1.4.6 is tagged and its jar kept; this one is `speedrunimpostor-1.5.0.jar`. Remove the
older jar from `plugins` when you upload it. **Restart the server twice this time**: the
first start puts a datapack in `world/datapacks`, the second one loads it. The console says
"restart it once" until that is done.

### Added
- **Custom world generation for match worlds.** The plugin now carries a datapack and
  installs it itself. The server asks the plugin before it builds one of the datapack's
  structures, and the plugin says yes only in a match world made with
  `world.custom-generation.enabled: true`. The lobby never gets them.
- **A village next to where the match starts**, in every seed. The datapack puts one village
  within about 200 blocks of the middle of the world, of the kind that suits the biome, and
  the match spawn is moved to its edge. Where it could not be built, the spawn moves to the
  nearest ordinary village instead. `world.custom-generation.spawn-village: false` leaves it
  out.
- **The plain game stays one setting away.** With `world.custom-generation.enabled: false` a
  match world is exactly what its seed gives, with the spawn where the game puts it. It is
  read when a match world is made: change it and `/impostor reload` between two matches.
- **Your own datapacks.** List a datapack's namespace under
  `world.custom-generation.namespaces` and the structures it adds follow the same switch.
  What a datapack changes about terrain, biomes or the game's own structures cannot be
  switched per match: that applies to every world while the datapack is installed.

## 2026-11-25: version 1.4.6

Version 1.4.5 is tagged and its jar kept; this one is `speedrunimpostor-1.4.6.jar`. Remove the
older jar from `plugins` when you upload it. Nothing to change in `config.yml` or `tasks.yml`.

### Changed
- **One line in chat when tasks change with the dimension.** A minute after a player enters
  another dimension, the tasks they cannot do there are replaced. Each one came with a note
  of its own on screen ("Out of reach from here: ... New task: ..."), all in the same second.
  Now there is one line in chat and nothing on screen: "Tasks refreshed for the Nether: 3
  new." The tablet and the sidebar show the new tasks as before.

## 2026-11-25: version 1.4.5

Version 1.4.4 is tagged and its jar kept; this one is `speedrunimpostor-1.4.5.jar`. Remove the
older jar from `plugins` when you upload it. Nothing to change in `config.yml`.

### Changed
- **The Sniper is shown how to shoot.** In an evening of six matches no Sniper fired a bolt.
  When the crossbow loads, a line in the middle of the screen now says "Crossbow loaded: hold
  it and right-click to shoot" (or just "right-click to shoot" when it is in their hand), with
  the sound of a crossbow that only they hear, and chat explains it once a match. After their
  first shot it is the line above the hotbar again, as before.

## 2026-11-25: version 1.4.4

Version 1.4.3 is tagged and its jar kept; this one is `speedrunimpostor-1.4.4.jar`. Remove the
older jar from `plugins` when you upload it. Nothing to change in `config.yml`.

### Fixed
- **The End's fog stayed after `/impostor reset`.** Players who were in the End with the
  dragon still alive kept its fog in the lobby and into the next match, until they logged in
  again. The fog comes with the dragon's boss bar, and the End was removed before it could
  take the bar off the players who had left. The reset takes it off them now.

## 2026-11-25: version 1.4.3

Version 1.4.2 is tagged and its jar kept; this one is `speedrunimpostor-1.4.3.jar`. Remove the
older jar from `plugins` when you upload it. Nothing to change in `config.yml`. Both fixes come
from reading the server log of an evening of six matches.

### Fixed
- **"The vote was tied" when it was skipped.** With two players level on one vote each and
  eleven votes to skip, the meeting said the vote was tied. It says that now only when the
  players level at the top have at least as many votes as skip has.
- **The server log named the wrong player while a look was borrowed.** A Morphling who killed
  in someone else's shape, and anyone pressing the kill key during Identity Scramble, was
  written to the log under the name they carried at that moment. The log lines about kills,
  the roles and sabotage deaths now carry the player's own name. What players see in the game
  is unchanged.

### Added
- **Two more lines in the server log**, so that a log shows how every role was used:
  "Morphling A looks like B" and "Tracker A tracks B".

## 2026-11-25: version 1.4.2

Version 1.4.1 is tagged and its jar kept; this one is `speedrunimpostor-1.4.2.jar`. Remove the
older jar from `plugins` when you upload it. Nothing to change in `config.yml`.

### Fixed
- **Need for Speed counted a player who was moving as standing still.** It looked at how far
  a player had got from one spot, so going to and fro between two blocks, with or without
  jumping, never counted. It now adds up the way walked: a block and a half over the ground
  within the time allowed is moving, in whatever direction. Jumping on the spot still is not.
- **Sniper! Get Down! shot a player who crouched in a boat.** The crouch key throws a player
  out of a boat, a minecart or a saddle, and from then on the game has them standing although
  they still hold the key and see themselves crouched. Holding the key now counts. Swimming,
  crawling and lying in a bed count as down too.

## 2026-11-25: version 1.4.1

Version 1.4.0 is tagged and its jar kept; this one is `speedrunimpostor-1.4.1.jar`. Remove the
older jar from `plugins` when you upload it.

### Added
- **`meeting.reveal-special-role-on-eject`** (off by default): a vote-out also names the
  player's role. "They were the Impostor (Janitor)." / "They were not the Impostor (Sheriff)."
  A player without a role gets the line as before.

### Unchanged, but worth knowing
- **`meeting.reveal-role-on-eject: false`** already hides whether a voted-out player was an
  impostor: everyone reads "Their role remains a mystery." With it off, the role is not named
  either, whatever the new setting says.

## 2026-11-25: version 1.4.0

Version 1.3.1 is tagged and its jar kept; this one is `speedrunimpostor-1.4.0.jar`. Remove the
older jar from `plugins` when you upload it.

### Added
- **A player waiting to respawn is shown to everyone.** They are looking at the spot they
  will come back to, so the others there see a figure of them standing on it, with their name
  and "Respawning in 12" above it. `checkpoints.show-respawning: false` turns it off.
- **Everyone is told at the start how many impostors there are**, in one line with the roles:
  "This match has 2 impostors. Roles in this match: Janitor, Sheriff, Protector, Jester."
  `match.announce-impostor-count: false` leaves the count out.
- **`/roles`** repeats that line in the middle of a match. `/role`, and "My role" on the
  tablet, end with it too. It is the count the match began with.
- **The Janitor is reminded how to clean up after each kill**, in chat and in the middle of
  the screen: sneak + right-click the body. A right-click without sneaking reports it.
- **More structures on the compass** in the Overworld: Shipwreck, Buried treasure, Desert
  temple and Pillager outpost, beside Village and Ruined portal.

### Changed
- **The compass leaves the stronghold out until the blind**: the moment a player leaves the
  Nether through a portal with the fortress and the bastion objectives done. Everyone is told,
  and every compass turns to it. `structure-compass.stronghold-after-blind: false` has it there
  from the start.
- **A protection lasts 5 minutes** instead of 15 seconds (`roles.protector.seconds`).
- **Need for Speed lasts 15 seconds** instead of a minute.
- **The tablet and the compass can be moved between your own slots while a crafting table, a
  chest or any other screen is open.** They still cannot be put into it, shift-clicked across
  or dropped, and nothing can be crafted out of them.

### On a server that already has a `config.yml`
- The new settings are on without an edit. The changed numbers are not: set
  `roles.protector.seconds: 300` and, under `need-for-speed`, `duration-seconds: 15`.
- A compass list of your own keeps its lines: add the new structures if you want them.
- Indent with spaces. A tab anywhere in `config.yml` makes the server ignore the whole file
  and run on the plugin's defaults.

## 2026-11-24: version 1.3.1

Version 1.3.0 is tagged and its jar kept; this one is `speedrunimpostor-1.3.1.jar`. Remove the
older jar from `plugins` when you upload it.

### Changed
- **Every clue about who is who is now three names.** "At least one of Alice, Bob and Carol is
  NOT an impostor." One of the three is a crewmate picked for it; the other two are anyone
  else alive, an impostor as likely as a crewmate, and which is which is not said.
  - A crew objective no longer clears a player outright ("Bob is NOT the impostor"). The two
    objectives that did so give three names.
  - The list of possible impostors at 100% of the crew meter is gone. A `tasks.yml` that still
    says `suspects` gets three names.
  - The clues at 25%, 50% and 75% (unfound bodies, the impostor's dimension and biome) are
    three names as well. Those clues still exist: write `unfound-bodies`,
    `impostor-dimension` or `impostor-biome` on a line of `milestones` in `tasks.yml` to have
    one back.
- A `tasks.yml` that was never edited is replaced by the new one by itself. An edited one
  keeps its `milestones`: change those lines to `three-names`.
- `tasks.special-reward` is called `three-names`; `exonerate` still works and means the same.

### Removed
- `clues.suspect-share` in `tasks.yml`, which only the list of suspects used.

## 2026-11-24: version 1.3.0

Version 1.2.0 is tagged and its jar kept; this one is `speedrunimpostor-1.3.0.jar`. Remove the
older jar from `plugins` when you upload it.

### Added
- **Five new sabotages.** Those that kill, kill the ordinary way: the player respawns, nobody
  is eliminated. All five hit the impostors too.
  - **Halloween**: a carved pumpkin with Curse of Binding on every head for a minute. Helmets
    are put back afterwards.
  - **Hot Potato**: a potato in everyone's hand. Drop it (Q) within 5 seconds or it blows up.
  - **Sniper! Get Down!**: anyone not crouching 2 seconds after the title is sniped.
  - **Need for Speed**: for a minute, anyone who stands still for 3 seconds explodes.
  - **Tag**: one player is it, and a hit passes it on. Whoever is it after 30 seconds dies.
- **A menu for eliminated impostors.** A left click in the air, or `/sabotage`, opens a book
  with every sabotage in it, each usable one a line to click. A line at the top of their
  screen counts down to the next one and says when it is ready, and a note with a button
  appears in chat each time one becomes ready.

### Changed
- **Sabotages unlock much earlier**: the first after 2:00 instead of 5:00, the last after
  10:00 instead of 20:00. A server that already has a `config.yml` keeps the times in it: change
  the `unlock-seconds` lines, or delete the `sabotage:` section to get the new defaults.
- **An eliminated impostor can sabotage even when no impostor is left alive.**
  `sabotage.ghost-needs-living-impostor: true` brings the old rule back.
- The sabotage menu on the tablet has three narrower cards to a row, to hold thirteen.
- Everyone is told once when sabotages become possible, not at every unlock. The impostors
  are still told about each one.

## 2026-11-24: version 1.2.0

Version 1.1.0 is tagged and its jar kept; this one is `speedrunimpostor-1.2.0.jar`. Remove the
older jar from `plugins` when you upload it.

### Added
- **Protector**, a crew role, in every match. The Protector picks a player, and for 15 seconds
  the next kill aimed at that player fails: an impostor's kill, a Sniper's bolt or a Sheriff's
  shot. The killer's cooldown is spent and the killer is told why. One cast a minute
  (`roles.protector.cooldown-seconds`, `seconds`).
  - Everyone is told "A guardian angel has cast a protection on someone": not who cast it and
    not on whom (`roles.protector.announce`).
  - **An eliminated Protector goes on protecting.** `/ability` lists the living players as
    buttons in chat; while they are watching a player it protects that one.
  - `roles.protector.while-alive: false` makes it a ghost's ability only.
  - The Protector is one of the `roles.crew-roles-per-match` (2): with it, a match has the
    Protector and either the Sheriff or the Tracker.
- **An ability button on the tablet.** A role with something to press (Janitor, Wraith,
  Tracker, Protector) has a button on the tablet's row of objectives, which shows whether it is
  ready. The Tracker and the Protector pick their player from a screen of heads.
- **Sneak + right-click with the tablet** presses that button without opening the tablet.

### Website
- **The plugin has a website**, in `website/`: a wiki with a page for every role, the rules and
  abilities, the guide for server owners and this changelog. The pages about the rules, the
  hosting guide and the changelog are made from `README.md`, `docs/HOSTING.md` and
  `CHANGELOG.md` when the site is built, so they follow every push. See "Website" in the
  README.

### Changed
- **Morph is a role now: the Morphling.** Until now every impostor could morph once
  `morph.enabled` was on. Now only an impostor dealt the Morphling can, like the Janitor or the
  Sniper. `roles.morphling.enabled` switches it (`/impostor roles morphling off`), and
  `morph.enabled` is no longer read: a server that had Morph off gets the Morphling unless it
  switches the role off. The times stay under `morph` in `config.yml`. With `roles.enabled:
  false` nobody morphs.
- `/track` and `/ability` with no name open the screen of heads; the list of names in chat is
  gone.
- The roles' descriptions point at the tablet's button. `/ability` and `/track` still work.

## 2026-11-24: version 1.1.0

The first build with a new version number. Version 1.0.0 is everything below this entry; its
jar is kept, and the new one is called `speedrunimpostor-1.1.0.jar`, so remove the old jar
from `plugins` when you upload it.

### Added
- **Special roles.** Players can be something on top of crewmate or impostor. Everyone is told
  at the start which roles are in the match, never who has them; `/role` repeats your own.
  - **Janitor** (impostor) makes a body disappear, so it is never found or reported.
  - **Sniper** (impostor) carries a crossbow that loads itself when their kill is ready. Its
    bolt kills a crewmate at any distance and can go on to kill a second one behind.
  - **Wraith** (impostor) leaves their body standing and walks unseen for 20 seconds, within
    40 blocks. A kill or the end of the time puts them back in the body.
  - **Underdog** (impostor) has a 20 second kill cooldown once they are the last impostor.
  - **Traitor**: when the impostors are out before minute 25 with at least 4 crewmates
    alive, one crewmate becomes an impostor, once per match.
  - **Sheriff** (crew) can kill. An impostor dies; shooting a crewmate kills the Sheriff.
  - **Tracker** (crew) follows one player with an arrow and a distance at the top of the
    screen (`/track`).
  - **Jester** plays as a crewmate and wins alone if voted out.
- **Roles can be switched on and off**, each one or all of them: `roles` in `config.yml`, or
  `/impostor roles <name|all> <on|off>`.
- **An admin can give a role to try it**: `/impostor role <player> <name>`, for the next
  match or at once in a running one, with every cooldown cleared.
- `/ability` uses what a role can do; `/impostor reveal` shows the roles as well as the sides.

### Changed
- The jar is named after its version (`target/speedrunimpostor-1.1.0.jar`).

## 2026-11-24

After the second evening of matches, from its logs and what the players reported. These are
the last changes of version 1.0.0.

### Changed
- **The discussion beeps before voting opens.** Everyone in the meeting hears a beep on each
  of the last 5 seconds of the discussion, so the vote does not open mid-sentence. A
  `countdown.ogg` in the sounds folder replaces the beep.
- **A kill that does not happen says why.** The impostor hears a low note and reads the
  reason above the hotbar: the cooldown left, a crewmate within reach but not in sight, or
  the distance to the nearest one. The compass no longer writes over that line. Every kill
  and every failed try is also written to the server console (`kill.log-attempts`).

### Fixed
- **The stronghold checkpoint could land in a cave or an ancient city under it.** When the
  finder stood on stairs, a slab or another low block, the safe spot for the checkpoint was
  looked for straight down through the floor, up to 48 blocks. The search now ends at the
  ground, a player on such a block is put on top of it, and a structure's checkpoint is
  always inside the structure. The same search put players back after a meeting, so that is
  fixed too.
- **An impostor could kill from the death screen.** `/eliminate` worked while the impostor
  was dead and had not respawned yet, or was waiting at a checkpoint as a spectator. It is
  refused now until they are back on their feet.
- **Sneak and F pressed at the same moment did not kill.** Pressed together, the two keys
  reach the server with the swap first and the sneak a moment later, so the plugin saw a
  plain hand swap: nothing happened and the item in hand went to the off hand. Only holding
  sneak first and then tapping F worked. Both orders work now, and the item stays in hand.
- **A player asleep in a bed was left in the lobby when the match started.** The server
  wakes a sleeping player instead of moving them. Every teleport the plugin makes (match
  start, meetings, checkpoints, sabotages) now wakes the player first, and tries once more
  if the server still refuses.

## 2026-11-23

After the first evening of matches with a full lobby (ten to twelve players, two or three
impostors).

### Added
- **Ghost tasks.** An eliminated crewmate holds two tasks made for a ghost: watch over living
  players, fly into a block (a diamond ore, a spawner, lava), visit a structure. Each one
  counts half a task on the crew meter, so the dead keep helping the living towards the
  clues and items it pays. They are shown above the ghost's hotbar (`ghosts` in `tasks.yml`).
- **Eliminated impostors keep sabotaging.** In a match with two or three impostors, one who
  is out can still trigger sabotages with `/sabotage` while another impostor is alive, on a
  cooldown of their own that is shorter than the living impostors' and not shared with them
  (`sabotage.ghost-sabotage`, `sabotage.ghost-cooldown-seconds`: 75).
- **The crew can win by removing the impostors.** With
  `match.crew-wins-when-impostors-gone: true` the match ends with a crew win as the meeting
  closes that voted out the last impostor, and also when the last impostor is removed for
  staying disconnected. It is off by default: then the run goes on to the dragon, as before.
  A match that never had an impostor is not ended by it.
- **The crew meter pays items.** At 25, 50, 75 and 100% everyone still playing gets
  something as well as the clue: 2 ender pearls, a fire resistance potion and 4 obsidian, an
  eye of ender, 2 golden apples and 2 beds (`milestone-rewards` in `tasks.yml`). The tablet's
  crew row lists them.

### Changed
- **A blind comes out on the surface.** A portal the game builds for a player leaving the
  Nether was put at the free spot nearest to the height they left at, which is usually a
  cave. During a match the plugin now picks the spot: inside the stronghold when that has
  room for a portal within 16 blocks, otherwise on level ground on the surface, and on the
  game's obsidian platform where there is no level ground, as over open water
  (`world.surface-portals`, on by default). A portal that already stands nearby is used as
  before.
- **Task rewards are what the run is short of.** Obsidian, a flint and steel, gold, ender
  pearls, blaze rods, eyes of ender, beds and fire resistance take most of the lines that were
  torches, bread and iron armor; enchanted gear and the enchanted golden apple are still
  there for hard and extreme tasks. The README has the table.
- **The crew meter is full at 5 tasks for each crewmate** instead of 8
  (`goal-per-crewmate`). Crews finished about two tasks per crewmate in a whole match, so the
  upper half of the meter was never reached.
- An edited `tasks.yml` keeps its own rewards and goal; only the parts it leaves out follow
  the plugin.

### Fixed
- **The Nether checkpoint was missing when an impostor went in first.** Crew objectives were
  only completed by crewmates. When the first players through the portal were impostors, the
  objective stayed open, so there was no checkpoint and the tablet could not take anyone
  there, and the open objective also told the crew what those players were. Any living
  player completes an objective now.
- **A ghost's advancements are not announced.** A ghost following a player into the Nether
  earned "We Need to Go Deeper" too, which read as if the crew had got there.
- **Ninjabrain Bot ignored eye throws in match worlds.** It reads the dimension from how the
  world's name in the F3+C text ends (`overworld`, `the_nether`, `the_end`), and a match
  overworld was called `sri_match_<id>`. The three worlds are now named
  `sri_match_<id>_overworld`, `_the_nether` and `_the_end`.

## 2026-11-22

### Added
- **The impostor role goes round.** The pick is still by chance, but a player who has been
  the impostor more often than the others is less likely to be picked again
  (`match.impostor-repeat-weight`, 0.35). With five players over ten matches, somebody getting
  the role four times or more drops from 56% of sessions to 4%. `/impostor picks` shows the
  tally between matches and `/impostor picks reset` clears it; it also starts again when the
  server restarts.
- **Blindness after a meeting.** Every living player is blind for 5 seconds when a meeting
  puts them back, so nobody can watch where the others go
  (`meeting.blindness-after-seconds`, `meeting.blind-impostors`).
- **Structure compass** (off by default). An enchanted-looking compass for every player whose
  needle points to the nearest structure of one kind, in the Nether too. Holding it shows the
  kind and the distance; a right-click moves on to the next kind (Village, Ruined portal,
  Stronghold in the overworld; Bastion, Fortress in the Nether). Turn it on with
  `structure-compass.enabled: true`; the kinds are a list in the config.
- **The blind checkpoint.** Once the fortress and bastion objectives are both done, the first
  player to leave the Nether through a portal moves the checkpoint to where they come out in
  the overworld (`checkpoints.blind`).
- **Vote to skip the discussion.** A living player can say they are ready to vote with the
  `[Skip to voting]` button in chat, the right-hand button on the tablet, or `/ready`. The
  meeting bar counts them without names ("Ready to vote 2/3"), and voting opens at once when
  more than half of the living players are ready (`meeting.skip-discussion`: `majority`,
  `all` or `off`).
- **Lobbies of up to 15.** The drawn ballot now holds 15 names: from 13 names on, the cards
  are three to a row and show the name without the head (it used to fall back to the plain
  grid of heads). A match with 15 players and two impostors was run through with bots; the
  README has a "Lobby size" section with the settings to look at, `match.impostor-count`
  first. Players download the resource pack again once, because one texture changed.

### Changed
- **The "Alive" count no longer gives a kill away.** A kill only lowers it once a living
  crewmate comes within 8 blocks of the body (`kill.body-found-range`) or a meeting starts.
  The impostor being near does not count. `hud.alive-count` chooses between `found` (the new
  default), `meeting` and `instant` (how it was). It replaces `hud.hide-unreported-deaths`;
  a config that still has that set to `true` gets `meeting`.
- `/impostor status` shows an admin who is still playing the same count as their screen, not
  the true one.

### Fixed
- **Voice chat during the respawn wait.** A player waiting to respawn is a spectator for that
  time, and a proximity voice mod let them talk with eliminated players. Waiting players and
  the eliminated are now hidden from each other for the length of the wait, which is what the
  voice mod goes by.

### Changed (later the same day): tasks and clues reworked
- **About 80 personal tasks instead of 19**, in four difficulties. New kinds: shear sheep,
  ride a strider or a horse, trade with a villager, breed animals, throw an ender pearl a
  given distance. Among the new ones: collect 24 planks, collect 10 obsidian, kill a creeper,
  kill a piglin brute, collect gilded blackstone, craft a golden apple.
- **Tasks rotate.** Every player holds three at a time. Finishing one deals the next, a task
  for another dimension is replaced after 60 seconds there, and a click on the tablet swaps
  one you do not want (every 90 seconds).
- **Tasks fit where you are.** You are only dealt tasks for your dimension, tasks that need a
  mob only while one is within 64 blocks (sheep, a villager, a strider), and tasks such as
  killing blazes only once the crew has found the fortress.
- **Rewards by difficulty.** Easy tasks pay food, arrows or ingots; medium ones iron armor, a
  bow with arrows or a potion; hard ones enchanted weapons and armor or golden apples;
  extreme ones an enchanted golden apple or enchanted diamond gear.
- **The crew meter is a goal, not a list.** It is full at 8 finished tasks for each crewmate
  (it was 3), so the clues take longer to earn.
- **Softer clues.** The clue about the letters or the length of the impostor's name is gone.
  The clues are now the number of bodies nobody has found yet (25%, it replaces the sabotage
  count), the impostor's dimension (50%), their biome (75%) and a list of suspects (100%)
  that names 70% of the living players instead of three.
- **Intel on the screen instead of in chat.** Clues, cleared players, the pointer to the
  next structure and the note about your next task appear as a line near the top of the
  screen for a few seconds and no longer go into chat (`hud.notices`, `hud.notice-seconds`).
  An objective and its reward are one chat line instead of two.
- **Intel log.** Everything the crew has learned in a match can be read again as a book:
  click the crew tasks row on the tablet, or `/intel`.
- **`tasks.yml`.** The personal tasks, their rewards and the clues moved out of `config.yml`
  into a file of their own, which updates itself as long as nobody has edited it. The old
  `tasks.per-stage`, `tasks.rewards`, `tasks.milestones`, `tasks.pool` and
  `clues.major-suspect-count` in a `config.yml` are no longer read. The crew objectives stay
  in `config.yml`.

### Known limits
- The voice chat fix is tested by what each player's game is sent, and rests on reading the
  Simple Voice Chat source for 26.3. It has not been tried with the mod running. Voice groups
  are not affected by it: players in the same group can always talk.
- The structure compass points at where the game's `/locate` puts a structure, which is its
  first chunk and not always its middle.

## 2026-11-20

### Added
- **Sound effects.** The resource pack plays the server owner's own sound files for the role
  reveal, a kill, an emergency meeting, a sabotage, a finished task, victory and defeat.
  Files go in `plugins/SpeedrunImpostor/sounds`; the plugin ships no audio. Players without
  the pack, and moments without a file, get the usual Minecraft sounds.
- **Morph** (off by default). The impostor picks a living player from a head button on the
  tablet or with `/morph <player>` and wears that player's skin and name tag for 30 seconds.
  It unlocks at 5:00 and has a 3-minute cooldown. It ends on its timer, on a second click, at
  any meeting, and when the impostor is eliminated or leaves. Turn it on with
  `morph.enabled: true`.
- **Hidden Names sabotage.** Nobody can see anybody's name tag for 45 seconds. Unlocks at
  8:00.
- **Identity Scramble sabotage** (off by default). Every living player wears another one's
  skin and name for 30 seconds. Unlocks at 18:00. Turn it on with
  `sabotage.abilities.scramble.enabled: true`.
- **Advancement reset.** Every player's advancements are taken back when a match starts
  (`match.reset-advancements`).
- **Docs.** A hosting guide (`docs/HOSTING.md`) and a guide to the code
  (`docs/ARCHITECTURE.md`); the README was reorganised around them.

### Changed
- The checkpoint button is always on the tablet. It used to appear only with keep-inventory
  off, so with it on the only way to reach the checkpoint was to die.
- The checkpoint button's cooldown is 2 minutes (was 5).
- The sabotage menu is drawn as cards with one shared status line, and holds eight abilities.
- The end-of-match sound is per side: winners hear victory, losers hear defeat.
- New defaults, for servers whose `config.yml` does not set these:

  | Setting | Was | Now |
  |---|---|---|
  | `match.keep-inventory` | `false` | `true` |
  | `checkpoints.respawn-countdown-seconds` | `5` | `30` |
  | `kill.cooldown-seconds` | `300` | `45` |
  | `sabotage.cooldown-seconds` | `300` | `120` |

### Known limits
- While a morph lasts, two players on the server carry the same name. spark, the profiler
  bundled with Paper, logs one "Multiple entries with same key" error and stops recording
  ping until the next restart.
- A disguise makes each affected player's own game redraw them when it starts and ends, which
  closes any chest or inventory they have open.
- Skins need a server in online mode.

## 2026-11-19

### Added
- **Fresh world every match:** a new Overworld, Nether and End each game, deleted afterwards.
- **Seed list:** `/impostor seed add | remove | list | next`, played in order or at random.
- **Piglin trades:** a fixed table in the config matching Java 1.16.1 odds.
  `/impostor trades` shows the odds; `/impostor trades reset` restores the default table.
- **Personal emergency meeting:** one call per player from a bell on the tablet, with a
  confirm screen.
- **Rewards:** a small item for each finished personal task, and an item for every living
  player on each crew objective.
- **Direction hints:** entering the Nether announces which way the nearest bastion is; the
  bastion points to the fortress and the fortress to the bastion.
- **Rust sabotage:** removes everyone's iron.
- **Spawner Lockdown sabotage:** blaze spawners produce nothing for 5 minutes.
- **Checkpoints:** the respawn point moves to each completed objective (Nether portal,
  bastion, fortress, stronghold) and to the End portal. Anyone who dies respawns there.
- **Respawn wait:** with keep-inventory on, a player who dies waits as a spectator with a
  countdown before playing on.
- **Checkpoint button:** a compass on the tablet teleports to the current checkpoint, on a
  cooldown.
- **Body highlight:** players within 8 blocks see a body outlined through blocks, with a
  "Right-click to report" label (`kill.body-highlight-range`).
- **Spectators at meetings:** eliminated players are teleported into the meeting room and put
  back afterwards.
- **Spectator teleport:** `/spectate` lists the living players as clickable names;
  `/spectate <name>` jumps to one.
- **Optional world border** (off by default), removed when the first eye of ender is crafted.
- **Optional keep-inventory.**
- **Seed finder:** a separate tool (`find-seeds.bat`, `tools/seedfinder`) that searches for
  seeds with structure iron near spawn, a bastion near the portal exit and a fortress near
  the bastion. It is not installed on the game server.

### Changed
- Crew objectives clear an innocent player twice per match (the 2nd and 4th completed), not
  all four times.
- Earthquake also gives Slowness and Weakness.
- Emergency meetings are per player by default; the shared pool of three is still available
  in the config.

### Fixed
- Players who died without a bed no longer respawn on the meeting platform and get stuck.
- A match no longer ends when everyone disconnects at once. It pauses with the clock stopped
  and is abandoned only after 10 minutes empty.
- The spawn area is loaded before players are teleported in, to cut lag at the start.
- Bodies no longer lie inside walls or hang off ledges, and the right-click area covers the
  whole body.
- Potion effects no longer run down during meetings.

## 2026-11-17 and 2026-11-18

- **First version:** roles, kills, bodies and reports, meetings with voting, ghosts, the
  match clock and win conditions, Blackout, Earthquake, Chaos and Resource Crisis.
- **Resource pack and HUD:** the plugin builds and serves its own pack, with a compact strip
  at the top of the screen for the clock, role and progress.
- **Tablet:** an item every player carries that opens drawn menus for tasks, sabotages and
  voting.
- **Speedrun tasks:** personal tasks and shared crew objectives along the route of a run.
- **Local test server:** `start-server.bat` builds the plugin and starts a server to try it
  on.
