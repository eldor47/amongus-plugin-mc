# SpeedrunImpostor

A Paper plugin for the "Minecraft Speedrunners, But 1 Is an Impostor" game mode: a group
cooperates to kill the Ender Dragon inside a time limit while one secretly assigned player
eliminates crewmates at close range, triggers sabotages and lies through the meetings.

- **Server:** Paper 26.3 (built against `paper-api 26.3.build.253-stable`)
- **Java:** 25
- **Dependencies:** none
- **License:** [GPL-3.0](LICENSE)

## Where to start

| You want to | Read |
|---|---|
| Put it on a server and run a match | [Hosting guide](docs/HOSTING.md) |
| Know the rules and what each role can do | [How it plays](#how-it-plays) |
| Look up a command or a setting | [Commands](#commands), [Settings worth knowing](#settings-worth-knowing), and the comments in [`config.yml`](src/main/resources/config.yml) |
| Change the code | [How the code is organised](docs/ARCHITECTURE.md) |
| See what changed and when | [Changelog](CHANGELOG.md) |
| Change the website | [Website](#website) |

Contents of this page:
[Build and install](#build-and-install) ·
[Running a match](#running-a-match) ·
[How it plays](#how-it-plays) ·
[Sabotages](#sabotages) ·
[Morph](#morph) ·
[Commands](#commands) ·
[Tasks](#tasks) ·
[Tablet and menus](#tablet-and-menus) ·
[HUD and resource pack](#hud-and-resource-pack) ·
[Emergency meetings](#emergency-meetings) ·
[Checkpoints](#checkpoints) ·
[Structure compass](#structure-compass) ·
[Meeting room and emergency button](#meeting-room-and-emergency-button) ·
[Lobby](#lobby) ·
[Lobby hats](#lobby-hats) ·
[Lobby courses](#lobby-courses) ·
[Piglin trades](#piglin-trades) ·
[Settings worth knowing](#settings-worth-knowing) ·
[The game room](#the-game-room) ·
[Things the plugin cannot enforce](#things-the-plugin-cannot-enforce) ·
[Website](#website) ·
[License](#license)

## Build and install

```
mvn clean package
```

Copy `target/speedrunimpostor-<version>.jar` into the server's `plugins/` folder and start
the server. The jar carries its version in its name, so an older one stays what it was:
remove the old jar from `plugins/` when you put a new one in, or the server finds the plugin
twice. `releases/` on the build machine keeps the jars of earlier versions.
`plugins/SpeedrunImpostor/config.yml` is created on first start; every number in the game
design (timers, cooldowns, ranges, counts) lives there.

## Running a match

1. Everyone who is not in **spectator mode** plays: survival, adventure and creative alike
   (a match is played in survival, and afterwards a player has the game mode of before again).
   Anyone in spectator mode is an observer (camera accounts, admins) and is left alone. With
   the [game room](#the-game-room) on it is whoever stands in that room, and everyone else
   stays in the lobby.
2. `/impostor start` - a new world is generated for the match (a few seconds), players are
   healed, cleared and gathered at its spawn, and after a short countdown each one is
   privately told their role.
3. The match ends on its own when a win condition is met, or with `/impostor stop`. Players
   stay in the match world afterwards so they can look around.
4. `/impostor reset` returns everyone to the lobby in survival and deletes the match world.
   Starting the next match does this automatically, and so does the
   [game room](#the-game-room), half a minute after a match.

### Who is the impostor

The impostor is picked by chance, but the role goes round. Each time a player has already been
the impostor more often than the least-picked player in the match, their chance of the next
pick is multiplied by `match.impostor-repeat-weight` (0.35). Everyone stays possible in every
match, so nobody can rule a player out, but long runs of the same impostor stop happening.

With five players over ten matches:

| | Plain chance (`1.0`) | Default (`0.35`) |
|---|---|---|
| Somebody is the impostor 4 times or more | 56% of sessions | 4% |
| Somebody is the impostor 5 times or more | 16% | under 0.1% |
| The same impostor twice in a row | 1.8 times | once |

- `/impostor picks` shows how often each player has had the role, and `/impostor picks reset`
  clears it. It is hidden while a match is running, because it would give the impostor away.
- The count starts again when the server restarts.
- A player who joins a group that has already played, or comes back from a break, starts level
  with the others, so they are not the obvious next pick.
- A player made impostor with `/impostor assign` counts as having had a turn. Test matches
  with one or two players are not counted.
- `0` is a strict round: nobody is the impostor again until everyone has been. Towards the end
  of each round the players can work out who is left, so use it only if that is what you want.

### Lobby size

The plugin has no upper limit on players; `match.min-players` (4) is the only rule. It has
been run with 15: the start, two impostors, meetings and votes. The crew's task goal, the
seats at a meeting and the majority that skips a discussion all go by the number of players,
so they need no setting.

For a big lobby, look at these:

| Setting | Default | With about ten players or more |
|---|---|---|
| `match.impostors-by-players` | `"8=2, 14=3"` | Does it for you: from 8 players on a match has two impostors, from 14 on three, and a smaller one has `match.impostor-count` (1). One impostor cannot thin out fourteen crewmates in 40 minutes. The impostors are told who the others are, and they win as soon as the crew no longer outnumbers them. Voting one out does not end the match. Write your own steps, or `""` for `impostor-count` whatever the size. |
| `meeting.voting-seconds` | `20` | `30` or more: there are more names to read. |
| `meeting.calls-per-player` | `1` | Every player has an emergency meeting, so fifteen players have fifteen. `0` shares `meeting.emergency-meetings` (3) between all of them instead. |
| `max-players` in `server.properties` | `20` | Not a plugin setting: the server, and the plan of a rented host, must allow that many. |

### Worlds and seeds

Every match is played in its own overworld, Nether and End, generated when the match starts
and deleted when the next one starts, on `/impostor reset`, or at the next server start.
The server's normal world is only the lobby. Portals inside a match world lead to that
match's own Nether and End, and a player without a bed respawns at the match world's spawn.

Seeds come from `world.seeds` in `config.yml`. They are played in order and the list starts
again after the last one; `world.seed-order: random` picks any of them instead. With an
empty list every match gets a random seed.

| Command | What it does |
|---|---|
| `/impostor seed` | Current match seed, the next one, and the list |
| `/impostor seed add <seed>` | Add a seed to the list |
| `/impostor seed remove <seed or #position>` | Remove one |
| `/impostor seed next <seed>` | Use this seed for the next match only, then carry on with the list |

**Voting for a new seed.** In the first five minutes of a match any living player can call a
vote with `/seedvote` or with the **New seed?** tile on the tablet (the wheat seeds): a bad
spawn, no village, nothing but ocean. The tile is there for those five minutes and while a
vote is on; a click on it during a vote votes for it, and a second click turns that around. Everyone alive has one
minute, and votes with a click on **[Yes]** or **[No]** in the chat, or with `/seedvote yes`
and `/seedvote no`. A bar at the top of the screen shows how many have agreed and how long
is left.

- **More than half of the living must agree**: 4 of 6, 3 of 5, 3 of 4. Whoever does not vote
  counts as against. The player who called it has voted yes.
- **It is over as soon as it is decided**: the moment enough have agreed, or the moment so
  many are against that it cannot pass.
- **When it passes, the match starts again in a new world** with the next seed, as
  `/impostor start` would. **Everyone keeps their role**: the impostor is the impostor, and
  nothing is said about who was what. Players who had died are alive again.
- Each player can call one vote in a match. `seed-vote` in `config.yml` has the five minutes
  (`window-seconds`, 0 = at any time), the minute (`vote-seconds`) and the switch.

The seed of each match is written to the server console when its world is generated.
Game rules you changed in the lobby world do not carry over to match worlds; difficulty does.

Set `world.fresh-each-match: false` to play in the server's own world instead, as earlier
versions did. Seeds are then not used.

### World border

`world.border-size-chunks` puts a square world border on the match world, to keep it small
and the players near each other. The number is the full width: `64` (the default) means 1024
blocks across. `0` means no border. The Nether gets a border of the same width over the same
spot, which covers eight times the distance.

**With the match starting near a stronghold** (see [Custom world generation](#custom-world-generation),
the default) the border is drawn round the start and the stronghold together: its middle is
halfway between them, and it is made wider than the setting where the two would not fit
with 160 blocks to spare, which the console notes. It stays up for the whole match. Everything
the run needs is inside it.

**Without that**, the border is centred on spawn, and no stronghold is ever inside it: every
stronghold is at least about 1300 blocks from the middle of the world. With
`world.border-opens-for-stronghold: true` (the default) the border then disappears in both
dimensions the moment the first eye of ender is crafted, and everyone is told. Until then
the fortress and the bastion have to be inside the Nether border.

The border needs `fresh-each-match`; in the server's own world use `/worldborder` yourself.

### Inverted Realms (optional)

Minecraft 26.3 only. Inverted World Mode keeps the Overworld and Nether terrain shapes, but
swaps their natural blocks, fluids, biomes, mobs and many structures. The starting realm has
Nether materials, fungus groves, open netherrack plains, scattered fires, lava, bastions and
fortresses, without the earlier extra water and iron deposits. The second realm contains
Overworld materials, ores, water, waterlogged and shoreline oaks, brighter cavern lighting,
cave springs and original dry cavern villages with beds, crops and villagers. Strongholds
generate there. Eyes of Ender find the relocated strongholds there; the End stays
normal. This does **not** reverse player gravity, camera or controls.

Enable or disable it between matches in **/impostor settings → World → Inverted World Mode**,
or use `/impostor inverted on`, `/impostor inverted off` and `/impostor inverted status`.
The setting is off by default, needs `world.fresh-each-match: true`, and applies only to newly
created match worlds. The lobby, existing chunks and normal matches do not use inverted
world-generation settings. The bundled datapack must be loaded at startup: after first
installing this update, restart once after the plugin extracts it. No client mods are needed.

When the mode is on, the plugin automatically bypasses its custom generation (starting seed
types, extra portal-side fortress/bastion, landscaping and extra iron), including the separate
extra lava pools setting. Natural inverted structures still generate. The saved custom-generation
settings are not modified and apply again when the mode is off.
The plugin selects a safe fungus-bearing start and, if a match border is enabled, widens
it to cover the closest essential structures in both realms (or leaves it open if they
cannot be located). Built-in task stages, compass choices and the blind checkpoint follow
the inverted route. Custom task definitions keep their configured stages. See
[implementation and smoke test notes](docs/INVERTED_REALMS.md).

### Custom world generation

Match worlds can be more than what their seed gives. Every match gets a **seed type**: a
structure to start next to that gets the run into the Nether, the way speedrunners pick their
seeds. With it come the iron for a bucket and a flint and steel, a pool of lava, and wood.

- **The plain game is one setting away.** `world.custom-generation.enabled: false` makes
  every normal match world exactly what its seed gives in the plain game, block for block, with the
  spawn where the game puts it. The setting is read when a match world is made, so it can be
  changed between two matches with `/impostor reload`: no restart.
- **It takes one restart to begin with.** The plugin carries a datapack and puts it in the
  server's `world/datapacks` folder, as `speedrunimpostor`. A server reads datapacks only
  when it starts, so after the plugin is installed, or updated to a version with a newer
  datapack, the server has to be restarted once more. The console says so, and so does
  `/impostor start`. Until then match worlds are plain ones.
- **Seed types.** One is picked at random for each match from
  `world.custom-generation.seed-types` and the match spawn is moved to its structure. While
  the match counts down the type stands in the middle of everyone's screen, and when it
  begins chat says it once more: "Seed type: Shipwreck. A lava pool is within 100 blocks."

  | Seed type | Where it comes from | Where the match starts |
  |---|---|---|
  | `village` | The datapack builds one within about 500 blocks of the middle of the world, of the kind that suits the biome | Between its edge and 100 blocks away, facing it |
  | `ruined-portal` | The datapack builds one there too, always above the ground | Between 10 and 100 blocks away, facing it |
  | `desert-temple` | The datapack builds one there too, on whatever land is there: mostly not a desert | Between 20 and 100 blocks away, facing it |
  | `shipwreck` | The nearest one the seed has, on a beach or in the sea close to land | On the nearest land, at most 90 blocks from it |
  | `buried-treasure` | The nearest one the seed has | A few blocks from the chest; the start line says within how many |

  For the first three the datapack offers a place in every 12 by 12 chunks of the world,
  and exactly one is built: the first on land inside the area the plugin has picked for the
  start. A shipwreck and a buried treasure are where the seed has them. One in the ice is
  passed over, a wreck under an ice sheet or a chest under a frozen beach, and the next
  nearest is taken. Where a type has nothing to offer, the match starts at the nearest
  structure of another type from the list; the console says which.
- **Near a stronghold.** The game's strongholds are 1300 to 2800 blocks from the middle of
  the world. With `stronghold-distance: [400, 600]` (the default) the match starts where its
  structure is that far from the nearest of them, so the whole run, start, Nether and
  stronghold, fits inside a [world border](#world-border). **The stronghold is the game's
  own and stands where the game put it**: nothing is moved or built for it, so eyes of ender
  and Ninjabrain Bot work exactly as in any world. A shipwreck or a buried treasure needs a
  coast, and strongholds lie inland: for those all three strongholds of the first ring are
  tried, and the coast may be up to twice the distance out, with the border made wider to
  fit. `stronghold-distance: 0` starts the match near the middle of the world instead, with
  the strongholds far away, as it was.
  `/impostor seedtype <type>` picks the type for the next match; `seed-types: []` leaves the
  spawn where the seed puts it. For the three the datapack builds, how far the match starts
  from the structure is different in every seed, up to `structure-distance` blocks (100): it
  is there to be found, not to be stood in. `structure-distance: 0` starts right beside it.
- **Iron.** One chest of the structure holds at least `iron` ingots (4: three for a bucket,
  one for a flint and steel). The structure's chests are looked into when the world is made:
  a village's, the four of a desert temple, a shipwreck's, the one of a ruined portal or a
  buried treasure. Where one of them has the iron, nothing is changed. Where none has, the
  one with the most is given the rest, in a village a smith's chest before another, and the
  console says which chest. A village without any chest gets a barrel beside its bell. A
  mineshaft that runs under the structure is not counted: its chests are not the structure's.
  A ruined portal often sinks into the ground and takes its chest with it: that chest is dug
  out, three blocks wide up to the open air, so that it can be seen and opened. A buried
  treasure under more than four blocks of ground is brought up to two blocks under it.
- **A lava lake.** `lava-pools` of them (1) are made in level ground near the start: six
  chunks out where there is room, never more than eight, closer on a small island. It is
  shaped the way the game shapes its own lava lakes: an uneven hollow up to sixteen blocks
  across, lined with stone, with 50 to 130 blocks of lava. Unlike the game's, it does not set
  the woods on fire: nothing that burns is left within five blocks of it. Where no lake fits,
  a plain pool with a stone rim is dug instead, and the console says so. **A match with no
  seed type** (`seed-types: []`, or none found near the start) gets the lake too, around the
  spawn the seed gives, and chat says "A lava pool is within 100 blocks." So does a match with
  custom generation switched off, unless `lava-pools-when-off: false`: then the lake is the
  only thing added to an otherwise plain world.
- **Wood.** Where hardly a tree stands within 40 blocks of the start, on a bare beach, a
  small island or in a desert, four oaks are planted by it. `wood: false` leaves that out.
- **The Nether.** A fortress and a bastion are built within 12 chunks of where a portal made
  at the start comes out, which is the start divided by eight (`nether-structures`). The
  datapack offers a place every few chunks there, nowhere in the basalt deltas, and the
  plugin lets one of each be built, at least five chunks apart. The fortresses and bastions
  the seed has anyway are there as well. The console says where both are.
- **Not swallowed by rock.** The game builds those two where they fall, and much of one can
  lie inside solid netherrack. Half of the parts that lie under rock get the rock around
  them taken away, four blocks of room, so that the structure shows from a distance
  (`nether-open`). It is done in the background once the match has started, and never next
  to lava or below the lava sea.
- **Only match worlds.** The lobby never gets these structures, and neither does a match
  made with the setting off. It needs `fresh-each-match`.
- **Your own datapacks.** Put a datapack in `world/datapacks` as usual and list its namespace
  under `world.custom-generation.namespaces`. The **structures** it adds are then built in
  match worlds while custom generation is on, and nowhere else. That switch only reaches
  structures. Whatever else a datapack changes, the terrain, the biomes, how far apart the
  game's own structures are, applies to every world on the server for as long as the
  datapack is installed, plain matches included.

The structure compass and the tasks about villages and ruined portals count the datapack's
as such.

### Portals out of the Nether

When a player leaves the Nether where no portal stands yet, as on a blind, the game builds a
new one at the free spot nearest to the height they left at, which is usually a cave. With
`world.surface-portals: true` (the default) the plugin picks the spot during a match:

- **In the stronghold**, when the stronghold has room for a portal within 16 blocks of where
  the blind comes out. Its corridors, cells and stairs are too low, so that means one of the
  larger rooms: a crossing, the library, the portal room.
- **On the surface** otherwise: the nearest level ground under open sky within 16 blocks.
- **On the game's obsidian platform** when there is no level ground within 16 blocks, as
  over open water. The game builds that at height 70 or above, so over the sea it floats a
  few blocks above the water.

A portal that already stands within reach is still the one the player comes out of, wherever
it is. `false` gives the game's own rule back.

### Finding seeds

`find-seeds.bat` looks for seeds that suit the game: iron from a structure near spawn, a
bastion close to where a portal built at spawn comes out, and a fortress close to that bastion.

```
find-seeds.bat            search until 10 seeds are found
find-seeds.bat 25         search until 25 are found
```

It runs a small Paper server of its own in `tools\seedfinder\server` (port 25597, nobody can
join), so it never touches the test server or the one you play on. The results are written to
`found-seeds.txt` next to the script, best first, with the lines to paste into `world.seeds`.
Seeds from earlier runs stay in the list. Type `stop` in its window to end early.

How it works: the positions where the game tries to place structures follow from the seed by
plain arithmetic, so thousands of seeds a second can be ruled out without generating
anything. Each seed that survives is then built as a real world, where the game itself says
whether the structures generated (that depends on the biome), where the spawn is, and what is
in the chests. The chest contents are fixed by the seed, so the iron listed is what players
will find. A village's iron golem counts as 3 iron.

What counts as a good seed is set in `tools\seedfinder\server\plugins\SeedFinder\config.yml`
(created on the first run):

| Setting | Default | Meaning |
|---|---|---|
| `iron.structures` | village, shipwreck, abandoned_camp | Also possible: `ruined_portal`, `desert_pyramid` |
| `iron.max-distance` | `200` | Blocks from spawn to the structure |
| `iron.min-iron` | `4` | Iron those structures must hold between them |
| `iron.count-golems` | `true` | Count each village golem as 3 iron |
| `nether.bastion-max-distance` | `128` | Blocks from the portal exit to the bastion |
| `nether.fortress-max-distance` | `160` | Blocks from the bastion to the fortress (10 chunks) |
| `lava.required` | `false` | Only keep seeds with a surface lava pool within `lava.radius` (96) of spawn |

Tighter limits take longer; a required lava pool roughly doubles the time. To look at one
seed, for example one from a website, start the search server and type
`seedfinder check <seed>` in its console: it prints the same report and says which limits the
seed misses.

With a world border, check the listed bastion and fortress against it: a 30-chunk border
reaches 240 blocks from the portal exit in the Nether.

The finder is a separate plugin (`tools\seedfinder`). Do not install it on the server people
play on: it creates and deletes two worlds for every seed it tries.

### Testing alone

`/impostor start force` ignores the minimum player count. With fewer than three players the
match runs in test mode: the "last crewmate" rule is switched off so it does not end
instantly. `/impostor assign <you> impostor` before starting makes you the impostor.

`/impostor sabotage <blackout|rust|names|earthquake|lockdown|chaos|scramble|crisis>` triggers a sabotage immediately during a
match, whatever your role. It hits every living player, yourself included, and does not use
up the impostor's cooldown.

### Local test server

`start-server.bat` (double-click it) rebuilds the plugin, copies the jar into
`test-server\plugins`, and starts a Paper 26.3 server on port 25565. Join at `localhost` and
type `stop` in the server window to shut it down.

| Script | What it does |
|---|---|
| `start-server.bat` | Build, install, start |
| `start-server.bat nobuild` | Start with the jar that is already installed |
| `start-server-new-world.bat` | Same as the first, but deletes the world first (asks before deleting) |

The server runs in online mode, so each tester needs their own Minecraft account. If
`test-server\paper.jar` is missing the script downloads it again and checks its checksum.

## How it plays

| | Crewmates | Impostor |
|---|---|---|
| Goal | Kill the Ender Dragon before time runs out | Run out the clock, or reduce the crew to one |
| Kill | - | Sneak + swap-hands key (F), or `/eliminate`, within 3 blocks with line of sight |
| Sabotage | - | `/sabotage` menu, eighteen abilities: see [Sabotages](#sabotages) |
| Morph | - | The Morphling only: look like another player for a while. See [Morph](#morph) |
| Tasks | Right-click the tablet, or `/tasks` | Same list, but fake: never adds crew progress |
| Meetings | `/report` or right-click a body; one emergency meeting each, from the bell on the tablet | Same, but a right-click on a body asks "Report the body?" first |
| Skip the discussion | The `[Skip to voting]` button in chat, the tablet, or `/ready` | Same |
| Voting | Menu opens automatically; the tablet reopens it; or `/vote <player\|skip>` | Same |

- **The kill key** is sneak and the swap-hands key together, in either order: holding sneak
  and tapping F, or pressing both at once. When it does not kill, the impostor hears a low
  note and reads the reason above the hotbar: the cooldown that is left, that a crewmate is
  within reach but not in sight, or how far away the nearest one is.
- **Bodies** are mannequins wearing the victim's skin. Reporting one starts a meeting and
  tells everyone who died and roughly when, never who did it.
- **The "Alive" count does not give a kill away.** It only drops once the body has been found:
  a living crewmate comes within 8 blocks of it, or a meeting starts. Until then everyone,
  the impostor too, sees the old number. See `hud.alive-count`.
- **Meetings** teleport every living player to the meeting room, freeze them and (by
  default) the whole world and the match clock, then return everyone to where they stood.
  If that spot is no longer safe, the nearest safe spot or the fallback location is used.
  Everyone is blind for the first 5 seconds back, so nobody can watch where the others go.
- **The discussion can be cut short.** Any living player can say they are ready to vote: the
  `[Skip to voting]` button in the "Discuss!" chat line, the right-hand button on the tablet,
  or `/ready`. The meeting bar counts them ("Ready to vote 2/3"), without names, and voting
  opens at once when more than half of the living players are ready
  (`meeting.skip-discussion`: `majority`, `all` or `off`).
- **Voting** is anonymous. A strict plurality ejects; ties and skips eject nobody. The
  ejected player's role is revealed. Voting out the impostor does not end the match: the
  crew still has to kill the dragon in time, otherwise nobody wins. With
  `match.crew-wins-when-impostors-gone: true` it does end it: the crew wins as the meeting
  closes that removed the last impostor, and also when the last impostor is removed for
  staying disconnected.
- **The ejected player is shot out of the room** for everyone to watch: a blast lifts them
  out of their seat and over the wall, and they fall away below the platform, leaving a
  trail of smoke hanging in the frozen air. The verdict ("They were not the Impostor.") comes
  when they are gone, about three and a half seconds later, and they become a ghost then.
  Nothing hurts them on the way. A voted-out Jester goes straight up instead and bursts like
  a purple and green firework, laughing, and then the Jester wins; the world runs again for
  that, since the match is over. `meeting.eject-animation: false` makes them a ghost at once,
  as before.
- **A win is shown in the meeting room.** After a crew or an impostor win, everyone is
  brought up to it for 10 seconds (`match.win-scene-seconds`): the winners still standing
  glow in a row in the middle under "CREW WINS" or "IMPOSTORS WIN", the living who lost stand
  in front of them, and the ghosts look on from above. The crew gets fireworks, the impostors
  lightning and red fireworks. Nothing hurts anyone there. Then everyone is back where they
  were and the room is taken down. The return to the lobby waits until it is over.
- **Eliminated players** become spectators, drop their items where they died (so blaze rods
  and eyes of ender are never lost), and can only chat with other ghosts. They are brought to
  every meeting to listen and put back afterwards, and `/spectate` (or the spectator menu on
  the number keys) jumps them to any living player. They still have something to do: an
  eliminated crewmate gets [ghost tasks](#ghost-tasks), and an eliminated impostor can go on
  [sabotaging](#eliminated-impostors-keep-sabotaging) from a menu of their own.
- **Tasks**: every player holds three at a time, and each one is done at a
  [site](#sites): a marked place near the players. Bring 16 logs to the Depot, light the
  Signal Fire, dig up the cache at the Dig Site, kill the bounty at the Bounty Den, finish
  the course in the [Parkour House](#the-parkour-house).
  Finishing one pays an item, better the harder the task was, and brings a new task, so
  players who are not carrying the run always have something useful to do. Every finished
  task fills a shared meter that pays out clues at 25 / 50 / 75 / 100 %.
- **Sites and bounties**: everyone has the same sites, and the tablet lists where they are,
  so "I was at the Depot" can be checked. A new set goes up wherever the run moves on to:
  the Nether, the way to the stronghold, the End. Every few minutes an
  [open bounty](#bounties) is called out to everyone, and the first to kill it is paid well.
- **Stats and clues**: the plugin counts what everyone collects, kills, opens and trades,
  and anyone can look the numbers up on the tablet. A clue is about them: "The impostor has
  grabbed 2 or more beds." Several players always fit, so it is something to argue about.
  See [Player stats and clues](#player-stats-and-clues).
- **Crew objectives**: the four shared ones are the run's checkpoints (enter the Nether, find
  a fortress, find a bastion, find the stronghold). Each one gives every living player a
  small item, and the Nether ones say which way the bastion or fortress is. Optionally the
  run is locked until the crew has done its tasks: no Nether portal, then no End portal. See
  [Tasks](#tasks).
- **Emergency meetings**: every player can call one per match, from anywhere, with the bell
  on the tablet (it asks first), `/meeting`, or the button at spawn. See
  [Emergency meetings](#emergency-meetings).
- **Normal deaths** (lava, mobs, fall damage) are ordinary Minecraft deaths: the player
  respawns and keeps playing. Only the impostor's ability and votes eliminate. Items and
  levels are kept (`match.keep-inventory`, on by default), and the player waits 30 seconds
  before respawning.
- **Checkpoints**: once the crew has reached the Nether, anyone who dies respawns where the
  run has got to instead of back at spawn. See [Checkpoints](#checkpoints).

## Sabotages

One at a time, with a shared cooldown (`sabotage.cooldown-seconds`, 2 minutes). Each unlocks
at its own point in the match, the first after 2 minutes and the last after 20. Everyone is
told when one is used, never by whom. A meeting ends whichever one is running, except a
clean-up, whose mess is still there afterwards.

The impostors are told once, when the first sabotage unlocks; the later ones simply appear
in their menu.

| Sabotage | Unlocks | What it does |
|---|---|---|
| Blackout | 2:00 | Darkness and Blindness for 15 seconds |
| Hidden Names | 2:30 | Nobody can see anybody's name tag for 45 seconds |
| Halloween | 3:00 | A carved pumpkin with Curse of Binding is stuck on every head for a minute |
| Rust | 3:30 | Removes iron ingots, raw iron, nuggets and iron blocks from every inventory, the impostor's too. Tools, armour and buckets are safe |
| Earthquake | 4:00 | Mining Fatigue III, Slowness II and Weakness for 20 seconds |
| Spill at the Depot | 4:30 | The Depot fills with cobwebs and two spiders. See [Clean-ups](#clean-ups) |
| Tag | 5:00 | One player is it and passes it on with a hit. Whoever is it after 30 seconds dies |
| Spawner Lockdown | 5:30 | Blaze spawners produce nothing for 5 minutes |
| Smothered Signal Fire | 6:30 | The Signal Fire is buried in gravel, with two husks. See [Clean-ups](#clean-ups) |
| Hot Potato | 6:00 | A potato in everyone's hand. Drop it within 5 seconds, or it blows up |
| Sniper! Get Down! | 7:00 | Anyone not crouching 2 seconds later is sniped |
| Cave-in at the Dig Site | 7:30 | The Dig Site fills with cobblestone and two cave spiders. See [Clean-ups](#clean-ups) |
| Chaos | 8:00 | Teleports every living player 6-16 blocks in a random direction |
| Need for Speed | 9:00 | For 15 seconds, anyone who stands still for 3 seconds explodes |
| Identity Scramble | 10:00 | Every living player wears another one's skin and name for 30 seconds. **Off by default** |
| Resource Crisis | 10:00 | No task progress is recorded for 60 seconds |
| Build Up | 15:00 | Every crewmate has 2 minutes to get 100 blocks higher, or is **eliminated**. Once a match. See [Build Up and Reactor Meltdown](#build-up-and-reactor-meltdown) |
| Reactor Meltdown | 20:00 | Two players must stand at the Depot and the Signal Fire at once within 90 seconds, or every crewmate at neither is **eliminated**. Once a match |

Times, lengths, effect levels, the Rust item list and the mobs Spawner Lockdown stops are all
under `sabotage.abilities` in `config.yml`; `enabled: false` removes an ability.

**A server that already has a `config.yml` keeps its old unlock times**, because a value in
the file always wins over a new default. To get the earlier ones, change the `unlock-seconds`
lines, or delete the whole `sabotage:` section from the file and the defaults above apply.

In the tablet's sabotage menu each ability is a card, three to a row: red when it can be used
now, dim while it is locked or, for the once-a-match ones, used. Only the sabotages the server
has switched on are shown. What they share (the cooldown, or which one is running) is in the
heading. The tooltip of a card has its full name, its description and its own unlock time.

### Clean-ups

Spill at the Depot, Smothered Signal Fire and Cave-in at the Dig Site each leave one site of
the set the crew is at in a mess: a dozen or so blocks of junk (cobwebs, gravel or
cobblestone) and two mobs (spiders, husks or cave spiders). Everyone is told which site and
where, and a bar at the top of the screen counts down what is left.

- **Until it is clean, no portal works** (Nether or End) and everyone, the impostors too, has
  Slowness (`slowness-level`). The run cannot move on.
- **Clean** means every block of the junk broken and both mobs dead. The mobs are kept near
  the site. Then everyone is told, and the portals work again.
- **A meeting does not end it**, and there is no time limit. Only one site can be in a mess at
  a time; the clean-ups do not block the other sabotages, which keep their cooldown.

### Build Up and Reactor Meltdown

The two that **eliminate**: whoever fails them is out for good, as if killed. Each can be
used once a match. While either is on, nobody can call an emergency meeting; a body can still
be reported, and that meeting ends it with nobody out.

- **Build Up.** Every living crewmate has 2 minutes to get 100 blocks higher than where they
  stood (`blocks`). In the Nether the height is never above Y 120, under the bedrock roof. A
  bar at the top of each screen gives the height to reach and how far there is to go. Whoever
  has got there once is safe, even after coming down again. The impostors are shown a height
  too, so that they can be seen building, but nothing happens to them
  (`affect-impostor: true` makes them build for real).
- **Reactor Meltdown.** Everyone is told where the Depot and the Signal Fire of the set the
  crew is at are. Two players standing at them, one at each, at the same time for 2 seconds
  stabilise the reactor and nobody is out. If the 90 seconds run out first, every crewmate
  who is not standing at either is eliminated. It cannot be picked when no set near the crew
  has both sites.
- An admin's test (`/impostor sabotage build-up` or `reactor`) eliminates nobody: it says who
  would have been out.

### The ones that kill

Tag, Hot Potato, Sniper and Need for Speed kill. That is always **an ordinary death**: the
player respawns as after a fall or lava, at the checkpoint, after the usual wait. These four
eliminate nobody, so they cost the crew time and nothing else (Build Up and Reactor
Meltdown are another matter, above). The death is announced
in chat like any other ("Alex held the hot potato too long.").

All five of the newer ones hit **the impostors too**. A player without a pumpkin or a potato
would be the impostor, and the impostor can be it in Tag. `affect-impostor: false` on an
ability changes that.

- **Halloween.** The pumpkin covers most of the screen and cannot be taken off. A helmet that
  was being worn is kept safe and put back when it ends.
- **Hot Potato.** The potato is put **in the player's hand**, so the drop key (Q) is all it
  takes. Whatever was in that hand comes back the moment the potato is dropped, or when it
  goes off. It cannot be eaten, moved or put in a chest. A player whose hand holds the tablet
  or the compass gets it in another slot, and that slot is selected for them.
- **Sniper! Get Down!** A title fills the screen. Anyone who is crouching when the time is up
  is safe; the shot comes exactly 2 seconds after the title (`duration-seconds`). In a boat,
  a minecart or a saddle the crouch key throws you out: keep holding it and you are safe.
  Swimming, crawling and lying in a bed count as down too.
- **Need for Speed.** Moving means walking: a block and a half over the ground within the
  time allowed, in any direction, so going to and fro between two blocks is enough. Jumping
  on the spot or turning round is not; climbing or falling a block and a half is. A warning
  counts down above the hotbar before it happens. A player who has just respawned gets the
  full time again.
- **Tag.** Everyone sees who is it in a line at the top of the screen, and that player glows.
  A hit passes it on and hurts nobody. Whoever just passed it on cannot be tagged straight
  back for 2 seconds. If the player who is it leaves or is eliminated, someone else is it.

### Eliminated impostors keep sabotaging

An impostor who has been killed or voted out can go on triggering sabotages, on a cooldown of
their own, shorter than the living ones' (`sabotage.ghost-cooldown-seconds`, 75 seconds) and
not shared with them. The first one is a full cooldown after the elimination.

A spectator cannot hold an item or click in a chest menu, so the game gives them this instead:

- **A line at the top of the screen**, always there, counting down to the next sabotage and
  saying "SABOTAGE READY" when it is.
- **A left click in the air opens the menu**: a book with every sabotage in it, each one that
  can be used right now as a line to click. `/sabotage` opens the same book.
- A note with an "Open the menu" button in chat, once, each time a sabotage becomes ready.

A left click on a player still does what it always does for a spectator, which is to watch
that player.

It works whether or not another impostor is still alive;
`sabotage.ghost-needs-living-impostor: true` limits it to matches where one is, and
`sabotage.ghost-sabotage: false` turns it off.

### Identity Scramble

Every living player takes the skin and the name of another one, so nobody can tell by looking
who is who. Nobody keeps their own. Each player is told who they look like. Name tags, chat
and the player list all show the borrowed name. A meeting ends it at once, and so does being
eliminated: a body is always the victim's own.

It is switched off until you turn it on, because it changes how every player is drawn and
that is best tried with your own group first:

```yaml
sabotage:
  abilities:
    scramble:
      enabled: true
```

## Morph

The disguise of the **Morphling**, one of the impostor [roles](#roles). An impostor with
another role, or with none, cannot morph. From the head button on the tablet (left of the
checkpoint compass) or `/morph <player>`, the Morphling picks a living player and for 30
seconds everyone sees them with that player's skin and name tag. Nothing is announced.
Clicking the button again changes back early.

`roles.morphling.enabled` says whether the role is dealt (`/impostor roles morphling off`).
The old switch, `morph.enabled`, is no longer read. The times stay under `morph`:

```yaml
morph:
  unlock-seconds: 300      # not before 5:00
  duration-seconds: 30
  cooldown-seconds: 180    # counted from the end of a morph
  ends-on-kill: false      # true = a kill ends the disguise
```

- **What ends it:** the timer, the button, any meeting, being eliminated, leaving the server.
- **Kills.** The impostor can kill while disguised, so a witness names the wrong player.
- **Meetings and votes** always use real names. An emergency meeting called while disguised
  is announced under the impostor's real name.
- **Voice gives it away.** A proximity voice mod plays the impostor's real voice and may show
  their real name. The disguise is for staying quiet and being seen at a distance.
- **Two of them.** The player being copied is still there. Anyone who sees both knows one is
  the impostor.

What server owners should know about Morph and Identity Scramble:

- They work by giving the player another profile for a while, which makes each affected
  player's own game redraw them once when it starts and once when it ends. Open chests and
  inventories close at that moment.
- While a morph lasts, two players on the server carry the same name. The server's own
  commands still find players by the name they joined with. Plugins that list players by name
  may not cope: spark, the profiler bundled with Paper, logs one "Multiple entries with same
  key" error the first time it happens and stops recording ping until the next restart.
  Nothing else is affected.
- Skins come from the players' Mojang profiles, so they need a server in online mode.

## Roles

A role is something a player is on top of being a crewmate or an impostor. At the start of a
match everyone is told how many impostors there are (`match.announce-impostor-count`) and
which roles are in the match, never who has them (`roles.announce`): "This match has 2
impostors. Roles in this match: Janitor, Sheriff, Protector, Jester." Each player is told
their own role: on two cards on the screen (the side, then the role's name with a line on what
to do with it) and in a line or two of chat. Everything else about it is behind "My role" on
the tablet (or `/role`), which writes it out in chat and ends with that line; `/roles` repeats
the line alone. The count is the one the match
began with, so it does not give away that an impostor is out.

**Using a role.** A role that has something to press has a button on the
[tablet](#tablet-and-menus), on the row of the objectives: the Janitor's clean, the Wraith's
walk, and the Tracker's and the Protector's pick, which opens a screen with the other players'
heads to click. The button says whether it is ready, and why not when it is not. Sneak +
right-click with the tablet in the hand presses the button without opening the tablet. Everyone
carries a tablet, so nobody can tell from it who has a role. `/ability` does the same from
chat. The Morphling's button is the head beside it. The Sheriff uses the kill key and the
Sniper the crossbow, so they have no button.

| Role | Side | What it does |
|---|---|---|
| Janitor | impostor | Makes a body disappear: sneak and right-click it, or the button beside it. Nobody can find or report it; the victim is missed at the next meeting. Own cooldown, 60 seconds. After each kill the Janitor is reminded how, because a right-click without sneaking reports the body |
| Sniper | impostor | Carries a crossbow that loads itself whenever their kill is ready; until their first shot, a line on screen says so and says how to shoot. Its bolt kills a crewmate at any distance and flies on, so it can kill a second one standing behind. A bolt that misses stays stuck where it landed. A shot, hit or miss, costs 60 seconds; the ordinary kill shares that cooldown |
| Wraith | impostor | The button leaves their body standing where they are, and for 20 seconds they walk unseen, up to 40 blocks from it. A kill, the end of the time, straying too far or the button again puts them back in the body. The body cannot be hurt, but it stands there for anyone to notice |
| Morphling | impostor | Wears another player's skin and name for 30 seconds, from the head button on the tablet. Not before minute 5; 3 minutes between morphs. See [Morph](#morph) |
| Underdog | impostor | Once they are the last impostor alive, their kill cooldown is 20 seconds instead of 45. Only dealt when the match has two or more impostors |
| Poisoner | impostor | Their kill poisons instead, on the usual cooldown: the victim falls 30 seconds later (`roles.poisoner.delay-seconds`), wherever they are by then, and leaves a body. For the last 10 seconds (`warning-seconds`) the victim hears their heart and is told they are poisoned, never by whom. A meeting that opens first does not save them: they collapse in their seat a moment after it opens, everyone is told they were poisoned, and the body lies in the meeting room until it ends. A crewmate already poisoned cannot be poisoned again. A protection on the victim at the touch stops it; the poison works on after the Poisoner is out |
| Traitor | impostor | Not dealt at the start. When no impostor is left before minute 25 and at least 4 crewmates are alive, one crewmate becomes an impostor, once per match. Everyone is told that someone has turned, not who |
| Sheriff | crew | Has the kill key (sneak + F, or `/eliminate`) and can aim it at anyone. An impostor dies. If the Sheriff shoots a crewmate, they both die, and two bodies are left; a Protector's protection on the crewmate saves the crewmate, not the Sheriff |
| Tracker | crew | Picks a player, and a line at the top of their screen has an arrow to that player and the distance. It knows where the player was a few seconds ago, and keeps showing the last place if they die. Another player can be picked after a minute |
| Protector | crew | Picks a player, and for 5 minutes the next kill aimed at that player fails: an impostor's kill, a Sniper's bolt or a Sheriff's shot. The killer's cooldown is spent all the same, and the killer is told the player was protected. A kill it stops uses the protection up; the Protector and the player it saved are told. One cast a minute. Everyone is told "A guardian angel has cast a protection on someone", never who cast it or on whom. **Eliminated, the Protector keeps going:** `/ability` lists the living players as buttons in chat, and while they are watching a player (left-click them) it protects that one. It does not stop a vote or an ordinary death. The Protector cannot pick themselves, and the player they pick is not told |
| Mayor | crew | Their vote counts twice at every meeting, a skip too (`roles.mayor.votes`). Nobody is told whose vote it was |
| Engineer | crew | The ability button ends the sabotage that is running, from anywhere, as a meeting would. Two fixes a match, two minutes apart; everyone is told an engineer fixed it, never who |
| Seer | crew | Facing a player within kill range and in sight, the ability button tells the Seer alone whether that player is an impostor (a Traitor is, a Jester is not). One look a match. Always on: a kill within 40 blocks (`roles.seer.sense-range`) tells the Seer which way it was, never who |
| Jester | alone | Plays as a crewmate and wins alone, ending the match, if the crew votes them out. The impostors can kill them, and a Sheriff who shoots them does not die |

**Who gets one.** Every impostor is dealt one of the impostor roles (`roles.impostor-role-chance`),
two crewmates get a crew role (`roles.crew-roles-per-match`): the Protector, who is in every match, and then the Sheriff, Tracker, Mayor, Engineer or Seer. One crewmate is the Jester
when at least 7 play (`roles.jester.min-players`). No role is dealt twice in a match.

**Switching roles on and off.** Each role has `enabled` under `roles` in `config.yml`, and
`roles.enabled: false` turns all of them off. `/impostor roles` lists them, and
`/impostor roles <name|all> <on|off>` switches one and writes it to `config.yml`.

**Trying a role.** `/impostor role <player> <name>` gives a player a role: before a match it
is for the next match (an impostor role makes them an impostor), during a match it takes
effect at once with every cooldown cleared, changing their side if it has to. It works for a
role that is switched off too. `none` takes a role away. `/impostor reveal` shows who has what.

## Commands

| Command | Who | What |
|---|---|---|
| `/impostor start [force]` | admin | Start a match: with everyone who is not in spectator mode or, with the [game room](#the-game-room) on, with everyone in it |
| `/impostor stop` | admin | End the match with no winner |
| `/impostor reset` | admin | Stop, return everyone to the lobby in survival, delete the match world |
| `/impostor seed [list\|add\|remove\|next]` | admin | The world seeds matches are played on |
| `/impostor seedtype [type\|random]` | admin | What the next match starts next to: `village`, `shipwreck`, `buried-treasure`, `ruined-portal` or `desert-temple`. Without a type it shows the list in the settings |
| `/impostor trades [number\|reset]` | admin | What piglins give and how often; `reset` restores the 1.16.1 table |
| `/impostor status` | admin | Match state, without roles. An admin who is still playing gets the same "Alive" count as their screen shows |
| `/impostor picks [reset]` | admin | How often each player has been the impostor; `reset` clears it. Hidden during a match |
| `/impostor reveal` | admin | Privately list roles (refused for living players) |
| `/impostor assign <player> <impostor\|crewmate>` | admin | Pick the next impostor, or change a role mid-match |
| `/impostor skip` | admin | Skip the current meeting phase |
| `/impostor sabotage <name>` | admin | Test a sabotage now, ignoring unlock times and cooldowns |
| `/impostor set\|unset <room\|button\|fallback>` | admin | Save your position as a meeting location |
| `/impostor role <player> <name\|none>` | admin | Give a special role: for the next match, or at once in a running one |
| `/impostor roles [<name\|all> <on\|off>]` | admin | Which roles are switched on; switch one |
| `/impostor stats` | admin | Every player's numbers for the match in progress, a line for each stat. See [Player stats and clues](#player-stats-and-clues) |
| `/impostor sites` | admin | Where the [sites](#sites) of the match in progress are, set by set |
| `/impostor schematics` | admin | Your own builds for every kind of [site](#your-own-sites) and for the Parkour House: which can be used, and why not for the others |
| `/impostor parkour` | admin | The schematics for the [Parkour House](#the-parkour-house), which can be used, and where the house of this match is |
| `/impostor bounty` | admin | Call out an [open bounty](#bounties) now, whatever the clock says |
| `/impostor course [<name> <start\|end\|checkpoint\|spawn\|board\|rename\|top\|reset\|remove>]` | admin | Timed parkour courses in the lobby. See [Lobby courses](#lobby-courses) |
| `/impostor gameroom [box\|region <name>\|pos1\|pos2\|button\|display\|seat\|lectern\|preset <name>\|on\|off\|clear]` | admin | The part of the lobby that says who plays. See [The game room](#the-game-room) |
| `/impostor settings` | admin | The [settings menu](#settings-worth-knowing): switch settings on and off and change the numbers with clicks |
| `/impostor reload` | admin | Reload `config.yml` |
| `/impostor defaults` | admin | Says what a reset would do. `defaults config` puts the rules of the game back as they ship and keeps the server's setup (the lobby, hats and resource-pack sections, the meeting room, button and fallback spot, the seed list); `defaults config roles sabotage` resets only those sections; `defaults tasks` resets `tasks.yml`; `defaults all` both. The old file is copied to `plugins/SpeedrunImpostor/backups` first. Not during a match. Courses, sounds, sites and worlds are separate files and are never touched |
| `/impostor tips` | admin | Everyone online is shown the [tips for new players](#tips-for-new-players) again |
| `/eliminate` (`/ikill`) | impostor | Kill the nearest valid crewmate |
| `/sabotage [name]` | impostor | Open the menu or trigger one directly. An eliminated impostor gets the list in chat |
| `/morph [player]` | Morphling | Look like that living player for a while; with no name, pick from a menu or change back |
| `/report` | players | Report a body within 4 blocks |
| `/meeting` | players | Call an emergency meeting |
| `/ready` (`/skipdiscussion`) | players | Say you are ready to vote; enough of them cut the discussion short |
| `/vote [player\|skip]` | players | Vote, or reopen the menu |
| `/tasks`, `/role` | players | Open the tasks menu / show your role again |
| `/roles` | players | How many impostors the match began with and which roles are in it |
| `/ability [player]` | players with a role | What the tablet's ability button does: the Janitor's clean, the Wraith's walk, the Tracker's and the Protector's pick (with no name, the screen of heads) |
| `/track [player]` | Tracker | Follow that player; with no name, the screen of heads |
| `/intel` | players | Read what the crew has learned so far: the clues and the pointers |
| `/stats` | players | Everyone's numbers for the match: what they collected, killed, opened and traded |
| `/sites` | players | The sites in the dimension you are in, nearest first, with their coordinates |
| `/seedvote [yes\|no]` | players | Call a vote for a new seed in the first minutes of a match, or vote in one |
| `/parkour [leave]` | players | With a parkour task: to the [Parkour House](#the-parkour-house), and back to where you were |
| `/checkpoint [start]` (`/cp`) | players | On a lobby course, back to the last checkpoint you reached; `start` starts the course over. See [Lobby courses](#lobby-courses) |
| `/hud` | players | Show or hide the detailed sidebar |
| `/spectate [player]` (`/spec`) | eliminated players | Jump to a living player; with no name, a list to click |
| `/lobby` | whoever watches a match | Back to the lobby, for a player who went to watch from the [game room](#the-game-room) |

Permissions: `speedrunimpostor.admin` (op), `speedrunimpostor.settings` (op, and part of admin) and `speedrunimpostor.play` (everyone).

## Permissions

The plugin has three permissions. Every check asks the server whether a player has one of them,
never whether they are an operator, so a permissions plugin such as **LuckPerms** decides it
completely.

| Permission | Given to | Lets a player |
|---|---|---|
| `speedrunimpostor.admin` | Operators | Use `/impostor` and everything under it: start, stop and set up matches |
| `speedrunimpostor.settings` | Operators, and whoever has `speedrunimpostor.admin` | Change settings in the menu of `/impostor settings` |
| `speedrunimpostor.play` | Everyone | Use the player commands: `/ikill`, `/sabotage`, `/report`, `/meeting`, `/vote`, `/ready`, `/tasks`, `/intel`, `/stats`, `/sites`, `/parkour`, `/checkpoint`, `/seedvote`, `/hud`, `/morph`, `/spectate`, `/lobby`, `/role`, `/roles`, `/ability`, `/track` |

Without a permissions plugin that is all there is to it: operators run the matches and
everyone plays.

### With LuckPerms

LuckPerms works with the plugin as it is; there is nothing to install or switch on. Some
examples:

```
# Let a group run matches without making them operators
/lp group host permission set speedrunimpostor.admin true

# Let them run matches, but not change the settings in the menu
/lp group host permission set speedrunimpostor.settings false

# Keep a group out of the game's commands (they can still watch)
/lp group visitors permission set speedrunimpostor.play false

# Everything the plugin has, with LuckPerms' wildcard
/lp user Alice permission set speedrunimpostor.* true
```

- **Give `speedrunimpostor.admin` only to whoever runs matches.** It does two more things for
  a player who is not taking part in a match: they are not made an observer when they join
  while one is on, and their chat is not treated as a ghost's, so the living players hear it.
- **There is one permission for all the player commands.** You cannot allow `/tasks` and
  deny `/meeting`; `speedrunimpostor.play` is all of them or none.
- **Chat plugins that show LuckPerms prefixes** (LPC, EssentialsX Chat and the like): the
  plugin writes an eliminated player's messages as "[Ghost] name: ...". A chat plugin that
  formats messages after it can replace that label, but ghosts stay hidden from the living
  either way.
- **Morph** changes the morphed player's display name and name in the player list, and puts
  the plain name back when it ends. A nickname or prefix another plugin had put there is gone
  until that plugin sets it again.
- **Tab list and name tag plugins** that show prefixes with scoreboard teams: during a match
  every player has the plugin's own scoreboard, for the sidebar and for hiding name tags, so
  those prefixes do not show until the match is over.

## Tasks

There are two kinds: personal tasks, which every player has a few of at a time, and the four
crew objectives, which the crew shares.

### Personal tasks

Every player holds three tasks at a time. They are in a file of their own,
[`tasks.yml`](src/main/resources/tasks.yml), next to `config.yml`.

- **Every task is done at a site.** A [site](#sites) is a marked place the plugin builds
  near the players, and a task names the kind it is done at. **Any site of that kind will
  do**: a fire task is done at whichever Signal Fire is handiest. The tablet shows the nearest
  one and its coordinates. There are five kinds of task:

  | Task | Done by |
  |---|---|
  | **Delivery** | Gathering what it asks for and right-clicking the Depot's barrel with it on you. The Depot takes the items. "Bring 16 logs to the Depot" |
  | **Signal fire** | Lighting the Signal Fire with flint and steel or a fire charge. If it is burning already, the same click keeps it going and counts |
  | **Dig** | Digging down through the marked ground of the Dig Site to the cache six blocks under it, and opening that |
  | **Bounty** | Killing the named mob that waits at the Bounty Den. See [Bounties](#bounties) |
  | **Parkour** | Stepping on the start plate of the Parkour House and reaching its finish plate. `/parkour` takes you there and back. See [The Parkour House](#the-parkour-house) |

- **Where it is, is on the tablet.** Hover over a task for its site, the coordinates and how
  far it is in which direction. The sidebar shows the same in short beside each task: "84m"
  and an arrow that points there from where you are looking.
- **Dealt to fit where you are.** A task belongs to the Overworld, the Nether, the End or
  anywhere, and you are only dealt tasks for the dimension you are in, at the sites nearest
  to you. Some wait for the crew to get somewhere first: nether wart waits for the fortress
  objective, blackstone for the bastion. Hay bales are only asked for while a village is
  within 250 blocks.
- **One at a time at each site**, except the Depot, which can have two deliveries waiting.
  So a player's three tasks send them to at least two places.
- **A new one for each one finished.** Finishing a task pays its reward and deals the next
  task at once: one you have not had this match, as long as there is one of that kind.
- **They follow you.** A task for another dimension than the one you are in, or for a site
  you have left more than about 430 blocks behind, is replaced by one that fits after 60
  seconds. One line in chat says so: "Tasks refreshed for the Nether: 3 new."
- **Swap one you do not want.** Click a task on the tablet to trade it for another. You can
  do that once every 90 seconds.
- **The harder the task, the better the reward:**

  | Difficulty | Examples | Pays one of |
  |---|---|---|
  | Easy | Bring 16 logs, 32 cobblestone, 4 hay bales, 3 raw iron, 32 netherrack | Food, iron or gold ingots, 2-3 obsidian, a flint and steel, a water bucket, a bed, an ender pearl |
  | Medium | The Signal Fire, the Dig Site; bring 5 iron ingots, 6 bread, 8 gold ingots; the bounties on The Brood and The Deserter | 2-3 ender pearls, 4-6 obsidian, a fire resistance potion, 10-14 gold, a blaze rod, 2 beds, a bow with 16 arrows, iron gear |
  | Hard | Most bounties: The Butcher, The Marksman, The Hag, Cinder, The Warden; bring a diamond, 3 emeralds | 2-3 eyes of ender, 2-3 blaze rods, 4-6 ender pearls, 10 obsidian with a flint and steel, 3-4 beds, 2 golden apples, a long fire resistance potion, enchanted gear |
  | Extreme | The bounties on The Beast and The Enforcer; bring 3 diamonds, ancient debris | 5-6 eyes of ender, an enchanted golden apple, a Power IV bow, 6 beds, enchanted diamond gear |

  Most of these are things the run itself is short of, so a player who is not carrying the
  run still brings it forward. What a delivery asks for is never something the run needs:
  logs, cobblestone, bread, gold, netherrack, not blaze rods or eyes of ender.

  What kind a new task is, is decided first: 4 in 11 are deliveries, 3 are bounties, 2 are
  fires and 2 are digs (`mix` in `tasks.yml`). Among the tasks of that kind the easy and
  medium ones come up most (`weights`).
- **The impostor** gets tasks and rewards like anyone, so neither shows who is who. Theirs
  never add to the crew meter.

**The crew meter, its clues and its items.** The meter is full when the crew has finished 3
tasks for each crewmate (`goal-per-crewmate`), whoever did them: 12 tasks with four
crewmates, so something every three tasks. A crewmate known to be dead only counts for what
they finished. On the way it pays out a clue and an item for everyone still playing, the
impostor too:

| Meter | Clue | Everyone gets |
|---|---|---|
| 25% | Something about the impostor's stats | 2 ender pearls |
| 50% | The same, about another stat | A fire resistance potion and 4 obsidian |
| 75% | The same | An eye of ender |
| 100% | The same | 2 golden apples and 2 beds |

The tablet's crew row lists both. `milestones` and `milestone-rewards` in `tasks.yml` say
what is told and handed out at which percentage.

### Sites

A site is a marked place where tasks are done: a few blocks, its name floating over it and a
column of light above that. There are four kinds that a set has one of each of, and a fifth,
the [Parkour House](#the-parkour-house), that a match has one of:

| Site | What it is | What is done there |
|---|---|---|
| **Depot** | A barrel with a lantern on it | Deliveries are handed in with a right-click. It never opens |
| **Signal Fire** | A campfire on a hay bale | It is lit. The smoke rises high and shows from far off, so everyone knows somebody was just there. It goes out by itself after 45 seconds |
| **Dig Site** | Marked ground, three blocks across, over a buried barrel | The ground is dug out and the barrel opened. A few seconds later the ground is back, and whoever stood in the hole stands on top of it |
| **Bounty Den** | A floor of stone with a lantern post at each corner | The mob of a bounty waits here |

- **A set is placed around the spawn** while the match counts down, each site 50 to 120
  blocks from the middle and in its own direction, on ground that is fairly level and dry.
- **A new set wherever the run moves on to.** A living player who is more than 250 blocks
  from the middle of every set in their dimension gets a new one around them: around the
  portal in the Nether, on the way to the fortress, where the crew comes out for the
  stronghold. In the End it is around the middle of the main island. At most six sets in a
  dimension.
- **Dens keep away from portals and the checkpoint.** A bounty's mob is out whenever a
  player who is after it is near the den, so a den is never placed within 64 blocks of a
  Nether portal of the match or of the checkpoint, and other sites keep a few blocks off
  portals. A new portal the game would build on or near a den (the blind, most often) is
  aimed at least 64 blocks away from it; a portal that already stands is used as always.
  And a bounty mob leaves alone anyone within 16 blocks of the checkpoint, where players
  respawn.
- **They are on the locator bar**, the strip above the hotbar, beside the other players, each
  with a texture of the game itself: the side of a barrel for the Depot, the campfire for the
  Signal Fire, the iron shovel for the Dig Site, a bone for the Bounty Den and golden boots
  for the Parkour House. Turn towards
  one and walk. A site is on the bar from as far as a task for it is kept, 370 blocks with
  the distances as they ship, so the sites of a set that was left behind are off it.
  `sites.locator-bar: false` in `tasks.yml` takes them off the bar.
- **The plugin has no pictures of its own for them.** Its faces pack
  ([Faces on the locator bar](#faces-on-the-locator-bar)) only tells the game which of its
  own textures to draw, so a player sees them as their own resource pack has them.
  `sites.locator-icons` in `tasks.yml` names another texture for a kind, as it is called in
  the game's files under `assets/minecraft/textures`: `den: item/iron_sword`. Without the
  faces pack the sites are dots in the colour of their column of light: yellow, orange,
  brown and red.
- **Everyone has the same sites.** The tablet's map tile, or `/sites`, lists the ones in
  your dimension, nearest first, with their coordinates, the way there and which of your
  tasks belong to each. A player who says where they were can be checked.
- **They cannot be broken.** Not with a pickaxe, fire, a creeper, a bed or a piston, and
  nothing can be built on them. The ground over a cache is the exception: it is there to be
  dug out, gives no blocks and comes back.
- **The impostor uses them like anyone.** They can light a fire nobody asked for, or stand
  at the Depot with nothing to bring. A player digging has their head in a hole.
- **In a world that is kept** (`world.fresh-each-match: false`) the ground is put back the
  way it was when the match ends.

`sites` in `tasks.yml` has the distances, the reach, the column of light (`beams`), the
locator bar (`locator-bar`), how long the fire burns and how deep the cache lies. `sites.enabled: false` builds none; a list that
only has site tasks then deals nothing. A kind of site is only built when the list has a
task for it, at its start or at its end.

#### Tasks at two sites, and visual tasks

Some tasks take two sites of a set, which the tablet names both of ("And: the Depot at
..."). The sidebar points to the one to go to next.

| Task | What is done |
|---|---|
| **Calibrate** (`CALIBRATE`) | Stand at one of the two sites while anybody else alive stands at the other, for 3 seconds together. The helper gets nothing for it, and could be the impostor. Above the hotbar it says who is still needed where |
| **Data disk** (`CARRY`) | Standing at the first site gives you a data disk; bring it to the second. Dying loses it, and the task starts again at the first site. Meetings, portals and teleports keep it. It cannot be dropped or put away |
| **Escort** (`ESCORT`) | Standing at the first site puts a mob on your lead: a pig, or a strider in the Nether. Lead it to the second site. A lead that snaps (too far, a teleport) drops nothing and ties itself again when you come back to the mob. If it dies, fetch another at the first site. Nobody else can take it off your lead |

**Visual tasks** (`visual: true` on any task) send a firework up over the site when a
**crewmate** finishes one, for everyone around to see. An impostor's fake one never does,
and their tablet tells them so. Watching somebody finish a visual task and seeing the
firework clears them; seeing none is a reason to ask. "Send up a flare from the Signal Fire"
and the data disk are visual as they ship. The firework hurts nobody.

#### Your own sites

Each of the four kinds of site can be a build of your own, made in the game and saved with
WorldEdit. With none, the plugin builds its own, as above.

1. Build it. What players use has to be in it: a **barrel** for the Depot (what they
   right-click to hand things in), a **campfire** or soul campfire for the Signal Fire, and
   for the Dig Site a **barrel under the ground**, the cache. The Bounty Den needs nothing;
   its mob comes out near the middle, so leave room to stand there.
2. Select all of it with the wand, **stand on the ground the site stands on**, and `//copy`.
   The layer you stood on is laid level with the ground, and anything under it goes into the
   ground. That is how the cache of a Dig Site ends up buried.
3. `//schem save <name>`, and copy the file from `plugins/WorldEdit/schematics` to
   `plugins/SpeedrunImpostor/sites/depot`, `fire`, `dig` or `den`.

- **With several files in a folder** each site of that kind is picked from them at random.
- **What players dig through** at your Dig Site is everything over the cache, three blocks
  across, up to the top of the build. It gives nothing and comes back a few seconds after the
  cache is opened, the way it was in your build.
- **A campfire is put out** when it is pasted, so that there is something to light, and
  given the signal smoke that shows from far off.
- **Your build is protected like the plugin's own:** no block of it can be broken or built
  on, and in a world that is kept everything it took the place of comes back after the match.
- **It is placed like the plugin's own**, on ground that is fairly level, further from the
  other sites the bigger it is. At most 32 blocks across and 40 high. One that keeps finding
  no room gives way to the plugin's own build for that site, and the console says so.
- `/impostor schematics` lists every folder, and for each file whether it can be used and,
  if not, why not. `/impostor sites` names the file each site of the match was pasted from.
- WorldEdit (or FastAsyncWorldEdit) has to be on the server. `sites.schematics: false` in
  `tasks.yml` leaves the files alone and builds the plugin's own.

### The Parkour House

A building with a course in it, and a kind of task of its own: "Finish the course at the
Parkour House". One stands in the Overworld of a match, 50 to 120 blocks from the spawn like
the first set of sites, with its name over the roof, a column of light and a place on the
locator bar.

- **The course** starts at a gold pressure plate and ends at an iron one. Step on the start,
  reach the finish, and the task is done; the time it took is shown. Leaving the house, a
  pearl, an elytra or a mount ends the attempt, and it starts again at the start plate. The
  finish alone does nothing.
- **There and back.** A player who holds the task is taken to the start plate with a click
  on the task in the tablet (shift-click swaps it), a click on the green **[Take me there]**
  in chat when the task is given, `/parkour`, or a click on the house in the tablet's list of
  sites. Two seconds after
  the finish they are back where they were. `/parkour` again, or walking out of the house,
  takes them back before that, and then there is a wait of 30 seconds before the next trip.
- **It is not at once.** After `/parkour` the player stands still for three seconds, counted
  down above the hotbar, and only then is taken, there or back. A step, a jump or a hit calls
  it off, so it is no way out of a fight.
- **A figure stands where they left.** While a player is in the house, everyone else sees a
  figure of them at the spot they were taken from, in their armour, with their name and "At
  the Parkour House" over it. It cannot be hurt and is nobody's body: there is nothing to
  report. It goes when the player is back, and that is the spot they come back to.
  Only from the Overworld: the task is not dealt in the Nether or the End, and one that is
  held there is replaced like any other task of the wrong dimension.
- **Walking there works too.** Whoever walks in can run the course, and is not taken
  anywhere afterwards.
- **A meeting** seats a player who is in the house like everyone else and puts them back in
  it afterwards. A player who leaves the server from the house joins again where they were
  taken from.
- **The house is spared.** Nothing in it can be broken, built on or blown up, no mob spawns
  in it, and a fall in it does not hurt. The impostor can still kill there: it is a building
  with one door and nobody else in it.
- **Your own house.** Build one, select all of it with WorldEdit, `//copy`,
  `//schem save <name>`, and copy the file from `plugins/WorldEdit/schematics` to
  `plugins/SpeedrunImpostor/parkour`. A match pastes one of the files there, picked at
  random. A house needs at least one start plate and one finish plate, is at most 64 blocks
  across and 96 high, and its lowest layer is laid level with the ground. WorldEdit (or
  FastAsyncWorldEdit) has to be on the server for this; `/impostor parkour` lists the files
  and says which can be used, and why not for the others.
- **With no schematic to use** the plugin builds a tower of its own: nine blocks across,
  with blocks going round the inside of its walls and up, twelve jumps to a ledge under the
  roof. Each jump is one or two blocks of air, on the level or one block up, and can be made
  from a standing start. The course is laid out anew for every match.
- **WorldGuard**, when it is on the server, gets a region over the house for as long as it
  stands, `sri_parkour_1`. Nobody is a member, so nobody builds in it, and its flags are in
  `tasks.yml`: plates and doors work (`interact: allow`), no mobs, no explosions, no fire.
  WorldGuard keeps a folder of settings for every world, and a match world is a new one each
  time; the plugin removes the folders of match worlds that are gone.
- **Neither plugin is needed.** Without WorldEdit the house is the plugin's tower, and
  without WorldGuard the plugin's own protection is all there is, which covers the same.

`sites.parkour` in `tasks.yml`:

```yaml
sites:
  parkour:
    enabled: true
    schematics: true              # use the .schem files in plugins/SpeedrunImpostor/parkour
    built-in: true                # with no schematic to use, the plugin builds its tower
    jumps: 12                     # how many jumps the tower has, 4 to 24
    start: LIGHT_WEIGHTED_PRESSURE_PLATE   # the gold plate
    finish: HEAVY_WEIGHTED_PRESSURE_PLATE  # the iron plate
    fall-damage: false
    teleport: true                # /parkour and the tablet take a player there and back
    teleport-warmup-seconds: 3    # how long they stand still for it first; 0 = at once
    figure: true                  # a figure of the player stands where they left
    teleport-cooldown-seconds: 30
    return-seconds: 2             # how long after the finish a player is taken back
    worldguard:
      enabled: true
      flags: {interact: allow, pvp: allow, mob-spawning: deny, creeper-explosion: deny,
              other-explosion: deny, tnt: deny, fire-spread: deny}
```

How often a new task is a parkour task is `mix.parkour`, 2 shares in 13 as it ships. A
`tasks.yml` you have edited keeps its own list of tasks, which has no parkour task yet: add
`- {id: parkour, name: "Finish the course at the Parkour House", type: PARKOUR, stage: overworld, difficulty: medium}`
to its `pool`, and no house is built until you do.

### Bounties

A bounty is a named mob that is tougher than its kind, glows through walls, and waits at
the Bounty Den.

| Where | Bounties |
|---|---|
| Overworld | The Brood (3 cave spiders), The Deserter (a pillager), The Butcher (a zombie in iron with an axe), The Marksman (a skeleton), The Hag (a witch), The Raider (a vindicator), The Beast (a ravager) |
| Nether | Cinder (a blaze), The Warden (a wither skeleton), Tusk (a hoglin), The Enforcer (a piglin brute) |
| End | The Swarm (3 endermites), The Tall One (an enderman) |

- **As a task** it is yours alone. The mob appears when you come within 40 blocks of the
  den. If something else kills it, another player included, it does not count and it is
  back 10 seconds later. It does not burn in daylight, and a mob that strays more than 44
  blocks is put back at the den.
- **Open bounties** are for everyone. The first comes 4 minutes into the match and the next
  6 minutes after the last was taken or lapsed: "Open bounty: The Butcher at the Bounty Den,
  120, 64, -80. The first kill takes it." It is at the den most players are around, and it
  stands for 5 minutes. Whoever kills it is named to everyone and paid two rewards from the
  extreme list. It does not move the crew meter, so it gives nobody away.
- **What it wears is its own.** A bounty drops what its kind drops, never its armour.

`bounties.open` in `tasks.yml` has the times and what an open bounty pays; `enabled: false`
there leaves only the ones that are tasks. `/impostor bounty` calls one out at once.

### Player stats and clues

The plugin counts what every player does in a match, and anyone can look the numbers up:
the spyglass on the tablet, or `/stats`. Hover over a stat for everyone's number in it, or
over a player's head for all of theirs. An admin gets the same table as text with
`/impostor stats`.

| Counted | What |
|---|---|
| Items collected | Hay bales, beds, food, iron, gold, obsidian, ender pearls, blaze rods, eyes of ender |
| Mobs killed | Monsters, animals, blazes, endermen, piglins |
| Looting and trading | Different chests opened, gold given to piglins, trades with villagers |
| Movement | Blocks travelled, deaths, minutes in the Nether |

**Collected means taken from the world**: picked up off the ground, taken out of a chest or a
furnace, bought from a villager, and for beds, food and eyes of ender also crafted. What
another player dropped does not count for whoever picks it up, and neither does what a
player put into a chest and took out again. What a task or the crew meter pays does not
count either. An impostor's numbers are counted like anyone's.

**A clue is about these numbers.** "The impostor has grabbed 2 or more beds." "The impostor
has collected no hay bales." It is true of the impostor at that moment, and it is always
something several players fit, so it is something to hold against the table and to argue
about. The numbers move on after the clue, so the intel log keeps everyone's number at that
moment beside it: "Beds then: Dave 3, Bob 3, Carol 2, Alice 0."

- **Clues add up, but never to a name.** Each clue is chosen so that at least three living
  players still fit every clue so far (`stats.suspects-left` in `tasks.yml`). The list gets
  shorter a step at a time: with six players alive the four clues leave five, four, three
  and three. A clue that could only repeat an earlier one is about another stat.
- **The impostor reads the same clues**, and the same table. Collecting and killing like
  everyone else is how to stay off the list.
- **With three players or fewer alive** the numbers cannot tell them apart, and the clue says
  so.
- **With several impostors** a clue is about one of them: "One of the impostors has...".
- **A player whose body nobody has found** is still in the table and in the clues like the
  living, so neither gives a kill away.

The stats are a list in `tasks.yml` (`stats.list`): items, mobs, and the wording of the clue
for each. The older clues are still there for any line of `milestones`: `three-names` ("At
least one of Alice, Bob and Carol is NOT an impostor": one of the three is a crewmate picked
for it, the other two are anyone else alive), `unfound-bodies` (how many kills the "Alive"
count is still hiding, never who or where), `impostor-dimension`, `impostor-biome`,
`impostor-item` (what the impostor is holding) and `sabotage-count`. `stats.enabled: false`
turns the counting, the table and the stat clues off.

### Split locks

Off unless you switch it on: with `tasks.locks.enabled: true` in `config.yml` the run cannot
move on to its next part before the crew has done some of its tasks.

| Lock | Default | What is refused until then |
|---|---|---|
| `tasks.locks.nether` | `"25%"` | Lighting a Nether portal, a ruined one too |
| `tasks.locks.end` | `"75%"` | Putting an eye of ender into the End portal |

- **A share of the crew meter or a number of tasks.** `"25%"` grows with the number of
  players (3 tasks with four crewmates, where the meter is 12); `3` is three tasks whoever
  is playing. `0` = no lock on that part.
- **It is the crew's meter that counts**, so what an impostor finishes opens nothing, and
  stalling the tasks is a way for them to slow the run.
- **Everyone is told** when a lock opens, and it stays open. Whoever tries before that is
  told how many tasks are missing. The tablet's crew row shows what is locked.
- Eyes of ender can still be thrown to find the stronghold.

**Intel is shown on the screen, not in chat.** A clue and the pointer to the next structure
each appear as a line near the top of the screen for 10 seconds, and so does the note that
tells you your next task. Nothing of it goes
into chat, where it used to scroll away. Everything the crew has learned stays in the
**intel log**: click the crew tasks row on the tablet, or type `/intel`, and it opens as a
book with the newest entry first. `hud.notices: chat` (or `both`) puts the lines back into
chat; the log is kept either way.

**Changing the tasks.** Each line of `pool` in `tasks.yml` is one task:

```yaml
- {id: hay, name: "Bring 4 hay bales to the Depot", type: DELIVER, amount: 4, targets: [HAY_BLOCK], stage: overworld, difficulty: easy, near: village}
- {id: butcher, name: "Bounty: The Butcher", type: BOUNTY, mob: ZOMBIE, title: "The Butcher", health: 40, gear: iron, weapon: IRON_AXE, stage: overworld, difficulty: hard}
```

| Type | Finished by |
|---|---|
| `DELIVER` | Handing the items in at the Depot |
| `LIGHT` | Lighting the Signal Fire |
| `DIG` | Opening the cache of the Dig Site |
| `PARKOUR` | Getting from the start plate of the [Parkour House](#the-parkour-house) to its finish plate |
| `BOUNTY` | Killing the mob at the Bounty Den: `mob`, `title`, `health` in half hearts, `gear` (leather to netherite), `weapon`, and `amount` for more than one |
| `COLLECT` | Holding the items at once |
| `KILL` | Killing the mobs |
| `CRAFT`, `SMELT`, `MINE` | Crafting them, taking them out of a furnace, breaking the blocks |
| `SHEAR`, `BREED` | Doing that to the mobs |
| `RIDE` | Getting onto the mob |
| `TRADE` | Making a trade with the mob |
| `PEARL` | Throwing an ender pearl `distance` blocks |
| `FIND_STRUCTURE`, `ENTER` | Standing inside the structure, being in the dimension |

The plugin's own list only uses the first four, the ones done at a site. The others are
done anywhere and are there for a list of your own; how often they come up is `mix.plain`.
`stage` is where it can be done (`overworld`, `nether`, `end`, `any`), `difficulty` what it
pays, `after` the crew objective it waits for, `nearby: true` keeps it back until its mob
is close, and `near: village` until a structure of that kind is. The comments in the file
explain the rest, the reward lists included.

The plugin keeps `tasks.yml` up to date for you: as long as you have not edited the file, an
update replaces it with its own, so new tasks arrive by themselves. Once you edit it, it is
yours and is never touched.

### Ghost tasks

An eliminated crewmate holds two ghost tasks at a time and gets a new one for each one
finished. A ghost flies and cannot touch anything, so these are done by being somewhere:

| Kind | Examples |
|---|---|
| Watch | Watch over 2 players for 20 seconds each, stay with one player for 90 seconds. The ghost has to be within 12 blocks; in a group the players count one after the other |
| Touch | Touch a diamond ore, a monster spawner, ancient debris; dive into lava. Flying into the block, or right next to it, is enough |
| Visit | Visit a village, a ruined portal, a Nether fortress, a bastion |

Each one counts **half** a task on the crew meter (`ghosts.value` in `tasks.yml`), so two of
them move it by one. They fill the meter without making it longer, and what the meter pays
goes to the living. The ghost's tasks are shown above their hotbar, and `/tasks` and the
sidebar list them. A ghost only changes dimension by jumping to a player, so a task for
another dimension makes way after 20 seconds. Eliminated impostors get none. The list is
`ghosts.pool` in `tasks.yml`; `ghosts.enabled: false` turns ghost tasks off.

### Crew objectives

Crew objectives are shared: the first living player to get there completes it for everyone.
That includes an impostor: if theirs did not count, an objective staying open after they
walked into the Nether first would give them away.
By default they are entering the Nether, finding a fortress, finding a bastion and finding
the stronghold. Completing one pays out in two ways, and in a third if you switch it on:

- **An item for everyone.** Every living player, the impostor included, gets the same small
  reward, picked from `tasks.special-rewards.<objective id>`: gold, food or obsidian for
  entering the Nether; arrows, food or a fire resistance potion for the fortress; gold, string
  or obsidian for the bastion; a pearl, a bed or arrows for the stronghold.
- **A pointer to the next stop.** Entering the Nether tells everyone which way the nearest
  bastion lies from the player who went in ("the nearest bastion is NORTH-EAST of Bob");
  finding the bastion points to the fortress, and the other way round. Nothing is said about
  a structure the crew has already found. `tasks.special-hints` maps objective ids to
  structures; `tasks.hint-distance: true` adds a rough distance.
- **Three names, if you want them.** Objectives give no clue by default: the clues come from
  the tasks. With `tasks.special-reward: three-names`, `tasks.special-clears` (2) of the
  objectives also tell the crew "At least one of Alice, Bob and Carol is NOT an impostor."
  They are spread over the run: with four objectives and two of them it is the second and
  the fourth one completed, whichever those are. A `config.yml` from before version 1.6.10
  still says `three-names`; change it to `none` to have the stat clues only.

The objectives and what they pay are under `tasks:` in `config.yml`. `tasks.enabled: false`
turns objectives and personal tasks off together.

## Tablet and menus

![Tasks, meeting question, voting and sabotage menus](docs/menus-preview.png)

When a match begins every living player gets a **Crew Tablet** in the last hotbar slot.
Right-clicking it opens:

- **Tasks** (normally): the tasks you hold with their progress (hover for difficulty and reward, click to swap one),
  then one row for the crew: "Crew 3/12" (click it for the intel log) and "Goals 1/4" (hover it for the list of
  shared objectives), then the buttons, each its icon and a word: **My role**, **Stats** ([everyone's stats](#player-stats-and-clues)),
  **Sites** (the list of [sites](#sites)), **Meeting**, **Travel** (to the [checkpoint](#checkpoints)), the button of a
  [role](#roles) that has something to press (Clean, Protect, Fix ...), Morph, and Vote, Skip talk or, for the
  impostor, Sabotage. The impostor's version is headed "Fake tasks". A button is three slots wide, or four for a
  long word. A crewmate's five fit the two rows as they are; a player with more (a role with a button, an impostor)
  keeps the words of what they act with, and Stats and Sites, then Travel, stand as their icons alone.

  ![The tablet before, and with an icon and a word on every button](docs/tablet-labelled-preview.png)

  `tablet.layout: classic` brings back the layout of before: the crew meter on a row of its own, an icon for each
  objective, and icons for the buttons. Players without the HUD pack get the plain grid of items either way.
- **The meeting question** (after clicking the bell): "Call the meeting" or "Cancel".
- **The ballot** (while voting is open and you have not voted yet): one row per player with
  five or fewer candidates, two columns of name cards up to twelve, three columns of narrower
  cards (the name, without the head) up to fifteen. Click anywhere on a card to vote. With
  more than fifteen candidates the plain grid of heads is used instead.

Sneaking while right-clicking presses the role's button without opening the tablet; for a
player with no such button the tablet opens as usual.

The tablet cannot be dropped, put in a container, crafted with or lost on death, it is not
dropped when a player is eliminated, and it is removed when the match ends. It can be moved
between the player's own slots, also while a crafting table or a chest is open. Settings are
under `tablet:` in `config.yml` (`enabled`, `hotbar-slot`, `name`).

The menus are ordinary chest menus underneath. With the resource pack, the menu title paints
a custom screen over the chest and invisible items make whole rows clickable. Without it,
players get a plain chest with the same items and tooltips, and the tablet looks like a
knowledge book.

## HUD and resource pack

![The HUD strip in different match states](docs/hud-preview.png)

### Tips for new players

A player new to the game is told things when they come up, a line under the strip for a few
seconds, each once and never again (it is kept with the player, across matches and restarts):

| When | Tip |
|---|---|
| 14 seconds into their first match, unless they opened it already | Right-click your tablet to see your tasks. |
| the first time they stand near a body (not an impostor) | A body! Right-click it to report it. |
| an impostor's first kill is ready | Your kill is ready: sneak + F beside a crewmate. |
| a Sheriff's first shot is ready | Your shot is ready: sneak + F beside a player. |
| 45 seconds in, with a role that has a button | Your role has a button on your tablet. |
| four minutes in | Suspect someone? Your tablet can call a meeting. |

Never two within 25 seconds, the body aside. `hud.tips: false` turns them off, and
`/impostor tips` shows them all again to everyone online.

### What goes to chat

Chat in a match is kept to what has to be read. The count of votes is on the meeting's bar at
the top of the screen ("VOTING 0:45  Voted 3/14"), not a line per vote. A meeting opens with one
line (who called it, and who is out so far). Advancements are short and only those that say
where somebody is (`hud.advancements`):

| `hud.advancements` | In chat |
|---|---|
| `progress` (default) | the Nether and End tabs, entering the Nether, finding the stronghold and entering the End, as `We Need to Go Deeper: Aodahn_, logsbtw`. The same one made by several players within three seconds is one line |
| `all` | every advancement, in that short form |
| `vanilla` | the game's own lines |
| `off` | none |

The console is told every advancement whatever is chosen, so the log still shows who did what
and when.

During a match one compact strip sits at the top centre of the screen:

| Icon | Meaning |
|---|---|
| Clock | Time left. Yellow under 5 minutes, red under 1, grey while a meeting pauses it |
| Clipboard + bar | Crew task meter. Red while Resource Crisis jams it, green when complete |
| Person | Players still alive |
| Ghost | You have been eliminated |
| Sword (impostor only) | Kill cooldown, or a green tick when ready |
| Bolt / padlock (impostor only) | Sabotage cooldown, time left on a running sabotage, or time until the first unlock |

Everything else (meetings left, next sabotage unlock, your own task list) is on the detailed
sidebar, which each player opens and closes with `/hud`. Set `hud.style` to `sidebar` or
`both` to bring the old always-on sidebar back.

The icons come from a small resource pack that the plugin builds and hands to players when
they join. Players who turn it down, or have not finished loading it, see the same strip as
plain text on a normal boss bar.

- **Delivery.** The plugin serves the pack from its own web server on port 8765
  (`resource-pack.port`) at whatever address the player used to join. Friends joining over
  the internet need that port forwarded along with the game port. Alternatively upload
  `plugins/SpeedrunImpostor/hud-pack.zip` anywhere that gives a direct download link and
  put the link in `resource-pack.url`; re-upload it whenever the plugin is updated.
- **A resource pack of your own.** A pack that came with a lobby map, or any other, does not
  have to be uploaded anywhere: put its `.zip` in `plugins/SpeedrunImpostor/packs` and restart
  the server. The plugin's pack server hands it to every player together with its own pack,
  in the same question on joining. `pack.mcmeta` has to be at the top of the zip, not inside
  a folder, and the pack is loaded in every world, not only at spawn. Where your pack and the
  plugin's have the same file, the plugin's wins. This needs the plugin's own pack server:
  with `resource-pack.url` set, the packs in the folder are not sent.
- **Changing the art.** The textures are in `src/main/resources/pack` (`textures` for the
  strip and menu screens, `items` for the tablet and menu icons). Edit them in
  an image editor, or edit the pixel grids in `tools/make_hud_textures.py` and run it, then
  rebuild. Glyph widths are measured from the images, so no code changes are needed as long
  as each sheet keeps its cell size and cell count.
- **Boss bars.** The strip rides on a blue boss bar that the pack makes invisible. Any other
  plugin that shows a blue boss bar will lose its bar graphic (not its text) for players
  with the pack.

### Sound effects

The plugin has no audio of its own: every moment in a match plays an ordinary Minecraft
sound. To use a sound of your own for a moment, put an Ogg Vorbis file with the name below
in `plugins/SpeedrunImpostor/sounds` and restart the server. It goes into the resource pack,
and players who have the pack hear it instead of the Minecraft sound.

| File | Plays when | Who hears it |
|---|---|---|
| `reveal.ogg` | The role title comes up at the start | Everyone, the same sound for both roles |
| `kill.ogg` | The impostor eliminates someone | The killer and the victim only |
| `victory.ogg` / `defeat.ogg` | The match ends | Each player hears whether their own side won |
| `meeting.ogg` | The emergency button is pressed | Everyone |
| `report.ogg` | A body is reported | Everyone |
| `countdown.ogg` | Each of the last 5 seconds of the discussion (a beep without a file) | Everyone |
| `voting.ogg` | Voting opens | Living players |
| `vote.ogg` | A vote is cast (silent without a file) | The voter only |
| `eject.ogg` | Someone is voted out | Everyone |
| `skip.ogg` | The vote ends with nobody voted out | Everyone |
| `task.ogg` | You finish a task | You only |
| `milestone.ogg` | The crew's tasks reach a milestone | Everyone |
| `sabotage.ogg` | A sabotage begins | Everyone |

- **Format.** The file must be Ogg Vorbis; a renamed mp3 or wav is turned down with a
  console warning. Mono or stereo both work.
- **Volume.** They play on the Master volume slider and follow the player, so they do not
  fade when someone walks away or is teleported to a meeting.
- **Who hears them.** Only players who accepted the pack. Everyone else keeps the Minecraft
  sounds. Players get a changed pack the next time they join.
- **Hosting the pack yourself.** If you use `resource-pack.url`, upload the new
  `hud-pack.zip` after changing the folder.
- **Switching them off.** `resource-pack.sounds: false` ignores the folder.
- **Rights.** The files stay on your server and are not part of the plugin. If they come
  from a game or another creator, keep them to private matches and do not publish the pack.

### Faces on the locator bar

The locator bar, the strip above the hotbar that shows where the other players are, draws
each player's **face** in place of a coloured dot (`hud.locator-heads`, on by default).

- **Where the faces come from.** A resource pack cannot look a skin up, so the plugin makes a
  second small pack out of the players' skins. The first time a player joins, the server
  fetches their skin from `textures.minecraft.net`, where the game gets it too, cuts the face
  out and keeps it in `plugins/SpeedrunImpostor/faces`. A player it cannot fetch a skin for
  gets a simple drawn face in a colour of their own.
- **When the pack is sent.** Together with the HUD pack when a player joins. When somebody new
  joins, the pack has a new face in it and everyone loads it again, which takes a second or
  two; during a match that waits until `/impostor reset`, and the newcomer is a plain dot
  until then.
- **It shows the look, not the player.** A Morphling in someone's shape shows that player's
  face, and Identity Scramble swaps the faces along with the skins.
- **Ghosts are not on the bar.** Neither is a Wraith who has left their body: the body is,
  with the face the Wraith showed.
- **No name tags, no faces.** While name tags are hidden, by the Hidden Names sabotage or by
  `match.hide-nametags`, everyone is the same white dot.
- **What it needs.** `resource-pack.enabled` and the plugin's own pack server. With
  `resource-pack.url` set the bar keeps its coloured dots, because the faces pack changes
  whenever somebody new joins and cannot be uploaded by hand. A player who turned the pack
  down sees plain dots.

## Emergency meetings

Each player may call `meeting.calls-per-player` emergency meetings per match (default 1),
from anywhere, including the Nether and the End:

- the **bell** in the tablet's tasks menu, which opens a "Call the meeting / Cancel" screen
  so a stray click cannot spend the call;
- `/meeting`, which calls it straight away;
- the button at spawn, which asks first like the bell.

A used call does not come back, and nobody can call one during the first
`meeting.emergency-cooldown-seconds` (60) of the match or that long after another meeting.
Reporting a body is separate and unlimited.

Set `meeting.calls-per-player: 0` for the older rule: the whole lobby shares
`meeting.emergency-meetings` (3), and they can only be called at the button unless
`meeting.call-anywhere` is `true`.

During a meeting:

- **Eliminated players are brought to the room** so they can listen (with proximity voice
  chat they hear the discussion), and are put back where they were watching from when it
  ends. `meeting.bring-spectators: false` leaves them where they are.
- **Potion effects are paused.** Players keep ticking while the world is frozen, so a fire
  resistance potion would otherwise run down during the talk. Every effect has as much time
  left after the meeting as it had when the meeting began (`meeting.pause-potion-effects`).

When a meeting ends, every living player is blind for `meeting.blindness-after-seconds` (5).
Players come back to where they stood, often side by side, and without this the crew can
simply watch where the impostor walks off to. `meeting.blind-impostors: false` lets the
impostor see during those seconds; `0` seconds turns the blindness off. A meeting whose vote
ends the match blinds nobody.

## Checkpoints

The checkpoint is where the run has got to. It moves to the spot where each crew objective is
completed (the Nether portal, the fortress, the bastion, the stronghold), and to the End
portal when the first player goes through it. Everyone is told: "Checkpoint: the bastion."

In order, on a normal run:

| Checkpoint | Set when |
|---|---|
| The Nether portal | the first player enters the Nether |
| The fortress, the bastion | each is found, in whichever order |
| **The blind** | the first player leaves the Nether through a portal after both the fortress and the bastion are done. It is where they come out in the overworld. `checkpoints.blind: false` leaves it out |
| The stronghold | it is found |
| The End portal | the first player goes through it |

Leaving the Nether earlier (before both objectives are done) does not make a blind, and once it
is set, later trips through a portal do not move it.

With `tasks.enabled: false` there are no crew objectives on the tablet, but the checkpoints
still come in the same order: the objectives are watched for quietly, with no line in chat for
them and no reward, only the "Checkpoint:" line.

- **Dying takes you there.** After the first checkpoint, a player who dies respawns at it
  rather than at world spawn, so nobody has to be teleported back to the group by hand.
  `checkpoints.override-beds: false` lets a player's own bed or respawn anchor win.
- **The tablet takes you there too.** The tasks menu has a **Go to the checkpoint** button
  (the compass left of the objectives), so nobody has to die to catch up. Each player can
  use it once every `checkpoints.teleport-cooldown-seconds` (120).
  `checkpoints.tablet-button: false` removes the button.
- **With `match.keep-inventory: true`** dying costs no items, so it costs a moment instead:
  the player waits `checkpoints.respawn-countdown-seconds` (30) as a spectator held in place,
  with a countdown on screen, and then plays on. A meeting called during the wait ends it.
  With keep-inventory off there is no wait.
- **Everyone can see who is waiting.** The waiting player is looking at the spot they will
  come back to, so the others there are shown a figure of them standing on it, with their
  name and "Respawning in 12" above it. Several at once stand side by side. The name is left
  out while name tags are hidden. `checkpoints.show-respawning: false` turns the figures off.
- **Waiting players and the eliminated are kept apart.** Both are spectators for the moment,
  and a proximity voice mod lets spectators talk to each other. So that a waiting player
  cannot hear from the dead who killed them, the two are hidden from each other for the
  length of the wait. See [voice chat](#things-the-plugin-cannot-enforce).

`checkpoints.enabled: false` turns all of it off: deaths lead to world spawn or a bed as in
the normal game.

## Structure compass

An optional compass that points to the nearest structure. It is off until you turn it on:

```yaml
structure-compass:
  enabled: true
```

Every living player, the impostor too, is given one when the match starts. It looks enchanted
and is named, so it is not mistaken for an ordinary compass.

- **The needle points to the nearest structure of one kind.** It works in the Nether as well,
  where an ordinary compass only spins.
- **Hold it** to see what it points to and how far away that is: `Bastion | 143 blocks`, or
  `right here` once you are within about 30 blocks.
- **Right-click** to choose what it points to. A screen opens with an item for each kind of
  structure in the dimension you are in: in the overworld Village, Ruined portal, Shipwreck,
  Buried treasure, Desert temple, Pillager outpost and, later, Stronghold; in the Nether,
  Bastion, Fortress. Hover over one for its name, click it and the compass is on it. The one
  it is on now glows, and the screen says how far that is. It remembers the choice for each
  dimension. Right-clicking a chest or a door with it in hand still opens the chest or door.
- **Sneak and right-click** to move on to the next kind without the screen. With
  `structure-compass.menu: false` a plain right-click does that, and there is no screen.
- **The stronghold comes after the blind.** It is left out until a player leaves the Nether
  through a portal with the fortress and the bastion objectives done (or the stronghold has
  been found another way). Everyone is told at that moment, and every compass turns to it.
  `structure-compass.stronghold-after-blind: false` has it there from the first minute.
  Until then it is on the screen, greyed out, and a click on it does nothing.
- If there is none of that kind in reach the needle spins and it says `none found nearby`.
- It cannot be dropped, put in a chest, crafted with or lost on death, like the tablet.

The kinds are a list in `config.yml`, per dimension, so you decide what it can find. Take the
Stronghold line out if the crew should find it with eyes of ender. Each kind has an item that
stands for it on the screen, a bell for a village, an eye of ender for the stronghold; add
`icon` to a line to choose another, as in `{name: Village, structure: village, icon: EMERALD}`.
Indent the lines with spaces: a tab anywhere in `config.yml` makes the server ignore the
whole file.

```yaml
structure-compass:
  hotbar-slot: 8
  show-distance: true          # false = no number of blocks
  menu: true                   # false = a right-click moves on to the next kind, no screen
  stronghold-after-blind: true # false = the stronghold is on the compass from the start
  targets:
    overworld:
      - {name: Village, structure: village}
      - {name: Ruined portal, structure: ruined_portal}
      - {name: Shipwreck, structure: shipwreck}
      - {name: Buried treasure, structure: buried_treasure}
      - {name: Desert temple, structure: desert_pyramid}
      - {name: Pillager outpost, structure: pillager_outpost}
      - {name: Stronghold, structure: stronghold}
    nether:
      - {name: Bastion, structure: bastion}
      - {name: Fortress, structure: fortress}
    end: []
```

`structure` is the start of a structure id, so `village` covers every kind of village. The
position is where the game's own `/locate` puts the structure, which is its first chunk and
not always its middle.

## Meeting room and emergency button

With nothing configured the plugin builds a lit platform in the sky above the match world's
spawn for meetings and places the emergency button on the ground at spawn, where players
start. Both are removed when the match ends. Players who die never respawn on the platform.

To use your own meeting room, stand in it and run `/impostor set room`; it can be in the
lobby world. `/impostor set button` and `/impostor set fallback` only apply when matches are
played in the server's own world (`world.fresh-each-match: false`), because a new match
world has no builds in it.


## Lobby

The lobby is the server's own world, where players wait while each match gets worlds of its
own (`world.fresh-each-match`). A few things hold there and nowhere else, for everyone who
stands in that world and is not in a match:

```yaml
lobby:
  peaceful: true        # the lobby world is kept on peaceful: no monsters, no hunger
  pvp: false            # players in the lobby cannot hurt each other
  hunger: false         # nobody gets hungry there, and whoever arrives hungry is fed
  clear-inventory: true # whoever comes back from a match comes back with nothing
  gravity: 1.0          # 1.0 = as everywhere; 0.225 = the float of a space lobby
  datapacks-off-in-match: auto   # the lobby map's datapacks, switched off while a match is on
  void-rescue:
    enabled: false      # a lobby that hangs in the void: whoever falls below below-y
    below-y: 55         # is put back at the world's spawn point
```

- **Peaceful, no fighting and no hunger** are how it is unless you change it. The match worlds do not
  become peaceful with the lobby: they are made on the difficulty the server's world had
  before, or on `world.difficulty` if you name one.
- **Back from a match with empty hands.** A player who took part in a match has the
  inventory, the armour and the other hand emptied when they are back in the lobby: after
  `/impostor reset`, and when they join again after a restart that ended their match. Players
  who only watched keep what they had, and a hat is put back at once.
  `lobby.clear-inventory: false` lets everyone keep what they carried.
- **Gravity and the rescue** are for a lobby map that wants them, and off until you set them.
- **None of it goes into a match.** A player who is taken into a match has the game's own
  gravity from that moment, and the lobby's again when they are back.

**A lobby map with a datapack of its own.** Maps of this kind often bring a datapack that
does these things itself: low gravity, a hat, a rescue from the void. A datapack acts on
every player in every world, the match worlds too, every tick: left alone, its float and its
hats go into the speedrun, and its hat takes the place of a helmet a player puts on.

- **It is switched off while a match is on** (`lobby.datapacks-off-in-match`). With `auto`,
  which is how it is unless you change it, the plugin looks through the datapacks in the
  world's `datapacks` folder and takes every one with a function that sets gravity. It is
  switched off when a match is started, before the match world is made, and on again when no
  match is on and no match world is left: after `/impostor reset`. A list of folder names
  (`[among_us_space]`) names the datapacks yourself; `[]` leaves all of them on.
- **Each switch makes the server read its datapacks again**, as `/datapack disable` does. That
  takes a second or two, and the match starts when it is done. Players who stay in the lobby
  during a match keep the hat and the float they had.
- **A server that stops in the middle of a match** has the datapack on again a few seconds
  after the next start. If you take the plugin out while a match world exists, switch it on
  yourself: `datapack enable "file/<its folder name>"`.
- **A gravity that is set all the same is cancelled out** for everyone who is in a match: by a
  datapack you left on, or one the plugin did not know. The console then says once that
  something is setting the players' gravity, with the names of the datapacks that are on.
- With `lobby.gravity` left at 1.0 the lobby keeps the float the datapack gives it; with a
  gravity set there, the lobby has that one and not the two on top of each other.

With `world.fresh-each-match: false` a match is played in the lobby world itself, and none of
this is applied.

## The game room

Optional, and off until you make one: a part of the lobby that says who plays. Whoever stands
in it when a match starts is in the match. Everyone else stays in the lobby, with their hats
and their courses, and gets nothing of the match: no chat, no titles, no sounds, no HUD. So a
server can have people who only hang about, and the players start a match themselves, without
an admin.

Stand in the lobby and make it:

| Command | What |
|---|---|
| `/impostor gameroom box` | The room is your WorldEdit selection (the wand, or `//pos1` and `//pos2`). |
| `/impostor gameroom region <name>` | The room is a WorldGuard region of the world you stand in, whatever its shape. Tab lists the regions. |
| `/impostor gameroom pos1`, `pos2` | Without either plugin: the box between two corners you stand in. |
| `/impostor gameroom button` | The block you look at starts a match. Any block: a button, a lectern, a bell. |
| `/impostor gameroom display` | A text floats where you stand: "3 players inside", "Starting in 12", "Match in progress". |
| `/impostor gameroom on`, `off` | Off, a match takes everyone, as it does without a room. |
| `/impostor gameroom seat` | Stand on a cushion: while a match is on, a copy of one of its players sits there, facing as you face. Once for each cushion. |
| `/impostor gameroom lectern` | The block you look at opens the choice of [presets](#what-kind-of-match-presets). Any block; a lectern looks the part. |
| `/impostor gameroom preset <name>` | Sets the preset from the console, or as an admin from anywhere. |
| `/impostor gameroom clear <room\|button\|display\|seats\|lectern>` | Takes one of them away. |
| `/impostor gameroom` | What is set, who is in the room now, and these commands. |

How a match starts:

- **The button.** A player who stands in the room right-clicks it. With `match.min-players`
  in the room a countdown starts (`lobby.game-room.countdown-seconds`, 15), everyone on the
  server is told ("Eldor is starting a match in 15 seconds. Step into the game room to play.",
  `lobby.game-room.message`), and whoever is in the room when it ends plays. The players in
  the room see the count on their screen for the last seconds.
- **Calling it off.** Whoever pressed the button, or an admin, presses it again. It is also
  called off when players step out and too few are left.
- **`/impostor start`** starts at once, with whoever is in the room. `force` ignores the
  minimum, as ever.
- **Creative counts.** Whoever is in the room plays, in creative too. Only spectator mode is
  for watching. After the match a player has the game mode they had in the lobby.

The floating text, and the line over the hotbar of everyone in the room, say how many are in
it and what a match needs. During a match they say how long it has been on and with how many,
and how many are waiting in the room for the next.

While a match is on:

- **The lobby and the match are apart.** The living of a match do not get the lobby's chat,
  and the lobby does not get theirs. Ghosts talk among themselves, as before, and not to the
  lobby, which could pass it on.
- **Whoever joins the server arrives in the lobby**, and can step into the room for the next
  match. Without the room a newcomer is made a spectator of the match.
- **Nobody of the lobby and nobody of the match can hurt each other**, and during a meeting
  the living of the match do not see the players of the lobby
  (`lobby.game-room.hide-from-meetings`): a meeting room that is part of the lobby map is not
  theirs to stand about in. The lobby can watch the meeting.
- **The lobby map's datapack is off**, for everyone, as it is in every match (see
  [Lobby](#lobby)). The float it gives is kept up by the plugin for those in the lobby;
  whatever else the datapack does in the lobby waits until the match is over.

### What kind of match: presets

The players of the room choose what the next match is. A right-click on the lectern
(`/impostor gameroom lectern`) opens a screen with a row for each preset, the chosen one in
green, and a last row that switches the Jester on and off. A click chooses, and the room is
told ("Carol set the next match to Chaos: ..."). The floating text and the line over the
hotbar say "Next match: Chaos", and everyone in the match is told as it starts.

![The lectern's screen: Beginner, Balanced (the next match) and Chaos, and the Jester's switch](docs/gameroom-presets.png)

| Preset | What it changes |
|---|---|
| **Beginner** | No special roles; 60 seconds between two kills and no kill in the first two minutes; 180 seconds between two sabotages, and eliminated impostors do not sabotage; two impostors only from 10 players on |
| **Balanced** | Nothing: the match as `config.yml` has it |
| **Chaos** | Four crew roles and every impostor with a role; 30 seconds between kills, the first after 30; 60 seconds between sabotages; two impostors from 6 players on, three from 10 |

- **A preset is a list of settings of `config.yml`** (`lobby.game-room.presets`): a name, a
  line about it, an item as its icon, and under `settings:` any setting of the file with the
  value it has in that kind of match. Change the three, take one out, add your own (up to
  five fit the screen). A setting that does not exist is named in the console and left out.
- **They hold for the match and no longer.** The settings are laid over `config.yml` as the
  match starts and taken off when it is over. Nothing is written into the file, and what you
  set there is what Balanced, and every setting a preset does not name, goes by.
- **Who chooses.** Anyone who stands in the room, until the countdown starts; from then on,
  and during a match, the lectern only shows. `presets-by-players: false` leaves the choice
  to admins. `/impostor start` uses the chosen preset too.
- **The Jester** is `roles.jester.enabled`, the same switch as `/impostor roles jester on`:
  it stays as it was left, for every preset that deals roles. In one that has no special
  roles (Beginner) the row says so and does nothing.

### Who is away playing, and watching them

While a match is on, a copy of each of its players stays in the room: their skin, their name,
their hat, and under the name "In the match. Click to watch". The lobby sees at a glance who
is playing.

- **They sit on your cushions.** Stand on a cushion and run `/impostor gameroom seat`, once
  for each. The copies take the seats in that order, facing the way you faced; with more
  players than seats the rest stand where they stood when the match took them, and with no
  seats they all do. A copy that sits a little into the cushion, or hovers over it, is put
  right with `lobby.game-room.seat-offset` (blocks; 0.1 raises them all by a tenth).
- **A click takes you to watch.** A player of the lobby who hits or right-clicks a copy is
  taken into the match as a spectator, beside that player (or, when that one is out of the
  match, beside another). A watcher is what a ghost is: they get the match's HUD and chat,
  are heard by the ghosts and not by the living, and `/spectate` jumps from player to player.
- **`/lobby` brings them back** to where they stood, in the game mode they had. So does the
  end of the match.
- The players of the match do not see their own copies, should a meeting bring them into the
  room.
- `lobby.game-room.stand-ins: false` has no copies, and `spectate: false` has them without
  the click.

After a match everyone is brought back to the lobby and the match world is deleted, by itself:
`lobby.game-room.return-seconds` after the result (30; 0 = only with `/impostor reset`). The
button does nothing until then. The vote for a new seed is not touched by any of this: the
same players go on in the new world.

One match at a time. A second room, or a match beside a match, is not what this is.

## Lobby hats

Optional, and off until you turn it on: hats for the players waiting in the lobby.

```yaml
hats:
  enabled: true
```

- **Everyone in the lobby world who is not in a match wears a hat.** A player who has never
  picked one gets the next from the list, so a full lobby is a mix of colours, and keeps it
  from then on.
- **The hat station.** A right-click on it opens a screen with every hat; click one and it is
  on your head. The station is a box of blocks of your lobby build, given by two opposite
  corners in `hats.station`.
- **It cannot be taken off or dropped.** A hat has the curse of binding (without the shimmer),
  and is not left behind on death.
- **Nobody wears one in a match.** The head is for a helmet there, and a hat would tell a
  disguised impostor from the player they are copying. The hats are back when the players
  are back in the lobby.

A hat is an item model from a resource pack. The list that ships is the twelve crewmate hats
of a lobby map's pack (models `space:crewmate_red` and so on) and, as a stand-in until there
are more, a frog (`minecraft:frog_spawn_egg`, which every player has). Put the pack's `.zip`
in `plugins/SpeedrunImpostor/packs` ([HUD and resource pack](#hud-and-resource-pack)) and the
plugin hands it to the players itself. Without that pack the crewmate hats show as black and
purple cubes: take them off the list, or add the pack.

To add a hat, add the model to your pack (`assets/<namespace>/items/<name>.json`) and a line
to the list:

```yaml
hats:
  world: ""                    # where hats are worn; empty = the server's main world
  station:
    from: [-31, 74, -7]        # two opposite corners of the blocks that open the screen
    to: [-30, 76, -6]
  list:
    - {id: red, name: Red Crewmate Hat, color: "#d52c35", model: "space:crewmate_red"}
    - {id: frog, name: Frog, color: "#6fae3d", model: "minecraft:frog_spawn_egg", default: false}
```

`default: false` keeps a hat for those who pick it: it is never handed out by itself.

If the lobby map came with a datapack that puts hats on players too, the two get along in
the lobby: the plugin's hats carry the mark that datapack looks for. Such a datapack acts in
every world, the match worlds too, which is why the plugin switches it off while a match is
on; see [Lobby](#lobby).

## Lobby courses

Parkour in the lobby, against the clock. A course is a name, the pressure plates that start
its clock, the ones that stop it, and a board in the air with its three best times. You make
one in the game, standing on each plate in turn; nothing goes in `config.yml`, and there can
be as many courses as you like.

| Command | Standing where | What it does |
|---|---|---|
| `/impostor course <name> start` | On a pressure plate | That plate starts the clock of the course. A course can have several. |
| `/impostor course <name> end` | On a pressure plate | That plate stops the clock. |
| `/impostor course <name> checkpoint` | On the spot | That spot becomes a checkpoint of the course. A course can have as many as you like. |
| `/impostor course <name> checkpoint list` | Anywhere | The checkpoints, numbered, with where they are. `checkpoint clear` takes them all off. |
| `/impostor course <name> spawn` | Where starting over should put players, facing the course | Sets the course's starting point. Without one it is two blocks behind the start plate. `spawn clear` goes back to that. |
| `/impostor course <name> rename <new name>` | Anywhere | Gives the course a new name. Spaces and capitals are kept for the board; commands use it with underscores. |
| `/impostor course <name> board` | Where the board should hang | Puts up the board of the three best times. It turns to face whoever looks at it. |
| `/impostor course <name> top` | Anywhere, or the console | The ten best times. |
| `/impostor course <name> reset` | Anywhere | Wipes the course's times. |
| `/impostor course <name> remove` | Anywhere | Removes the course: plates, board and times. |
| `/impostor course` | Anywhere | Lists the courses. |

The same `start` or `end` command on a plate that already is one takes it off again. A plate
belongs to one course. The same goes for `checkpoint` on a spot that already is one.

- **The clock** shows above the hotbar while you run. It is set to zero for as long as you
  stand on a start plate, so it runs from the step off it, and stepping on a start plate
  again starts over.
- **Checkpoints** are spots, not plates. A runner has to come within a block of every one of
  them, in any order, for the end plate to give a time; on the end plate with one missed, they
  are told which, and the clock keeps running so they can fetch it. Only the runner sees the
  checkpoints still to reach, as green sparkles, and the clock shows how many are done.
- **Going back.** On a start plate a runner gets an item in the last hotbar slot (when it is
  free). Right-clicking it, or `/checkpoint`, takes them back to the last checkpoint they
  reached, facing the way the admin faced when setting it, or to the starting point. The clock
  keeps running. The item cannot be dropped or put away.
- **Falling off.** A runner who falls below the lowest part of the course and is teleported
  up, by the lobby map's datapack, a command block or the plugin's void rescue, lands on their
  last checkpoint instead of where that teleport goes. Somebody teleported without falling (a
  command-block pad, `/tp`) goes where the teleport says.
- **Starting over.** Sneaking and right-clicking the item, or `/checkpoint start`, puts you at
  the course's starting point with the clock stopped; it starts again from the plate. The
  starting point is two blocks behind the start plate you used, on the side away from the
  first checkpoint (or the end), facing the course, unless an admin set one with `spawn`.
  You keep the course and the item after the end plate, so a right-click then starts it over,
  until you step on another course's start plate, which makes that one yours. Going into a
  match takes the item away.
- **Renaming** keeps the plates, checkpoints, board and times.
- **At the end plate** you are told your time, your own best and your place. Only your best
  time on each course is kept. A new time among the best three is announced to the lobby and
  goes on the board at once.
- **Only in the lobby.** Nobody who is in a match is timed, and a run ends when its runner is
  taken into one.

The courses, their checkpoints and the times are kept in `plugins/SpeedrunImpostor/courses.yml`.

## Piglin trades

During a match, piglins use the table under `piglin-trades:` in `config.yml` instead of the
game's own. Each trade picks one line by weight. The default is the table of Java 1.16.1, the
version most speedruns are played on:

| Item | Amount | Chance |
|---|---|---|
| Enchanted book (Soul Speed) | 1 | 1.18% |
| Iron boots (Soul Speed) | 1 | 1.89% |
| Iron nugget | 9-36 | 2.36% |
| Splash potion of Fire Resistance | 1 | 2.36% |
| Potion of Fire Resistance | 1 | 2.36% |
| Nether quartz | 8-16 | 4.73% |
| Glowstone dust | 5-12 | 4.73% |
| Magma cream | 2-6 | 4.73% |
| Ender pearl | 4-8 | 4.73% |
| String | 8-24 | 4.73% |
| Fire charge | 1-5 | 9.46% |
| Gravel | 8-16 | 9.46% |
| Leather | 4-10 | 9.46% |
| Nether brick | 4-16 | 9.46% |
| Obsidian | 1 | 9.46% |
| Crying obsidian | 1-3 | 9.46% |
| Soul sand | 4-16 | 9.46% |

Current versions of the game give pearls on about 2% of trades, and 2-4 of them.

`/impostor trades` lists the chances the server is using right now, and `/impostor trades
10000` also plays that many trades out and shows how often each line came up.

A `config.yml` written by an earlier version of the plugin still holds the old, more generous
table (pearls on 20% of trades, plus a guarantee every 6 trades). `/impostor trades reset`
replaces the table and the guarantee in the file with the defaults above.

`pearl-guarantee: 6` would mean never more than five trades in a row without pearls; the
default `0` leaves it to chance, as 1.16.1 does. A line can carry `potion: FIRE_RESISTANCE`
or `enchant: SOUL_SPEED` (random level, stored in the book for an enchanted book). Set
`piglin-trades.enabled: false` to leave piglins alone.

## Settings worth knowing

### The settings menu

`/impostor settings` opens the settings in a menu, for admins only (`speedrunimpostor.settings`,
which comes with `speedrunimpostor.admin`). It has ten pages: Match, Kills and bodies, Meetings,
Sabotages (a page for each), Roles (a page for each), Tasks (with the task mix), Sites (with the
Parkour House and the open bounties), Extras (the structure compass, the seed vote, checkpoints,
piglin trades, the tablet and the HUD), World and Lobby.

- **A switch** changes with a click. **A number** goes up with a left-click and down with a
  right-click, by more with shift. **A word** (such as the HUD style) goes to the next one
  with a left-click and back with a right-click. **Q** (the drop key) puts the default back.
- Each item shows the value now, the default, what the setting does, and the line of the file
  it is.
- **A change is written to `config.yml` or `tasks.yml` at once**, on that one line: the comments
  and the rest of the file stay as they are. Outside a match the plugin reads it a moment
  later. **During a match** the change waits until the match is over, so a running match is
  never changed halfway; the admins are told when it takes effect.
- A `tasks.yml` you have only changed in the menu is still replaced by a new version's when
  you update the plugin, with your changes made again in the new file.
- Lists (the seeds, the task pool, the piglin trades, the hats, the structure compass's
  targets) are not in the menu: they stay in the files.

### Settings in the files

| Setting | Default | Why you might change it |
|---|---|---|
| `match.win-scene-seconds` | `10` | After a crew or impostor win, how long everyone stands in the meeting room with the winners in the middle. `0` = no scene. |
| `match.crew-wins-when-impostors-gone` | `false` | `true` = the crew wins as soon as no impostor is left in the match, instead of having to go on and kill the dragon. A match that never had an impostor (a test alone) is not ended by it. |
| `match.hide-tab-list` | `true` | Spectators show in italics in the tab list, which would reveal deaths early. This hides participants from each other's list. |
| `match.hide-nametags` | `false` | Name tags are visible through walls; hiding them makes kills harder to witness. |
| `world.inverted-world-mode` | `false` | Swap the Overworld and Nether contents in fresh match worlds (Minecraft 26.3). See [Inverted Realms](#inverted-realms-optional). |
| `world.custom-generation.enabled` | `true` | `false` = normal generation without the plugin's custom starting structures and landscaping. Inverted World Mode is independent. Read when a match world is made. See [Custom world generation](#custom-world-generation). |
| `world.custom-generation.seed-types` | all five | What a match may start next to: `village`, `shipwreck`, `buried-treasure`, `ruined-portal`, `desert-temple`. One is picked for each match. `[]` = none. |
| `world.custom-generation.stronghold-distance` | `[400, 600]` | How far from the game's nearest stronghold the match starts: nearest and furthest. `0` = near the middle of the world. |
| `world.border-size-chunks` | `64` | The width of the world border. `0` = none. See [World border](#world-border). |
| `world.custom-generation.structure-distance` | `100` | How far from a village, ruined portal or desert temple the match may start. `0` = right beside it. |
| `world.custom-generation.iron` | `4` | Iron ingots the first chest opened in that structure holds at least. |
| `world.custom-generation.lava-pools` | `1` | Pools of lava made within eight chunks of the start. |
| `world.custom-generation.lava-pools-when-off` | `true` | The lava pools are made even with `custom-generation.enabled: false`, and nothing else is added then. |
| `world.custom-generation.wood` | `true` | Trees are planted by the start where there are none. |
| `world.custom-generation.nether-structures` | `true` | A fortress and a bastion within 12 chunks of where the players come out in the Nether. |
| `world.custom-generation.nether-open` | `true` | Half of what lies under rock of those two is opened up. |
| `match.reset-advancements` | `true` | Every player's advancements are taken back when a match starts, so each run earns and announces them again. |
| `roles.morphling.enabled` | `true` | Whether an impostor can be dealt the Morphling, who has the disguise. See [Morph](#morph). `morph.enabled` is no longer read. |
| `sabotage.abilities.scramble.enabled` | `false` | The Identity Scramble sabotage. |
| `sabotage.cooldown-seconds` | `120` | The wait between any two sabotages. |
| `sabotage.ghost-sabotage` | `true` | An eliminated impostor can go on sabotaging. |
| `sabotage.ghost-needs-living-impostor` | `false` | `true` = only while another impostor is still alive. |
| `sabotage.ghost-cooldown-seconds` | `75` | The eliminated impostors' own wait between two of their sabotages. |
| `match.keep-inventory` | `true` | Dying to lava, mobs or a fall costs no items or levels, only the respawn wait. `false` drops items as in the normal game. Players the impostor eliminates always drop everything. |
| `match.impostor-repeat-weight` | `0.35` | How strongly the impostor role is spread round. `1.0` is plain chance, `0` a strict round. See [Who is the impostor](#who-is-the-impostor). |
| `tasks.locks.enabled` | `false` | `true` = no Nether portal lights and no eye goes into the End portal until the crew has done enough tasks. See [Split locks](#split-locks). |
| `tasks.locks.nether`, `tasks.locks.end` | `"25%"`, `"75%"` | What each lock takes: a share of the crew meter or a number of tasks. `0` = no lock. |
| `tasks.special-reward` | `none` | `three-names` = two of the crew objectives also name three players, at least one of them no impostor. |
| `hud.locator-heads` | `true` | The players' faces on the locator bar in place of coloured dots. See [Faces on the locator bar](#faces-on-the-locator-bar). |
| `hud.notices` | `screen` | Where clues, structure pointers and "new task" notes are shown: `screen` (a line near the top for a few seconds), `chat` or `both`. The tablet's intel log keeps them either way. |
| `hud.notice-seconds` | `10` | How long such a line stays on the screen. |
| `hud.alive-count` | `found` | When a kill lowers the "Alive" count: `found` (a crewmate is near the body, or a meeting), `meeting` (only at a meeting) or `instant`. |
| `kill.body-found-range` | `8.0` | How close a living crewmate has to come for a body to count as found. `0` = only a meeting counts. |
| `meeting.skip-discussion` | `majority` | Who has to ask before the discussion is cut short: `majority` (more than half of the living), `all`, or `off`. |
| `meeting.blindness-after-seconds` | `5` | Blindness for everyone when a meeting ends. `0` for none. |
| `meeting.blind-impostors` | `true` | `false` lets the impostor see during that time. |
| `meeting.reveal-role-on-eject` | `true` | A vote-out says "They were the Impostor" or "They were not the Impostor". `false` = "Their role remains a mystery": nothing is given away. |
| `meeting.reveal-special-role-on-eject` | `false` | `true` = the voted-out player's role is named too: "They were the Impostor (Janitor)". Only together with `reveal-role-on-eject: true`. |
| `checkpoints.blind` | `true` | The checkpoint where the crew leaves the Nether. See [Checkpoints](#checkpoints). |
| `lobby.peaceful` | `true` | The lobby world is kept on peaceful. Match worlds keep the server's difficulty. See [Lobby](#lobby). |
| `lobby.pvp` | `false` | Whether players in the lobby can hurt each other. |
| `lobby.hunger` | `false` | Whether players get hungry in the lobby. |
| `lobby.gravity` | `1.0` | Gravity in the lobby, as a share of the game's own. Never in a match. |
| `lobby.void-rescue.enabled` | `false` | Puts back at spawn whoever falls below `below-y` in the lobby. |
| `world.difficulty` | empty | The difficulty of match worlds. Empty = what the server's world was on. |
| `hats.enabled` | `false` | Hats in the lobby, and a station to pick one at. See [Lobby hats](#lobby-hats). |
| `structure-compass.enabled` | `false` | A compass for every player that points to the nearest structure. See [Structure compass](#structure-compass). |
| `structure-compass.menu` | `true` | A right-click with the compass opens a screen to pick a kind of structure from. `false` = it moves on to the next kind. |
| `structure-compass.stronghold-after-blind` | `true` | The compass leaves the stronghold out until the crew has left the Nether for it. |
| `match.announce-impostor-count` | `true` | Everyone is told at the start how many impostors the match has; `/roles` repeats it. |
| `meeting.pause-match-timer` | `true` | Meetings do not eat into the 40 minutes. |
| `meeting.freeze-world` | `true` | Mobs, furnaces and the dragon stop while everyone is away. |
| `meeting.eject-animation` | `true` | The player voted out is shot out of the room for everyone to watch, and the verdict comes when they are gone; the Jester goes up like a firework. `false` = a ghost at once. |
| `meeting.pause-potion-effects` | `true` | Potion effects have as much time left after a meeting as before it. |
| `meeting.bring-spectators` | `true` | Eliminated players are brought to the meeting room to listen, then put back. |
| `checkpoints.respawn-countdown-seconds` | `30` | The wait before respawning when keep-inventory is on. `0` for none. |
| `checkpoints.show-respawning` | `true` | Everyone sees a figure of a player who is waiting to respawn, where they will come back. |
| `checkpoints.teleport-cooldown-seconds` | `120` | How often a player may use the tablet's checkpoint button. |
| `resource-pack.sounds` | `true` | Sound files in `plugins/SpeedrunImpostor/sounds` replace the Minecraft sounds for players with the pack. |
| `kill.cooldown-seconds` | `45` | Raise it if the impostor wins too often. |
| `kill.log-attempts` | `true` | Writes every kill, and every try that did not work with its reason, to the server console. It names the impostor to whoever reads the console during a match. |
| `kill.body-pose` | `SLEEPING` | How the body lies: `SLEEPING`, `SWIMMING`, `STANDING`, `SNEAKING`. |
| `kill.body-highlight-range` | `8.0` | Players this close to a body see it outlined, through blocks too, with a "Right-click to report" label. `0` turns it off. |

## Things the plugin cannot enforce

- **Voice chat.** Ghosts are cut off from in-game chat and private messages, but Discord or
  a voice mod has to be handled by the host. With a proximity voice mod such as Simple Voice
  Chat, this is what the plugin's game modes lead to:
  - The living do not hear the eliminated, and the eliminated hear everyone near them.
  - The eliminated hear each other.
  - A player waiting to respawn hears the living near them, but not the eliminated, and
    nobody hears them until they are back. The plugin arranges this by hiding waiting players
    and the eliminated from each other; the voice mod only plays a voice to players whose
    game has the speaker in view. This follows from the mod's source for 26.3 and from what
    each player's game is sent, which is tested; it has not been tried with the mod running.
  - Voice **groups** are outside all of this: a living player and an eliminated one in the
    same group can always talk. Switch groups off in the voice mod's settings if that matters.
- **Indirect griefing.** PvP damage between players is blocked, but lava buckets, TNT and
  similar tricks are ordinary Minecraft and are left to your rules.
- **Disconnects.** A living player who is offline for more than `disconnect.grace-seconds`
  is removed from the match. This applies to the impostor too, and their role is not
  announced. If everybody drops at once (a network problem or a frozen server), the match
  waits with its clock stopped for up to `disconnect.abandon-after-seconds` and carries on
  when the first player is back. If a match is interrupted by a crash or restart it is
  aborted cleanly on the next start (match world deleted, ghosts restored); it is not resumed.

## Website

`website/` is the plugin's wiki: a page for every role, the rules and abilities, the guide for
server owners and the changelog. It is a [VitePress](https://vitepress.dev) site, deployed by
Vercel from this repository on every push (`vercel.json` at the top of the repository says how).

Most of it is not written twice. `website/scripts/gen.mjs` runs before every build and makes:

| Pages | From |
|---|---|
| Abilities and rules, and most of the pages for server owners | The sections of this README, one page each |
| Hosting guide | `docs/HOSTING.md` |
| Changelog | `CHANGELOG.md` |
| The version and the server requirements shown on the site | `pom.xml` and the top of this README |

So a change to this README or to the changelog is on the site with the next push, and nothing
has to be remembered. Written by hand, and to be kept up to date with the plugin:

- `website/roles/<role>.md`, one page per role, and `website/.vitepress/theme/roles.js`, the
  facts in each role's box and card. A new role needs both, and it then shows up in the
  sidebar, on the roles page and on the home page by itself.
- `website/index.md` and `website/install.md`.

A section of this README becomes a page only if it is listed in `PAGES` at the top of
`gen.mjs`; sections about the developer's own machine are left out there.

```
cd website
npm install
npm run dev        the site at http://localhost:5173, rebuilt as you edit
npm run build      what Vercel runs; fails on a link that leads nowhere
```

The icons are Minecraft's own item textures, in `website/public/items/` and named by item id
(`brush.png`, `totem_of_undying.png`). Each role names its item in `roles.js`. To add one, copy
`assets/minecraft/textures/item/<id>.png` out of a Minecraft client jar; an item the game draws
as a 3D model, such as the shield or a player head, has no such file, so pick another. The
textures are Mojang's, used as fan content, which is why the footer says the site is not an
official Minecraft product.

## License

SpeedrunImpostor is free software under the [GNU General Public License v3.0](LICENSE).
You can run it, change it and share it, also changed copies, as long as what you share is
under the same license with its source. Bug reports and ideas are welcome in the
[issues](https://github.com/eldor47/amongus-plugin-mc/issues).
