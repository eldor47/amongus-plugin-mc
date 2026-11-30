# Screenshots for the player pages

The pictures on "Your first match", "Playing the impostor" and "Menus and tools".

The pictures here were taken in a real Minecraft 26.3 client on a superflat test world, with
the plugin's resource pack, in matches against test players. To take one again, replace the
file with a new one of the same name.

A page in `website/` shows a picture from this folder wherever it has a
`<Shot file="..." />`. Until a file is here, the page shows a frame saying what is to come.
Drop a PNG (or JPG/WebP) here with the name below, push, and the website picks it up on the
next build. The file's ending does not matter, only the name before it.

Take them with the plugin's resource pack on, the GUI scale you normally play with, and F1
off unless the note says otherwise. Player names are visible on the public website, so use
names that are fine to show. `/impostor start force` starts a match with fewer players than
usual, and `/impostor assign <you> impostor` before it makes you the impostor.

| File | What it shows | How to get it |
|---|---|---|
| `01-role` | The CREWMATE (or IMPOSTOR) title across the screen | Screenshot during the countdown, when the title comes up |
| `02-hud` | The strip at the top: the role, clock, crew bar, players alive (a new player's tip under it is welcome) | Any moment in a match; crop to the top of the screen |
| `03-tablet` | The tablet menu as a crewmate | Right-click the tablet in the last hotbar slot |
| `04-site` | A Depot in the world, its floating name and column of light | `/sites`, walk to the Depot, step back so the light shows |
| `05-sites-list` | The list of sites on the tablet | Tablet, then the map in the objectives row |
| `06-locator-bar` | The locator bar with faces and site icons | Stand where both other players and sites are in front of you; crop to the hotbar area |
| `07-body` | A body on the ground | The impostor kills someone (sneak + F next to them), then look at the body |
| `08-meeting` | The meeting room with players in their seats | Right-click the body, or `/meeting`, then look across the room |
| `09-ballot` | The voting menu | Wait for voting to open, or `/impostor skip` to jump to it |
| `10-impostor` | The impostor's tablet with "Fake tasks" and the Sabotage button | As the impostor, right-click the tablet |
| `11-ghost` | A ghost's view, the ghost icon on the strip | After being killed or voted out |
| `12-end` | The end of the match: the winner title and the roles in chat | `/impostor stop` ends it; the title and chat show the roles |
| `10b-sabotage` | The impostor's sabotage menu | As the impostor, the Sabotage button on the tablet, or `/sabotage` |
| `t1-tablet-role` | The tablet of a crewmate with a role that has a button | `/impostor role <you> tracker` before the match, then the tablet |
| `t6-tablet-crowded` | The tablet of an impostor with a role: more buttons than fit, so some are icons alone | `/impostor role <you> janitor` and `/impostor assign <you> impostor` before the match, then the tablet |
| `t3-stats` | The player stats table | The spyglass on the tablet, or `/stats` |
| `t4-compass` | The structure compass screen | `structure-compass.enabled: true`, then right-click the compass |
| `t5-hud-sidebar` | The detailed sidebar | `/hud` |
| `i1-impostor-hud` | The impostor's strip, with the sword and the bolt | As the impostor, any moment; crop to the top of the screen |
| `i2-sabotage` | The sabotage menu with some sabotages unlocked | As the impostor, after the first unlocks: Sabotage on the tablet |
| `i3-spill` | The Depot in a mess, with the bar at the top | `/impostor sabotage spill`, then stand a few blocks from the Depot |
| `i4-buildup` | The BUILD UP! title and the bar with the height to reach | `/impostor sabotage build-up` (an admin's test eliminates nobody) |
| `i5-reactor` | The Reactor Meltdown bar, one spot held | `/impostor sabotage reactor`, then stand on the Depot |
| `i6-ghost-book` | An eliminated impostor's sabotage book | As the impostor, be voted out, then left-click the air |
