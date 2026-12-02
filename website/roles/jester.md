---
title: Jester
---

# Jester

<RoleBox id="jester" />

The Jester is on nobody's side. They look and play like a crewmate, and they win by getting
the crew to vote them out.

## How to win

**Be voted out in a meeting.** Instead of being shot out of the room like anyone else, you
go straight up and burst like a purple and green firework, laughing. Then the match ends with
"JESTER WINS", and both the crew and the impostors lose.

Every other ending is a loss for the Jester: a crew win, an impostor win, or being killed.

## What the Jester is

- To everyone else, an ordinary crewmate. They have a crewmate's tasks.
- Told at the start with a "JESTER" title. Nobody else is told who it is, but the list of
  roles in the match shows that there is one.
- The impostors can kill them, and a kill is an ordinary death for them: no win.
- A [Sheriff](/roles/sheriff) who shoots the Jester eliminates them, and the Sheriff lives.
- They are never picked as the [Traitor](/roles/traitor).

## When it is dealt

One crewmate, when at least **7 players** are in the match. In a smaller match a single
wrong vote decides too much.

## Playing with a Jester in the match

- **For the crew:** a player who seems to want the vote may be the Jester. Voting them out
  loses the match for everyone else, so "obviously guilty" is no longer enough.
- **For the impostors:** the Jester makes the crew slow to vote, which helps you. Acting a
  little like a Jester yourself can buy a skipped vote.
- **For the Jester:** being too obvious gets you ignored. Be suspicious the way an impostor
  would be, not the way a clown would.

## Settings

```yaml
roles:
  jester:
    enabled: true
    min-players: 7             # not dealt in a smaller match
```
