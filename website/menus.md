---
title: Menus and tools
outline: [2, 3]
---

# Menus and tools

Every button, screen and gadget a player has in a match, and where to find it. New to the
game? [Your first match](/getting-started) is the short version.

## The tablet, button by button

<Shot file="t1-tablet-role" alt="The tablet of a Tracker: three tasks at the top, the crew's tasks and goals on one row, then the buttons Sites, Travel and Track, and My role and Meeting with the spyglass for the stats beside them" />

The **Crew Tablet** sits in the last slot of your hotbar. Right-click it, or type `/tasks`.
Hover over anything on it for more.

| Where | What | Click it to |
|---|---|---|
| Top three rows | **Your tasks**, with where each is done, its difficulty and its reward | Swap it for another one (on a cooldown). The Parkour House task takes you to the house instead; shift-click swaps it |
| The row under them, at the left | **Crew 3/12**: every crewmate's finished tasks together. Hover it for what it pays at 25, 50, 75 and 100 % | Read the **intel log**: every clue the crew has earned |
| The same row, at the right | **Goals 1/4**: the objectives (Nether, fortress, bastion, stronghold) | Hover it for the list and what the next one gives |
| The two rows of buttons | **My role** (a name tag) | See your role and what it does again |
| | **Stats** (a spyglass) | Open everyone's numbers |
| | **Sites** (a map) | Open the list of sites |
| | **Meeting** (a bell) | Call an emergency meeting (it asks first). One per player, per match |
| | **Travel** (a recovery compass) | Go to the checkpoint, on a cooldown |
| | **Your role's button**, if your role has one: Clean, Unseen, Track, Protect, Fix, Look | Use it. Sneak + right-click with the tablet in hand does the same without opening it |
| | **Morph** (a head), for the Morphling only | Pick a player to look like |
| | Changes with the moment: **Skip talk** in a meeting's discussion, **Vote** while voting is open, **Sabotage** for the impostor | Do that |
| | **New seed** (seeds), in the first 5 minutes, when the server allows a seed vote | Vote for a new world |

Each button is its icon and a word. A crewmate's five fit as they are. Somebody with more
buttons than fit (a role with a button, an impostor) keeps the words of what they act with,
and Stats and Sites, then Travel, stand as their icons alone: the Tracker above has the
spyglass without its word, and the Janitor below has three icons. `tablet.layout: classic`
gives the tablet of before, with icons only.

<Shot file="t6-tablet-crowded" alt="The tablet of an impostor who is the Janitor: Meeting, Clean, My role and Sabotage as words, and the map, the compass and the spyglass as icons" />

The impostor's tablet is headed **Fake tasks**. It looks the same from the outside, so carrying
a tablet tells nobody anything.

## The intel log

Every quarter of the crew meter pays the crew a **clue** about the impostor, such as "The impostor
has grabbed 2 or more beds." The intel log, from the crew meter or `/intel`, keeps every clue
with everyone's number at that moment beside it, so you can hold it against the stats table.
A clue never names anyone: several players always still fit.

## Player stats

<Shot file="t3-stats" alt="The player stats table: a row per player and a column per stat, such as beds, iron, blaze rods and blocks travelled" />

The spyglass on the tablet, or `/stats`, opens what every player has done this match: items
collected, mobs killed, chests opened, trades, blocks travelled, deaths and minutes in the
Nether. Hover over a stat for everyone's number in it, or over a head for all of that player's.
It is how the clues are checked, and how stories are caught out.

## The structure compass

<Shot file="t4-compass" alt="The structure compass screen: an item for each kind of structure, the one the compass points to glowing" />

On servers that use it, everyone gets a **structure compass** at the start. It points to the
nearest structure of one kind, in the Nether too.

- **Hold it** to read what it points to and how far: `Bastion | 143 blocks`.
- **Right-click** to pick the kind: village, ruined portal, shipwreck, buried treasure, desert
  temple, pillager outpost; bastion and fortress in the Nether. The one it is on glows.
- **Sneak + right-click** moves on to the next kind without the screen.
- **The stronghold** is greyed out until the crew leaves the Nether with the fortress and the
  bastion done (the blind). Then everyone is told, and every compass turns to it.

More on the [Structure compass](/guide/structure-compass) page.

## The strip and the sidebar

<Shot file="t5-hud-sidebar" alt="The detailed sidebar on the right of the screen: time, tasks, meetings left and more" />

The **strip** at the top of the screen holds the clock, the crew meter and the number of players
alive; the impostor also has the kill and sabotage timers.

`/hud` opens a **detailed sidebar** on the right with more: time left, players alive and
eliminated, the crew's tasks, your emergency meetings left, when the next sabotage unlocks, and
your own tasks with how far away each one is and an arrow to it. `/hud` again hides it.

## Bars at the top of the screen

Some things put a bar at the top of the screen while they last:

- **A sabotage that needs you**: Build Up (the height to reach), Reactor Meltdown (which spot
  is held), a clean-up (what is left to clear). See [Sabotages](/guide/sabotages).
- **The Tracker's arrow** to the player they picked, with the distance.
- **A meeting**: who is ready to vote, and the time left.

## Sites, the locator bar and the Parkour House

- **Sites** (the map on the tablet, or `/sites`): every site near you, with its coordinates and
  the way there.
- **The locator bar** above the hotbar shows the other players as their faces, and the sites as
  small icons.
- **The Parkour House**: click its task in the tablet, click **[Take me there]** in chat when
  you are given the task, or `/parkour`. Stand still for a moment and you are taken there,
  and brought back when you finish.

## Meetings and voting

- **Report a body**: right-click it, or `/report`.
- **Emergency meeting**: the bell on the tablet, or `/meeting`. Not while Build Up or Reactor
  Meltdown is on.
- **Ready to vote**: **[Skip to voting]** in chat, the tablet's right-hand button, or `/ready`.
- **The ballot** opens by itself when voting starts. Closed it? The tablet's right-hand button
  or `/vote <player|skip>`.

## When you are a ghost

- `/spectate`, or the number keys, jumps you to any living player.
- An eliminated crewmate gets **ghost tasks** on the tablet to keep helping.
- An eliminated impostor **left-clicks the air** for the sabotage book.

## Commands at a glance

| Command | What it does |
|---|---|
| `/tasks` | Open the tablet |
| `/role`, `/roles` | Your role; the roles in this match |
| `/ability` | Press your role's button |
| `/intel` | The intel log |
| `/stats` | The player stats table |
| `/sites` | Where the sites are |
| `/parkour` | To the Parkour House and back |
| `/report`, `/meeting` | Report a body; call your emergency meeting |
| `/ready`, `/vote <player\|skip>` | Ready to vote; vote |
| `/hud` | Show or hide the detailed sidebar |
| `/seedvote` | Vote for a new world in the first 5 minutes |
| `/spectate` | As a ghost: watch a player |
| `/eliminate`, `/sabotage`, `/morph` | Impostor only: see [Playing the impostor](/impostor) |
