---
title: Traitor
---

# Traitor

<RoleBox id="traitor" />

Nobody starts as the Traitor. If the crew gets rid of every impostor early, one of the crew
**becomes** an impostor, and the match goes on.

## When it happens

All of these have to be true at the moment the last impostor is out:

- It is **before minute 25** of the match.
- At least **4 crewmates** are alive.
- It has not happened already. There is one Traitor per match at most.

Everyone is told that one of the crew has turned traitor. Nobody is told who.

## Who it is

A living crewmate picked by chance: one **without a role** if there is one, otherwise any
crewmate. The [Jester](/roles/jester) is never picked.

## What changes for the Traitor

- They are told with a title on their screen, and `/role` shows the new role.
- They kill, sabotage and vote as an impostor. Their tasks no longer count for the crew.
- Their first kill has to wait 30 seconds.
- They get no second role: a crewmate who turns leaves their old role behind.

## Without a Traitor

When the last impostor goes after minute 25, or with fewer than 4 crewmates alive, nobody
turns. The match then ends for the crew at once (`match.crew-wins-when-impostors-gone: true`)
or carries on until the dragon is dead, with no impostor in it.

## Settings

```yaml
roles:
  traitor:
    enabled: true
    until-minute: 25
    min-crew: 4
    grace-seconds: 30          # before the Traitor's first kill
    announce: true             # everyone is told that someone has turned, not who
```
