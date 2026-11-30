---
title: Install it on a server
outline: [2, 3]
---

# Install it on a server

The short path from a jar file to a first match. The [hosting guide](/server/hosting) has the
longer version, with the resource pack, updates and troubleshooting.

## What you need

| | |
|---|---|
| **Server** | <Fact name="server" />. Spigot and older Paper versions do not work |
| **Java** | <Fact name="java" /> |
| **Other plugins** | None needed. Works with [LuckPerms](/server/permissions#with-luckperms); [WorldEdit](/guide/tasks#your-own-sites) and WorldGuard are used when they are there |
| **Players** | 4 or more for a real match; you can try it alone |
| **Rights** | Operator, or the `speedrunimpostor.admin` [permission](/server/permissions), for whoever runs the matches |

A proximity voice chat mod is a good fit, and is separate from this plugin.

## 1. Put the jar in

1. Copy <Fact name="jar" /> into the server's `plugins` folder.
2. Start the server. The plugin creates `plugins/SpeedrunImpostor/` with `config.yml`,
   `tasks.yml` and the resource pack.

::: warning Updating from an older version
The jar carries its version in its name. **Delete the old jar** from `plugins` when you put a
new one in: with two of them there, the server finds the plugin twice. Your `config.yml` is
kept as it is.
:::

## 2. Let players get the resource pack

The HUD icons, the drawn menus and the sound effects come in a small resource pack the plugin
builds itself. Without it the plugin still works: players get the same information as plain
text and ordinary chest menus.

The plugin serves the pack on port `8765`. On a rented host, add a second port to the server
in the control panel and put its number in `config.yml`:

```yaml
resource-pack:
  port: 8765
```

The [hosting guide](/server/hosting#the-resource-pack) has the other way, hosting the zip
yourself.

## 3. Play a match

1. Everyone who is not in **spectator** mode plays. Players in spectator mode are left alone,
   as observers.
2. An operator types `/impostor start`.
3. A new world is made for the match, everyone is gathered at its spawn, and after a short
   countdown each player is privately told their role.
4. The match ends when someone wins. `/impostor reset` brings everyone back to the lobby.

With a [game room](/server/game-room) in your lobby the players start matches themselves:
whoever stands in the room plays, a button starts a countdown, a lectern chooses between
Beginner, Balanced and Chaos, and everyone is back in the lobby when the match is over.

To try it alone, `/impostor start force` ignores the minimum player count, and
`/impostor assign <you> impostor` beforehand makes you the impostor.

## 4. Settings to look at first

Everything is in `plugins/SpeedrunImpostor/config.yml`. Edit it, then `/impostor reload`.

| Setting | Default | Why you might change it |
|---|---|---|
| `match.duration-seconds` | `2400` | The time limit: 40 minutes |
| `match.impostor-count` | `1` | `2` with about ten players or more |
| `match.crew-wins-when-impostors-gone` | `false` | `true` ends the match for the crew when the last impostor is voted out |
| `kill.cooldown-seconds` | `45` | How often an impostor can kill |
| `roles.enabled` | `true` | `false` plays without any [roles](/roles/) |
| `world.seeds` | empty | A list of seeds to play on; empty means a random one each match |

[Settings](/server/settings) lists the rest, and [Commands](/server/commands) every command.

## Roles on your server

Every role can be switched off, and you can hand any role to a player to try it:

```
/impostor roles                    list the roles and whether each is on
/impostor roles jester off         switch one off
/impostor role Alex sheriff        make Alex the Sheriff
```

See [Roles](/roles/#for-admins).
