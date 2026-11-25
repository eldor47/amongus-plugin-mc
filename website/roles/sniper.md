---
title: Sniper
---

# Sniper

<RoleBox id="sniper" />

The Sniper carries a crossbow that kills a crewmate with one bolt, at any distance.

## How to use it

- The crossbow is put in the Sniper's inventory when the match starts. It **loads itself**
  whenever their kill is ready. Until the Sniper has fired their first bolt, a line in the
  middle of the screen says so each time and says how to shoot ("Crossbow loaded: hold it and
  right-click to shoot"); after that it is a line above the hotbar.
- Aim and fire it like any crossbow. Arrows of your own do not go into it.
- A shot costs the cooldown **whether it hits or not**, and the ordinary kill (sneak + F)
  shares that cooldown: use one and the other waits too.

## What the bolt does

- The first living crewmate it meets is eliminated. A body is left where they stood.
- The bolt **flies on through them** and can eliminate a second crewmate standing behind.
  Then it is gone.
- It passes through other impostors without hurting them, and it does not push anyone.
- A bolt that misses stays stuck where it landed and cannot be picked up.
- A player under a [Protector](/roles/protector)'s protection survives it, and the bolt
  stops there.

The crossbow cannot be dropped, put in a chest or lost on death, and it is taken away when
the Sniper is eliminated.

## Playing against a Sniper

- Nobody is safe at a distance, so being far from the others is no alibi for anyone.
- Two crewmates standing in a line can both go to one bolt. Spread out.
- A miss leaves a bolt in the wall. It tells you a Sniper is in the match and roughly where
  the shot came from.
- Anyone can craft a crossbow in Minecraft, so holding one proves nothing by itself.

## Settings

```yaml
roles:
  sniper:
    enabled: true
    cooldown-seconds: 60       # after a shot, hit or miss
    two-with-one-bolt: true    # false = the bolt stops at its first victim
```
