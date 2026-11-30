---
title: Protector
---

# Protector

<RoleBox id="protector" />

The Protector is the crew's guardian angel. They pick a player, and for a short while the
next kill aimed at that player fails. Being eliminated does not stop them.

**Every match has a Protector.**

## How to use it

**While alive:** press the **ability button** on the tablet (or sneak + right-click with the
tablet in your hand) and click a player's head.

**Once eliminated:** a ghost has no tablet and cannot click in a menu, so:

- `/ability` lists the living players in chat. Click a name.
- Or watch a player (left-click them as a spectator) and type `/ability`: it protects the
  player you are watching.
- A line above the hotbar tells you when the next protection is ready.

The Protector cannot pick themselves.

## What a protection does

- It lasts **5 minutes**, or until it stops a kill.
- The next kill aimed at the protected player fails: an impostor's kill, a
  [Sniper](/roles/sniper)'s bolt, or a [Sheriff](/roles/sheriff)'s shot.
- The killer's cooldown is **spent all the same**, and the killer is told the player was
  protected.
- Stopping a kill uses the protection up. The Protector is told it worked, and the player it
  saved is told that someone just tried to kill them.
- One cast every **60 seconds**.

It does not stop a vote, and it does not stop an ordinary death (lava, mobs, a fall).

## What everyone is told

> A guardian angel has cast a protection on someone.

Everyone sees that line each time. It never says **who cast it** or **who is protected**, and
the protected player is not told either.

## Playing against a Protector

- After the announcement, a kill in the next 5 minutes may be wasted, and the Protector can
  move the protection to another player once a minute. So somebody is protected for most of
  the match: the way through is to make the protection stop a kill, or to guess who has it.
- A kill that fails tells the victim that someone tried, and they will look at who is
  standing next to them.
- Eliminating the Protector does not end it. A ghost can follow you around and see who you
  walk up to.

## Settings

```yaml
roles:
  protector:
    enabled: true
    seconds: 300               # how long a protection lasts
    cooldown-seconds: 60       # from one cast to the next
    while-alive: true          # false = only once the Protector has been eliminated
    announce: true             # everyone is told a guardian angel has acted
```

The Protector is one of the `roles.crew-roles-per-match`. With the default of 2, a match has
the Protector and one of the Sheriff, the Tracker, the Mayor, the Engineer and the Seer.
