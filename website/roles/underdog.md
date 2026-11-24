---
title: Underdog
---

# Underdog

<RoleBox id="underdog" />

The Underdog is an ordinary impostor until their partners are gone. Left alone, they kill
more than twice as fast.

## How it works

- While another impostor is alive, the Underdog's kill cooldown is the usual 45 seconds.
- The moment they are the **last impostor alive** they are told so, and their cooldown
  becomes 20 seconds. A cooldown that was already running is cut down to 20 seconds at most.
- It does not matter how the others went: killed by a [Sheriff](/roles/sheriff), voted out,
  or removed after disconnecting.

There is nothing to press.

## When it is dealt

Only in a match with **two or more impostors** (`match.impostor-count`). In a match with one
impostor the role would never do anything, so it is left out.

## Playing against an Underdog

- Voting out the first impostor is not the end of the danger: the one who is left may be
  faster than before. Stay in groups after a successful vote.
- Two kills close together late in a match, after an impostor is out, point to an Underdog.

## Settings

```yaml
roles:
  underdog:
    enabled: true
    cooldown-seconds: 20       # the kill cooldown as the last impostor
```

The usual cooldown is `kill.cooldown-seconds`.
