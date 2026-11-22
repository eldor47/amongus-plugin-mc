# Changelog

What changed in the plugin, newest first. Each entry is one day of work. Settings named here
are explained in the [README](README.md) and in the comments of
[`config.yml`](src/main/resources/config.yml).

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
