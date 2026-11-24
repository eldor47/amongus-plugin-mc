---
title: Tracker
---

# Tracker

<RoleBox id="tracker" />

The Tracker always knows where one player is.

## How to use it

Press the **ability button** on the tablet (or sneak + right-click with the tablet in your
hand) and click a player's head. `/track <player>` does the same.

A line appears at the top of your screen:

```
Tracking Alex | ↗ 34 blocks
```

The arrow points to the player **relative to where you are facing**, and the number is the
distance. When they are in another dimension, the line names the dimension instead.

## Good to know

- The arrow knows where the player was **a few seconds ago**: it looks every 5 seconds.
- You can switch to another player after 60 seconds.
- **If the player dies, nothing tells you.** The arrow keeps pointing at the last place they
  were seen. An arrow that stops moving is worth walking to.
- A [Wraith](/roles/wraith) who has left their body is tracked to where the body stands.
- The list of heads includes players whose death nobody knows of yet, so the list does not
  give a kill away either.

## Playing against a Tracker

- You cannot tell that you are being tracked.
- The Tracker finds bodies fast. A kill on the player they are following brings them
  straight to it, unless a [Janitor](/roles/janitor) got there first.

## Settings

```yaml
roles:
  tracker:
    enabled: true
    update-seconds: 5              # how often the arrow learns where the player is
    switch-cooldown-seconds: 60    # before another player can be picked
```
