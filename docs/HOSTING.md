# Hosting guide

How to put SpeedrunImpostor on a server, keep it updated, and fix the problems that come up
most often. The [README](../README.md) is the reference for the game rules and every setting;
this page is the short path from a jar file to a running match.

## What you need

- A **Paper 26.3** server running **Java 25**. Spigot and older Paper versions do not work.
- Operator rights (or the `speedrunimpostor.admin` permission) for whoever runs the matches.
- One extra open port, or somewhere to host a zip file, if you want the HUD icons, the
  drawn menus and custom sounds. Without that the plugin still works: players get the same
  information as plain text and ordinary chest menus.

No other plugin is required. A proximity voice chat mod is a good fit but is separate.
Two plugins are made use of when they are there: with **WorldEdit** the sites and the
Parkour House of a match can be buildings of your own, saved as schematics, and with
**WorldGuard** the house gets a region. See [Your own sites](../README.md#your-own-sites) and
[The Parkour House](../README.md#the-parkour-house).

## First install

1. Build the jar with `mvn clean package`, or take `target/speedrunimpostor-<version>.jar`
   from someone who has.
2. Upload it to the server's `plugins` folder and restart the server.
3. On that first start the plugin creates `plugins/SpeedrunImpostor/` with:

   | File or folder | What it is |
   |---|---|
   | `config.yml` | Every setting. Edit it, then `/impostor reload` or restart. Most of them can also be changed in game with `/impostor settings` |
   | `tasks.yml` | The personal tasks, their rewards and the clues. Same: edit, then reload |
   | `shipped-files.yml` | The plugin's own note on which version of `tasks.yml` it wrote, and what the settings menu changed in it. Leave it alone |
   | `hud-pack.zip` | The resource pack, rebuilt at every start |
   | `faces/`, `faces-pack.zip` | The players' faces for the locator bar, and the pack made of them. The plugin's own; leave them alone |
   | `sounds/` | Put your own sound effects here (see below) |
   | `worlds.yml` | The plugin's own notes on match worlds and the seed list position. Leave it alone |

4. **Restart the server once more.** On its first start the plugin also puts a datapack in
   `world/datapacks/speedrunimpostor`, which the seed types of match worlds need. A server
   reads datapacks only when it starts, so it is the second start that loads it; the console
   says "restart it once" until then. Skip this if you set
   `world.custom-generation.enabled: false`.
5. Set up the resource pack (next section).
6. Everyone joins in survival mode. An operator runs `/impostor start`.

## The resource pack

The plugin builds a small pack and offers it to each player when they join. It has to reach
the player's game somehow, and there are two ways.

**A. Let the plugin serve it (default).** The plugin runs a tiny web server on port `8765`.
On a rented host, add a second port to the server in the control panel (often called an
additional port or allocation), then put that number in `config.yml`:

```yaml
resource-pack:
  port: 8765        # the extra port your host gave you
  host: ""          # leave empty; set it only if players join through a different address
```

At home, forward that port on the router next to the game port.

**B. Host the zip yourself.** Upload `plugins/SpeedrunImpostor/hud-pack.zip` anywhere that
gives a direct download link and set `resource-pack.url` to the link. The plugin's own web
server is then not used. The zip changes whenever the plugin is updated or the `sounds`
folder changes, so upload it again each time; players are sent its checksum and will be told
the download failed if the file behind the link is an old one.

Either way, a player has to accept the pack. If they refused it once, they change it under
the server's entry in the multiplayer list: **Edit > Server Resource Packs > Enabled**.
`resource-pack.required: true` removes the choice.

## Your own sound effects

The plugin has no audio of its own. To replace the Minecraft sound at a moment in the match,
put an Ogg Vorbis file with the right name in `plugins/SpeedrunImpostor/sounds` and restart:

```
plugins/SpeedrunImpostor/sounds/
  reveal.ogg     role shown at the start
  kill.ogg       a kill (killer and victim only)
  meeting.ogg    the emergency button
  victory.ogg    your side won
  defeat.ogg     your side lost
  ...
```

`sounds/README.txt` is written by the plugin and lists every name. On start the console
prints which files it took, for example
`Sound effects from the sounds folder: kill, meeting, reveal.` A file that is not really
Ogg Vorbis (a renamed mp3, say) is skipped with a warning. Audacity and ffmpeg both export
Ogg Vorbis.

These files are yours and stay on your server; they are not part of this repository. If a
sound comes from a game or another creator, keep it to private matches.

## Updating the plugin

1. Delete the old jar from `plugins` (`speedrunimpostor.jar`, or `speedrunimpostor-<older
   version>.jar`), upload the new one and restart. With two of them in the folder the server
   finds the plugin twice and loads neither properly. Keep the old jar somewhere else if you
   want to be able to go back.
2. Your `config.yml` is kept exactly as it is. Settings that are new in the update are not
   written into your file; they use their default values until you add them. To see what is
   new, compare your file with the current
   [`config.yml`](../src/main/resources/config.yml) in this repository.
3. A value that is in your file always wins over a changed default. If an update changes a
   default you want (a cooldown, for example), change the line in your file too.
4. `tasks.yml` works the other way round, because its list of tasks grows with updates: as
   long as you have never edited it, an update replaces it with the new one. Once you have
   edited it, it is kept exactly as it is, like `config.yml`. Changes made in the settings
   menu (`/impostor settings`) do not count as editing it: the new file gets them too.
5. If you host the pack yourself (option B above), upload the new `hud-pack.zip`.
6. If the console says "Custom world generation: the datapack was put in ...", the update
   brought a newer datapack: restart once more to load it. Matches work in the meantime, with
   the older one.

One table is an exception: a `config.yml` from an early version holds a more generous piglin
trade table. `/impostor trades reset` replaces it with the current default.

## Running a session

| Step | Command |
|---|---|
| Pick the impostor yourself (optional) | `/impostor assign <player> impostor` |
| See how often each player has been the impostor | `/impostor picks` (between matches) |
| Start | `/impostor start` |
| Skip a meeting phase | `/impostor skip` |
| End early, no winner | `/impostor stop` |
| Back to the lobby, delete the match world | `/impostor reset` |
| Choose the next seed | `/impostor seed next <seed>` |

Each match generates a new world, which takes a few seconds and a burst of CPU. On a small
host expect a short stall at `/impostor start`.

You do not have to be there for every match. With [the game room](../README.md#the-game-room)
the players start one themselves: whoever stands in the room plays and the rest stay in the
lobby, a button starts a countdown, a lectern chooses the kind of match, and everyone is
brought back when it is over. It is made in the game with `/impostor gameroom`.

## Troubleshooting

**The HUD is plain text and the menus are ordinary chests.**
The player does not have the pack. Either they refused it (see above), or the download did
not reach them: check that the pack port is open on the host and matches
`resource-pack.port`, or that `resource-pack.url` is a direct download of the current zip.
The server console logs a line for every player whose pack failed.

**Custom sounds do not play.**
Check the console line that lists the sounds taken from the folder, then that the player has
the pack. Sounds play on the Master volume slider.

**"The server has not responded for N seconds" in the log, then players time out.**
That is the server watchdog reporting that the whole server stopped for a while. Look at the
thread dump under it: if the main thread is in ordinary game code and other plugins report
trouble at the same second, the machine itself paused the server (a host backup, a memory
limit, a long garbage collection), and the fix is on the host's side: more memory, or asking
the host what runs at that time. If the dump shows `com.eldor.speedrunimpostor` on the main
thread, it is this plugin; open an issue with the log.

**A match was cut off by a crash or restart.**
Nothing to do. On the next start the plugin aborts that match, deletes its world and puts
eliminated players back in survival. Matches are not resumed.

**Players spawn in the lobby world, not the match world.**
`world.fresh-each-match` is `false`, so matches are played in the server's own world.

**Players come back on a roof instead of the lobby spawn.**
Set the spawn by standing on it and typing `/setworldspawn`. The plugin puts players on that
spot when they come back from a match (since 1.6.16.1). A player who dies in the lobby is
respawned by the game itself, which picks a random spot within `respawn_radius` blocks and
puts it on the highest block there: `/gamerule respawn_radius 0` in the lobby world makes it
the spawn itself. New players joining for the first time are placed the same way.

**New settings from an update are missing from `config.yml`.**
Expected; see [Updating the plugin](#updating-the-plugin).
