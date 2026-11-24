---
title: Wraith
---

# Wraith

<RoleBox id="wraith" />

The Wraith steps out of their body. The body stays standing where they left it, and for a few
seconds they walk around unseen, close enough to kill.

## How to use it

- Press the **ability button** on the tablet, or sneak + right-click with the tablet in your
  hand.
- A copy of you is left standing on the spot: your skin, your name, what you are holding
  and wearing. Nobody can see the real you.
- The line above the hotbar counts down the time and shows how far you are from your body.

## What ends it

| | |
|---|---|
| **A kill** | You are back in your body at once, wherever the victim fell |
| **Time** | 20 seconds |
| **Distance** | More than 40 blocks from the body, or leaving its dimension |
| **The button again** | Go back early |
| **A meeting** | Everyone is seated as themselves |

You come back **where the body stands**. Then the ability rests for 2 minutes.

## While unseen

- Nothing can hurt you, mobs do not notice you, and other players walk through you.
- You cannot hit mobs or players. The only thing you can do to anyone is the kill.
- Your body cannot be hurt or pushed either.

## Playing against a Wraith

- **The body does not move.** A player standing perfectly still who does not answer, turn
  or react is the clue. It cannot be pushed, and a hit does nothing to it.
- A kill with nobody near it, and a player who was "just standing over there", belong
  together.
- A [Tracker](/roles/tracker) following a Wraith keeps seeing where the body is.

## Settings

```yaml
roles:
  wraith:
    enabled: true
    seconds: 20
    range: 40                  # blocks from the body
    cooldown-seconds: 120      # counted from the return
```
