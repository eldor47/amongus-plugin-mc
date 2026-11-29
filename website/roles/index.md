---
title: Roles
outline: [2, 3]
---

# Roles

A role is something a player is **on top of** being a crewmate or an impostor. When the
match starts everyone is told how many impostors there are and which roles are in the match,
never who has them, and each player is told their own. `/role` shows yours again, and
`/roles` repeats what everyone was told.

<RoleGrid />

## Who gets one

| | Default | Setting |
|---|---|---|
| Every impostor | One of the impostor roles. No role is dealt twice in a match | `roles.impostor-role-chance` (100%) |
| The crew | Two crew roles: the **Protector**, who is in every match, and the Sheriff or the Tracker | `roles.crew-roles-per-match` (2) |
| The Jester | One crewmate, when at least 7 are playing | `roles.jester.min-players` (7) |
| The Traitor | Nobody at the start: a crewmate becomes one if the impostors are out too early | `roles.traitor` |

The Underdog is only dealt in a match with two or more impostors, because the role does
nothing for an impostor who is alone from the start.

## Using a role

A role that has something to press has a **button on the tablet**, on the row of the
objectives. It shows whether the ability is ready, and why not when it is not.

- **Janitor, Wraith, Tracker, Protector:** the ability button, third slot from the left.
  The Tracker and the Protector then pick a player from a screen of heads.
- **Morphling:** the head button beside it.
- **Sneak + right-click with the tablet in your hand** presses the button without opening
  the tablet. Everyone carries a tablet, so nobody can tell from it who has a role.
- **Sheriff and Poisoner:** the kill key, sneak + swap-hands (F).
- **Sniper:** the crossbow in the inventory.
- `/ability` does the same as the button, for anyone who would rather type.

## For admins

| Command | What it does |
|---|---|
| `/impostor roles` | Lists every role and whether it is switched on |
| `/impostor roles <name\|all> <on\|off>` | Switches a role, or all of them, and writes it to `config.yml` |
| `/impostor role <player> <name>` | Gives a player a role to try it. Before a match it is for the next match; during one it takes effect at once, with every cooldown cleared |
| `/impostor role <player> none` | Takes a role away |
| `/impostor reveal` | Privately shows who has which role |

Giving a role works for a role that is switched off too, so you can try one before letting it
into your matches. With `roles.enabled: false` no role is dealt at all.
